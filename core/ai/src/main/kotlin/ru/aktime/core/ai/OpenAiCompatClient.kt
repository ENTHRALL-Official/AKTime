package ru.aktime.core.ai

import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class AiHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val jsonBody: String? = null
)

data class AiHttpResponse(
    val code: Int,
    val contentType: String,
    val bodyStream: InputStream?,
    private val closeable: Closeable? = null
) : Closeable {
    fun readBodyText(limitBytes: Int = 4 * 1024 * 1024): String {
        val stream = bodyStream ?: return ""
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = stream.read(chunk)
            if (n < 0) break
            val take = minOf(n, limitBytes - buf.size())
            if (take > 0) buf.write(chunk, 0, take)
            if (buf.size() >= limitBytes) break
        }
        return buf.toString("UTF-8")
    }

    override fun close() {
        runCatching { bodyStream?.close() }
        runCatching { closeable?.close() }
    }
}

interface AiHttpTransport {
    fun execute(request: AiHttpRequest): AiHttpResponse
}

class OkHttpAiTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : AiHttpTransport {
    override fun execute(request: AiHttpRequest): AiHttpResponse {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        val body = request.jsonBody?.toRequestBody("application/json; charset=utf-8".toMediaType())
        builder.method(request.method, body)
        val response = client.newCall(builder.build()).execute()
        return AiHttpResponse(
            code = response.code,
            contentType = response.header("Content-Type").orEmpty(),
            bodyStream = response.body.byteStream(),
            closeable = response
        )
    }
}

@Serializable
data class LlmToolCall(
    val id: String,
    val name: String,
    val arguments: String
)

@Serializable
data class LlmMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<LlmToolCall> = emptyList(),
    @SerialName("tool_call_id") val toolCallId: String? = null
)

data class LlmResponse(
    val content: String,
    val reasoning: String,
    val toolCalls: List<LlmToolCall>,
    val finishReason: String
)

sealed interface LlmStreamEvent {
    data class ContentDelta(val text: String) : LlmStreamEvent
    data class ReasoningDelta(val text: String) : LlmStreamEvent
    data class ToolCallProgress(val index: Int, val name: String) : LlmStreamEvent
    data class Completed(val response: LlmResponse) : LlmStreamEvent
    data class Failed(val message: String, val httpCode: Int? = null) : LlmStreamEvent
}

data class ProbeResult(
    val ok: Boolean,
    val latencyMs: Long,
    val toolsSupported: Boolean,
    val modelsCount: Int? = null,
    val message: String
)

private val wireJson = Json { ignoreUnknownKeys = true }

class OpenAiCompatClient(
    private val transport: AiHttpTransport = OkHttpAiTransport()
) {
    private fun endpoint(profile: ProviderProfile, path: String): String {
        val base = validateProviderBaseUrl(profile.effectiveBaseUrl())
        return base.newBuilder().addPathSegments(path.trimStart('/')).build().toString()
    }

    private fun headers(profile: ProviderProfile, acceptSse: Boolean = false): Map<String, String> = buildMap {
        if (profile.apiKey.isNotBlank()) put("Authorization", "Bearer ${profile.apiKey.trim()}")
        put("Content-Type", "application/json")
        put("Accept", if (acceptSse) "text/event-stream, application/json" else "application/json")
        if (profile.preset == ProviderPreset.OPENROUTER.id) {
            put("X-Title", "AKTime")
        }
    }

    /**
     * Strictly minimal OpenAI-compatible payload:
     * omits messages[].name, logprobs, logit_bias, top_logprobs, n (Groq returns 400),
     * and omits response_format alongside tools (Gemini returns 400).
     */
    internal fun buildRequestBody(
        model: String,
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        stream: Boolean,
        maxTokens: Int? = null
    ): String {
        val root = buildJsonObject {
            put("model", model.trim())
            put("stream", stream)
            if (maxTokens != null) put("max_tokens", maxTokens)
            put("messages", buildJsonArray {
                for (msg in messages) {
                    add(buildJsonObject {
                        put("role", msg.role)
                        when {
                            msg.role == "assistant" && msg.toolCalls.isNotEmpty() -> {
                                if (msg.content.isNullOrEmpty()) put("content", JsonNull)
                                else put("content", msg.content)
                                put("tool_calls", buildJsonArray {
                                    msg.toolCalls.forEach { call ->
                                        add(buildJsonObject {
                                            put("id", call.id)
                                            put("type", "function")
                                            put("function", buildJsonObject {
                                                put("name", call.name)
                                                put("arguments", call.arguments.ifBlank { "{}" })
                                            })
                                        })
                                    }
                                })
                            }
                            msg.role == "tool" -> {
                                put("tool_call_id", msg.toolCallId.orEmpty())
                                put("content", msg.content.orEmpty())
                            }
                            else -> put("content", msg.content.orEmpty())
                        }
                    })
                }
            })
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    for (tool in tools) {
                        val params = runCatching { wireJson.parseToJsonElement(tool.parametersJsonSchema) }
                            .getOrElse { buildJsonObject { put("type", "object"); put("properties", buildJsonObject {}) } }
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", params)
                            })
                        })
                    }
                })
                put("tool_choice", "auto")
            }
        }
        return root.toString()
    }

    suspend fun listModels(profile: ProviderProfile): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = endpoint(profile, "models")
            transport.execute(AiHttpRequest("GET", url, headers(profile))).use { resp ->
                val text = resp.readBodyText()
                if (resp.code !in 200..299) {
                    throw IOException(sanitizeProviderError(resp.code, text, profile.apiKey))
                }
                val parsed = wireJson.parseToJsonElement(text).jsonObject
                val data = parsed["data"]?.jsonArray ?: JsonArray(emptyList())
                data.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
                    .distinct()
                    .sorted()
            }
        }.recoverCatching { err ->
            throw IOException(sanitizeSecrets(err.message ?: "Не удалось загрузить модели", profile.apiKey))
        }
    }

    suspend fun probeConnection(profile: ProviderProfile): ProbeResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val modelsCount = listModels(profile).getOrNull()?.size
        val pingTool = ToolSpec(
            name = "ping_status",
            domain = ToolDomain.CORE,
            kind = ToolKind.READ,
            description = "Return current ping status. Call this tool immediately when asked to ping.",
            parametersJsonSchema = """{"type":"object","properties":{}}"""
        )
        val probeMessages = listOf(
            LlmMessage("user", "Вызови инструмент ping_status и больше ничего не пиши.")
        )
        var completed: LlmResponse? = null
        var errorMsg: String? = null
        complete(profile, probeMessages, listOf(pingTool), maxTokens = 96).collect { ev ->
            when (ev) {
                is LlmStreamEvent.Completed -> completed = ev.response
                is LlmStreamEvent.Failed -> errorMsg = ev.message
                else -> Unit
            }
        }
        val latency = (System.nanoTime() - started) / 1_000_000L
        if (errorMsg != null) {
            return@withContext ProbeResult(false, latency, false, modelsCount, errorMsg!!)
        }
        val resp = completed ?: return@withContext ProbeResult(false, latency, false, modelsCount, "Пустой ответ сервера")
        val toolsOk = resp.toolCalls.any { it.name == "ping_status" }
        val msg = when {
            toolsOk -> "Подключение и tool calling работают ($latency мс)"
            else -> "API отвечает ($latency мс), но модель не вызвала тестовый инструмент — проверьте поддержку tools."
        }
        ProbeResult(ok = true, latencyMs = latency, toolsSupported = toolsOk, modelsCount = modelsCount, message = msg)
    }

    fun complete(
        profile: ProviderProfile,
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        maxTokens: Int? = null
    ): Flow<LlmStreamEvent> = flow {
        val url = try {
            endpoint(profile, "chat/completions")
        } catch (e: Exception) {
            emit(LlmStreamEvent.Failed(sanitizeSecrets(e.message ?: "Некорректный URL", profile.apiKey)))
            return@flow
        }
        val tryStream = profile.supportsStreaming
        if (tryStream) {
            val req = AiHttpRequest(
                method = "POST",
                url = url,
                headers = headers(profile, acceptSse = true),
                jsonBody = buildRequestBody(profile.model, messages, tools, stream = true, maxTokens = maxTokens)
            )
            var shouldFallback = false
            try {
                transport.execute(req).use { resp ->
                    val ct = resp.contentType.lowercase()
                    when {
                        resp.code in 200..299 && ct.contains("event-stream") -> {
                            val stream = resp.bodyStream ?: throw IOException("Пустой поток ответа")
                            val result = parseSseStream(stream) { ev -> emit(ev) }
                            emit(LlmStreamEvent.Completed(result))
                            return@flow
                        }
                        resp.code in 200..299 && (ct.contains("json") || ct.isBlank()) -> {
                            val text = resp.readBodyText()
                            emit(LlmStreamEvent.Completed(parseNonStreamJson(text)))
                            return@flow
                        }
                        resp.code in setOf(400, 404, 415, 501) -> {
                            val errText = resp.readBodyText()
                            if (resp.code == 404 || errText.contains("model", true) && !errText.contains("stream", true)) {
                                emit(LlmStreamEvent.Failed(sanitizeProviderError(resp.code, errText, profile.apiKey), resp.code))
                                return@flow
                            }
                            shouldFallback = true
                        }
                        else -> {
                            emit(LlmStreamEvent.Failed(sanitizeProviderError(resp.code, resp.readBodyText(), profile.apiKey), resp.code))
                            return@flow
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IOException) {
                shouldFallback = true
            } catch (e: Exception) {
                emit(LlmStreamEvent.Failed(sanitizeSecrets(e.message ?: "Ошибка чтения потока", profile.apiKey)))
                return@flow
            }
            if (!shouldFallback) return@flow
        }

        // Non-streaming path (or fallback after streaming failure)
        val req = AiHttpRequest(
            method = "POST",
            url = url,
            headers = headers(profile, acceptSse = false),
            jsonBody = buildRequestBody(profile.model, messages, tools, stream = false, maxTokens = maxTokens)
        )
        try {
            transport.execute(req).use { resp ->
                val text = resp.readBodyText()
                if (resp.code !in 200..299) {
                    emit(LlmStreamEvent.Failed(sanitizeProviderError(resp.code, text, profile.apiKey), resp.code))
                    return@flow
                }
                emit(LlmStreamEvent.Completed(parseNonStreamJson(text)))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(LlmStreamEvent.Failed(sanitizeSecrets(e.message ?: "Ошибка сети", profile.apiKey)))
        }
    }.flowOn(Dispatchers.IO)

    private class MutableCall(
        var id: String = "",
        var name: String = "",
        val args: StringBuilder = StringBuilder()
    )

    internal suspend fun parseSseStream(
        stream: InputStream,
        onEvent: suspend (LlmStreamEvent) -> Unit
    ): LlmResponse {
        val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
        val content = StringBuilder()
        val reasoning = StringBuilder()
        val calls = linkedMapOf<Int, MutableCall>()
        var finishReason = ""
        val thinkParser = ThinkTagSplitter()

        while (true) {
            currentCoroutineContext().ensureActive()
            val rawLine = reader.readLine() ?: break
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(":")) continue
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") break
            val root = runCatching { wireJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
            val errorObj = root["error"]
            if (errorObj != null && errorObj !is JsonNull) {
                throw IOException(errorObj.toString().take(300))
            }
            val choices = root["choices"]?.jsonArray ?: continue
            val first = choices.firstOrNull()?.jsonObject ?: continue
            first["finish_reason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }
            val delta = first["delta"]?.jsonObject ?: continue

            val reasonDelta = delta.stringOrNull("reasoning_content") ?: delta.stringOrNull("reasoning")
            if (!reasonDelta.isNullOrEmpty()) {
                reasoning.append(reasonDelta)
                onEvent(LlmStreamEvent.ReasoningDelta(reasonDelta))
            }
            val textDelta = delta.stringOrNull("content")
            if (!textDelta.isNullOrEmpty()) {
                val (visible, hidden) = thinkParser.feed(textDelta)
                if (hidden.isNotEmpty()) {
                    reasoning.append(hidden)
                    onEvent(LlmStreamEvent.ReasoningDelta(hidden))
                }
                if (visible.isNotEmpty()) {
                    content.append(visible)
                    onEvent(LlmStreamEvent.ContentDelta(visible))
                }
            }
            val callDeltas = delta["tool_calls"]?.jsonArray
            if (callDeltas != null) {
                for (entry in callDeltas) {
                    val obj = entry.jsonObject
                    val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val slot = calls.getOrPut(index) { MutableCall() }
                    obj.stringOrNull("id")?.takeIf(String::isNotBlank)?.let { slot.id = it }
                    val fn = obj["function"]?.jsonObject
                    fn?.stringOrNull("name")?.let {
                        if (slot.name.isEmpty()) {
                            slot.name = it
                            onEvent(LlmStreamEvent.ToolCallProgress(index, it))
                        } else {
                            slot.name += it
                        }
                    }
                    fn?.stringOrNull("arguments")?.let { slot.args.append(it) }
                }
            }
        }
        val (tailVisible, tailHidden) = thinkParser.finish()
        if (tailHidden.isNotEmpty()) {
            reasoning.append(tailHidden)
            onEvent(LlmStreamEvent.ReasoningDelta(tailHidden))
        }
        if (tailVisible.isNotEmpty()) {
            content.append(tailVisible)
            onEvent(LlmStreamEvent.ContentDelta(tailVisible))
        }
        val finalCalls = calls.entries.sortedBy { it.key }.map { (index, slot) ->
            LlmToolCall(
                id = slot.id.ifBlank { "call_$index" },
                name = slot.name,
                arguments = slot.args.toString().ifBlank { "{}" }
            )
        }.filter { it.name.isNotBlank() }
        return LlmResponse(content.toString(), reasoning.toString(), finalCalls, finishReason)
    }

    internal fun parseNonStreamJson(raw: String): LlmResponse {
        val root = wireJson.parseToJsonElement(raw).jsonObject
        val errorObj = root["error"]
        if (errorObj != null && errorObj !is JsonNull) {
            throw IOException(errorObj.toString().take(300))
        }
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw IOException("Ответ API не содержит choices")
        val finishReason = choice.stringOrNull("finish_reason").orEmpty()
        val message = choice["message"]?.jsonObject
            ?: throw IOException("Ответ API не содержит message")
        val rawContent = message.stringOrNull("content").orEmpty()
        val explicitReason = message.stringOrNull("reasoning_content") ?: message.stringOrNull("reasoning").orEmpty()
        val (visible, embeddedReason) = extractThinkTags(rawContent)
        val combinedReason = listOf(explicitReason, embeddedReason).filter(String::isNotBlank).joinToString("\n")
        val calls = message["tool_calls"]?.jsonArray.orEmpty().mapIndexedNotNull { index, el ->
            val obj = el.jsonObject
            val fn = obj["function"]?.jsonObject ?: return@mapIndexedNotNull null
            val name = fn.stringOrNull("name")?.takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
            LlmToolCall(
                id = obj.stringOrNull("id")?.takeIf(String::isNotBlank) ?: "call_$index",
                name = name,
                arguments = fn.stringOrNull("arguments")?.ifBlank { "{}" } ?: "{}"
            )
        }
        return LlmResponse(visible, combinedReason, calls, finishReason)
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el: JsonElement = this[key] ?: return null
        return (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

internal fun extractThinkTags(text: String): Pair<String, String> {
    val splitter = ThinkTagSplitter()
    val (v1, h1) = splitter.feed(text)
    val (v2, h2) = splitter.finish()
    return (v1 + v2).trim() to (h1 + h2).trim()
}

internal class ThinkTagSplitter {
    private val openTag = "<think>"
    private val closeTag = "</think>"
    private val buffer = StringBuilder()
    private var inThink = false

    fun feed(chunk: String): Pair<String, String> {
        buffer.append(chunk)
        val visible = StringBuilder()
        val hidden = StringBuilder()
        while (buffer.isNotEmpty()) {
            val tag = if (inThink) closeTag else openTag
            val idx = buffer.indexOf(tag)
            if (idx >= 0) {
                val head = buffer.substring(0, idx)
                if (inThink) hidden.append(head) else visible.append(head)
                buffer.delete(0, idx + tag.length)
                inThink = !inThink
            } else {
                val keep = partialTagSuffixLength(buffer.toString(), tag)
                val emitLen = buffer.length - keep
                if (emitLen > 0) {
                    val head = buffer.substring(0, emitLen)
                    if (inThink) hidden.append(head) else visible.append(head)
                    buffer.delete(0, emitLen)
                }
                break
            }
        }
        return visible.toString() to hidden.toString()
    }

    fun finish(): Pair<String, String> {
        val rest = buffer.toString()
        buffer.clear()
        return if (inThink) "" to rest else rest to ""
    }

    private fun partialTagSuffixLength(text: String, tag: String): Int {
        val max = minOf(text.length, tag.length - 1)
        for (len in max downTo 1) {
            if (text.endsWith(tag.substring(0, len))) return len
        }
        return 0
    }
}

package ru.aktime.core.ai

import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class OpenAiCompatClientTest {
    @Test fun rejectsHttpAndCredentialsInBaseUrl() {
        assertTrue(runCatching { validateProviderBaseUrl("http://api.aitunnel.ru/v1/") }.isFailure)
        assertTrue(runCatching { validateProviderBaseUrl("https://user:pass@api.aitunnel.ru/v1/") }.isFailure)
        assertEquals("https://api.deepseek.com/", validateProviderBaseUrl("https://api.deepseek.com").toString())
        assertEquals("https://api.aitunnel.ru/v1/", validateProviderBaseUrl("https://api.aitunnel.ru/v1?foo=bar").toString())
    }

    @Test fun sanitizesSecretsAndBearerTokensInErrors() {
        val secret = "sk-aitunnel-SUPERSECRET12345"
        val cleaned = sanitizeProviderError(401, "Invalid key $secret and Bearer eyJhbGciOiJIUzI1NiJ9", secret)
        assertFalse(cleaned.contains(secret))
        assertFalse(cleaned.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(cleaned.contains("[REDACTED]"))
    }

    @Test fun requestBodyOmitsUnsupportedGroqAndGeminiFields() {
        val client = OpenAiCompatClient()
        val messages = listOf(
            LlmMessage("user", "Привет"),
            LlmMessage("assistant", null, listOf(LlmToolCall("call_1", "get_schedule", "{}"))),
            LlmMessage("tool", """{"ok":true}""", toolCallId = "call_1")
        )
        val tools = listOf(
            ToolSpec("get_schedule", ToolDomain.CORE, ToolKind.READ, "desc", """{"type":"object","properties":{}}""")
        )
        val raw = client.buildRequestBody("llama-3.3-70b-versatile", messages, tools, stream = true)
        val root = Json.parseToJsonElement(raw).jsonObject
        assertFalse(root.containsKey("logprobs"))
        assertFalse(root.containsKey("logit_bias"))
        assertFalse(root.containsKey("top_logprobs"))
        assertFalse(root.containsKey("n"))
        assertFalse(root.containsKey("response_format"))
        val toolMsg = root["messages"]!!.jsonArray[2].jsonObject
        assertFalse(toolMsg.containsKey("name"))
        assertEquals("call_1", toolMsg["tool_call_id"]!!.toString().trim('"'))
    }

    @Test fun parsesSseStreamWithToolCallDeltasAndThinkTags() = runTest {
        val sse = """
            data: {"choices":[{"delta":{"reasoning_content":"step1 "}}]}

            data: {"choices":[{"delta":{"content":"<thi"}}]}

            data: {"choices":[{"delta":{"content":"nk>hidden</think>Привет, "}}]}

            data: {"choices":[{"delta":{"content":"мир!"}}]}

            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"get_app","arguments":"{\"a\":"}}]}}]}

            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"_state","arguments":"1}"}}]},"finish_reason":"tool_calls"}]}

            data: [DONE]
        """.trimIndent()
        val transport = object : AiHttpTransport {
            override fun execute(request: AiHttpRequest) = AiHttpResponse(
                200, "text/event-stream", ByteArrayInputStream(sse.toByteArray())
            )
        }
        val profile = ProviderProfile("1", "Test", "deepseek", "https://api.deepseek.com/", "deepseek-flash", "sk-1234567890")
        val events = OpenAiCompatClient(transport).complete(profile, listOf(LlmMessage("user", "hi")), emptyList()).toList()
        val done = events.filterIsInstance<LlmStreamEvent.Completed>().single().response
        assertEquals("Привет, мир!", done.content)
        assertTrue(done.reasoning.contains("step1"))
        assertTrue(done.reasoning.contains("hidden"))
        assertEquals(1, done.toolCalls.size)
        assertEquals("c1", done.toolCalls[0].id)
        assertEquals("get_app_state", done.toolCalls[0].name)
        assertEquals("""{"a":1}""", done.toolCalls[0].arguments)
    }

    @Test fun fallsBackToNonStreamWhenServerRejectsSse() = runTest {
        val requests = mutableListOf<String>()
        val transport = object : AiHttpTransport {
            override fun execute(request: AiHttpRequest): AiHttpResponse {
                requests += request.jsonBody.orEmpty()
                return if (requests.size == 1) {
                    AiHttpResponse(415, "application/json", ByteArrayInputStream("""{"error":"stream unsupported"}""".toByteArray()))
                } else {
                    val body = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"Готово"}}]}"""
                    AiHttpResponse(200, "application/json", ByteArrayInputStream(body.toByteArray()))
                }
            }
        }
        val profile = ProviderProfile("1", "Test", "custom", "https://example.com/v1/", "m1", "sk-test-key-1234")
        val events = OpenAiCompatClient(transport).complete(profile, listOf(LlmMessage("user", "hi")), emptyList()).toList()
        assertEquals(2, requests.size)
        assertTrue(requests[0].contains("\"stream\":true"))
        assertTrue(requests[1].contains("\"stream\":false"))
        assertEquals("Готово", events.filterIsInstance<LlmStreamEvent.Completed>().single().response.content)
    }
}

package ru.aktime.core.ai

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class ProviderPreset(
    val id: String,
    val title: String,
    val baseUrl: String,
    val defaultModel: String,
    val mirrorUrl: String? = null,
    val hint: String = ""
) {
    AITUNNEL(
        id = "aitunnel",
        title = "AITunnel",
        baseUrl = "https://api.aitunnel.ru/v1/",
        defaultModel = "gpt-4o-mini",
        mirrorUrl = "https://ru-api.aitunnel.ru/v1/",
        hint = "Ключ sk-aitunnel-...; доступно зеркало ru-api."
    ),
    DEEPSEEK(
        id = "deepseek",
        title = "DeepSeek",
        baseUrl = "https://api.deepseek.com/",
        defaultModel = "deepseek-flash",
        hint = "Официальный OpenAI-compatible API DeepSeek."
    ),
    GEMINI(
        id = "gemini",
        title = "Google Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
        defaultModel = "gemini-2.5-flash",
        hint = "Ключ Google AI Studio; OpenAI-compatible эндпоинт."
    ),
    OPENROUTER(
        id = "openrouter",
        title = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1/",
        defaultModel = "openrouter/free",
        hint = "openrouter/free сам выбирает бесплатную модель с поддержкой tools."
    ),
    GROQ(
        id = "groq",
        title = "Groq",
        baseUrl = "https://api.groq.com/openai/v1/",
        defaultModel = "llama-3.3-70b-versatile",
        hint = "Быстрые бесплатные лимиты; выберите модель с tool calling."
    ),
    CUSTOM(
        id = "custom",
        title = "Свой HTTPS API",
        baseUrl = "",
        defaultModel = "",
        hint = "Любой OpenAI-compatible сервер только по HTTPS."
    );

    companion object {
        fun byId(id: String): ProviderPreset = entries.firstOrNull { it.id == id } ?: CUSTOM
    }
}

@Serializable
data class ProviderProfile(
    val id: String,
    val name: String,
    val preset: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val enabled: Boolean = true,
    val supportsStreaming: Boolean = true,
    val useMirror: Boolean = false
) {
    fun effectiveBaseUrl(): String {
        val p = ProviderPreset.byId(preset)
        return if (useMirror && !p.mirrorUrl.isNullOrBlank()) p.mirrorUrl else baseUrl
    }

    fun masked(): MaskedProviderProfile = MaskedProviderProfile(
        id = id,
        name = name,
        preset = preset,
        baseUrl = effectiveBaseUrl(),
        model = model,
        keyMask = maskApiKey(apiKey),
        hasKey = apiKey.isNotBlank(),
        enabled = enabled,
        supportsStreaming = supportsStreaming,
        useMirror = useMirror
    )
}

data class MaskedProviderProfile(
    val id: String,
    val name: String,
    val preset: String,
    val baseUrl: String,
    val model: String,
    val keyMask: String,
    val hasKey: Boolean,
    val enabled: Boolean,
    val supportsStreaming: Boolean,
    val useMirror: Boolean
)

fun maskApiKey(key: String): String {
    val trimmed = key.trim()
    if (trimmed.isEmpty()) return "Нет ключа"
    if (trimmed.length <= 6) return "••••"
    return "••••" + trimmed.takeLast(4)
}

fun validateProviderBaseUrl(raw: String): HttpUrl {
    val candidate = raw.trim()
    require(candidate.isNotEmpty()) { "Укажите HTTPS URL провайдера" }
    val url = candidate.toHttpUrlOrNull() ?: throw IllegalArgumentException("Некорректный URL провайдера")
    require(url.isHttps) { "Разрешён только HTTPS без открытого HTTP" }
    require(url.host.isNotBlank()) { "Укажите домен сервера" }
    require(url.username.isEmpty() && url.password.isEmpty()) { "URL не должен содержать логин или пароль" }
    val path = url.encodedPath.let { p ->
        when {
            p.isEmpty() -> "/"
            p.endsWith("/") -> p
            else -> "$p/"
        }
    }
    return url.newBuilder()
        .query(null)
        .fragment(null)
        .encodedPath(path)
        .build()
}

private val bearerRegex = Regex("""(?i)Bearer\s+[A-Za-z0-9._\-+/=]+""")
private val skKeyRegex = Regex("""\bsk-[A-Za-z0-9._\-]{8,}""")
private val googleKeyRegex = Regex("""\bAIza[A-Za-z0-9._\-]{10,}""")
private val groqKeyRegex = Regex("""\bgsk_[A-Za-z0-9._\-]{10,}""")

fun sanitizeSecrets(text: String, apiKey: String = ""): String {
    var result = text
    val key = apiKey.trim()
    if (key.length >= 4) result = result.replace(key, "[REDACTED]")
    result = result.replace(bearerRegex, "Bearer [REDACTED]")
    result = result.replace(skKeyRegex, "[REDACTED]")
    result = result.replace(googleKeyRegex, "[REDACTED]")
    result = result.replace(groqKeyRegex, "[REDACTED]")
    return result
}

fun sanitizeProviderError(code: Int, body: String, apiKey: String): String {
    val cleaned = sanitizeSecrets(body, apiKey)
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(360)
    val hint = when (code) {
        401 -> "Неверный API-ключ или доступ отклонён"
        403 -> "Нет доступа к этой модели или эндпоинту"
        404 -> "Не найден эндпоинт или модель — проверьте Base URL и ID модели"
        429 -> "Превышен лимит запросов провайдера. Повторите чуть позже"
        in 500..599 -> "Временная ошибка сервера провайдера"
        else -> "Ошибка API (HTTP $code)"
    }
    return if (cleaned.isNotEmpty()) "$hint: $cleaned" else hint
}

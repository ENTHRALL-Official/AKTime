package ru.aktime.core.guide

import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val MAX_SIZE = 12 * 1024 * 1024
private const val AGENT = "Mozilla/5.0 (compatible; AKTime/2.0; +https://arcotel.ru)"

fun isGuideUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme == "https" && uri.rawAuthority == "arcotel.ru" && uri.path.length > 1 &&
        uri.fragment == null && uri.path != "/index.php"
}.getOrDefault(false)

internal data class Resource(
    val code: Int, val bytes: ByteArray = byteArrayOf(), val etag: String = "", val modified: String = ""
)
internal fun interface SourceClient {
    fun request(url: String, prior: SourceCheck?): Resource
}

internal object PublicSites : SourceClient {
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES).callTimeout(45, TimeUnit.SECONDS).build()
    }
    override fun request(url: String, prior: SourceCheck?): Resource {
        require(isGuideUrl(url))
        val request = Request.Builder().url(url).header("User-Agent", AGENT).apply {
            prior?.etag?.takeIf(String::isNotBlank)?.let { header("If-None-Match", it) }
            prior?.modified?.takeIf(String::isNotBlank)?.let { header("If-Modified-Since", it) }
        }.build()
        return http.newCall(request).execute().use { response ->
            if (response.code != 200) return@use Resource(response.code)
            if (response.body.contentLength() > MAX_SIZE) throw IOException("size")
            val out = ByteArrayOutputStream()
            val input = response.body.byteStream()
            val buffer = ByteArray(16384)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_SIZE) throw IOException("size")
                out.write(buffer, 0, n)
            }
            Resource(200, out.toByteArray(), response.header("ETag").orEmpty(),
                response.header("Last-Modified").orEmpty())
        }
    }
}

private fun normalized(value: String): String =
    URLDecoder.decode(value.replace(":443/", "/").replace("+","%2B"), "UTF-8")

internal class Unverified(val reason: String) : IOException(reason)

internal fun SourceClient.verify(answer: GuideAnswer, prior: SourceCheck?): Resource {
    require(answer.official)
    if (answer.url != answer.sourceUrl) {
        val page = request(answer.sourceUrl, null)
        val dom = Jsoup.parse(page.bytes.decodeToString(), answer.sourceUrl)
        if (page.code != 200 || dom.select("input[type=password]").isNotEmpty() ||
            dom.select("a[href]").none { normalized(it.absUrl("href")) == normalized(answer.url) }) {
            throw Unverified("Не удалось найти вложение на странице АКТ.")
        }
    }
    val conditional = prior?.takeIf {
        it.checksum == answer.checksum && it.verified.isNotBlank() &&
            (it.etag.isNotBlank() || it.modified.isNotBlank()) && it.warning.isBlank()
    }
    val result = request(answer.url, conditional)
    if (result.code == 304 && conditional != null) return result
    when (result.code) {
        404 -> throw Unverified("Документ больше не найден.")
        200 -> Unit
        else -> throw Unverified("Не удалось открыть источник. Код ${result.code}.")
    }
    if (result.bytes.isEmpty() || result.bytes.size > MAX_SIZE)
        throw Unverified("Не удалось прочитать файл.")
    val content = result.bytes
    val canonical = when (answer.type) {
        "pdf" -> {
            if (!content.decodeToString(0, minOf(content.size, 5)).startsWith("%PDF-") ||
                "%%EOF" !in content.decodeToString(maxOf(content.size - 4096, 0)))
                throw Unverified("Не удалось распознать PDF.")
            content
        }
        "docx" -> {
            val isZip = content.size > 4 && content[0] == 0x50.toByte() && content[1] == 0x4b.toByte()
            if (!isZip) throw Unverified("Вместо документа получен другой файл.")
            content
        }
        "html" -> {
            val page = content.decodeToString()
            val html = Jsoup.parse(page)
            if (html.title().isBlank() || html.select("input[type=password]").isNotEmpty())
                throw Unverified("Вместо документа получена другая страница.")
            page.replace(Regex("""\?[0-9]{5,}(?=['"])"""), "").replace("\r\n","\n").encodeToByteArray()
        }
        else -> throw Unverified("Неизвестный тип документа.")
    }
    // Only a byte-identical, manually inspected edition may be marked verified.
    if (sha256(canonical) != answer.checksum)
        throw Unverified("Источник изменился. Нужна повторная проверка правил.")
    return result
}

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

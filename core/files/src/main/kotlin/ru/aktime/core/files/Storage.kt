package ru.aktime.core.files

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class MaterialProvider : FileProvider()

data class StoredFile(val id: String, val name: String, val mime: String, val size: Long, val source: String)
const val FILE_LIMIT = 24 * 1024 * 1024
private val suffixes = mapOf(
    "pdf" to "application/pdf", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "txt" to "text/plain", "html" to "text/html", "png" to "image/png", "jpg" to "image/jpeg", "webp" to "image/webp",
    "wav" to "audio/wav", "mp3" to "audio/mpeg", "ogg" to "audio/ogg", "m4a" to "audio/mp4", "flac" to "audio/flac"
)
internal fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
private val fileId = Regex("[a-f0-9]{64}\\.[a-z0-9]{2,4}")
fun localFile(context: Context, id: String): File {
    require(id.matches(fileId) && id.substringAfterLast('.') in suffixes) { "Некорректная ссылка на копию" }
    return File(context.filesDir,"materials/$id")
}
private fun storage(context: Context) = File(context.filesDir,"materials")
fun usage(context: Context) = storage(context).listFiles()?.sumOf { it.length() } ?: 0L
fun sourceAvailable(context: Context, source: String): Boolean {
    val uri = Uri.parse(source)
    return uri.scheme != "content" || runCatching {
        context.contentResolver.openAssetFileDescriptor(uri,"r")?.use { true } ?: false
    }.getOrDefault(false)
}

internal fun InputStream.limited(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val bytes = ByteArray(16384)
    while (true) {
        val n = read(bytes)
        if (n < 0) break
        require(out.size() + n <= limit) { "Содержимое слишком большое" }
        out.write(bytes,0,n)
    }
    return out.toByteArray()
}

internal fun detect(bytes: ByteArray, hint: String): String {
    val head = bytes.take(100).toByteArray().toString(Charsets.ISO_8859_1)
    return when {
        head.startsWith("%PDF-") -> "pdf"
        head.startsWith("PK\u0003\u0004") -> {
            require(docxXml(bytes).isNotEmpty()) { "Нужен DOCX с текстом" }
            "docx"
        }
        head.startsWith("\u0089PNG\r\n") -> "png"
        head.startsWith("\u00ff\u00d8\u00ff") -> "jpg"
        head.startsWith("RIFF") && head.drop(8).startsWith("WEBP") -> "webp"
        head.startsWith("RIFF") && head.drop(8).startsWith("WAVE") -> "wav"
        head.startsWith("OggS") -> "ogg"
        head.startsWith("fLaC") -> "flac"
        head.startsWith("ID3") || (head.length > 1 && head[0].code == 255 && head[1].code.and(224) == 224) -> "mp3"
        head.drop(4).startsWith("ftyp") && (hint.startsWith("audio/") || hint.endsWith(".m4a")) -> "m4a"
        head.trimStart().let { it.startsWith("<!doctype html",true) || it.startsWith("<html",true) } -> "html"
        bytes.isNotEmpty() && bytes.size <= 2_000_000 && bytes.none { it == 0.toByte() } &&
            Charsets.UTF_8.newDecoder().runCatching { decode(java.nio.ByteBuffer.wrap(bytes)) }.isSuccess -> "txt"
        else -> error("Поддерживаются PDF, DOCX, текст UTF-8, JPG, PNG, WebP и аудио. Можно внести текст вручную.")
    }
}

internal fun docxXml(bytes: ByteArray): ByteArray {
    // Never inflate arbitrary media in an untrusted ZIP. Bound total work, not only the target entry.
    ZipInputStream(bytes.inputStream()).use { zip ->
        var remaining = 32 * 1024 * 1024
        repeat(512) {
            val e = zip.nextEntry ?: error("Нет основного документа Word")
            if (e.name == "word/document.xml") return zip.limited(minOf(remaining,4 * 1024 * 1024))
            val buf = ByteArray(8192)
            while (true) {
                val n = zip.read(buf)
                if (n < 0) break
                remaining -= n
                require(remaining >= 0) { "Слишком большой документ" }
            }
        }
    }
    error("Слишком много частей DOCX")
}

private val lock = Any()
private fun store(context: Context, source: String, name: String, hint: String, bytes: ByteArray, quotaMb: Int): StoredFile {
    val suffix = detect(bytes, hint)
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    val id = "$hash.$suffix"
    val dest = localFile(context, id)
    synchronized(lock) {
        if (!dest.exists()) {
            require(usage(context) + bytes.size <= quotaMb * 1024L * 1024L) {
                "Лимит локальных копий исчерпан. Увеличьте его в настройках материалов."
            }
            dest.parentFile!!.mkdirs()
            val temp = File.createTempFile("import", ".tmp", dest.parentFile)
            try {
                temp.writeBytes(bytes)
                check(temp.renameTo(dest)) { "Не удалось сохранить копию" }
            } finally { temp.delete() }
        }
    }
    val title = name.substringAfterLast('/').substringAfterLast('\\').filterNot {
        it.isISOControl() || it in '\u202a'..'\u202e'
    }.trim().take(140).ifBlank { "Файл.$suffix" }
    return StoredFile(id, title, suffixes.getValue(suffix), bytes.size.toLong(), source)
}

suspend fun storeFile(context: Context, uri: Uri, quotaMb: Int = 128): StoredFile = withContext(Dispatchers.IO) {
    require(uri.scheme == "content" && !uri.authority.isNullOrBlank()) { "Выберите файл через системное меню" }
    val resolver = context.contentResolver
    val name = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull().orEmpty()
    val bytes = resolver.openInputStream(uri)?.use { it.limited(FILE_LIMIT) } ?: error("Повторно выберите файл")
    store(context,uri.toString(),name,resolver.getType(uri) ?: name,bytes,quotaMb)
}
private val web by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build() }

suspend fun downloadGuide(context: Context, url: String, wifiOnly: Boolean, quotaMb: Int = 128): StoredFile =
    withContext(Dispatchers.IO) {
        if (wifiOnly) {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: error("Сеть недоступна")
            check(cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                "Выбрана загрузка по Wi-Fi. Подключитесь к сети и повторите."
            }
        }
        val address = requireNotNull(url.toHttpUrlOrNull())
        require(address.isHttps && address.host in setOf("arcotel.ru","www.arcotel.ru","sut.ru","www.sut.ru") &&
            address.username.isBlank() && address.password.isBlank() && address.port == 443) { "Нужна официальная ссылка АКТ" }
        web.newCall(Request.Builder().url(address).build()).execute().use { response ->
            check(response.isSuccessful) { "Документ недоступен. Откройте раздел колледжа." }
            val bytes = response.body.byteStream().use { it.limited(FILE_LIMIT) }
            val type = detect(bytes, address.toString())
            require(type != "html" || address.encodedPath.substringAfterLast('/').let {
                !it.contains('.') || it.endsWith(".html")
            }) { "Вместо файла вернулась страница. Проверьте источник." }
            store(context,url,address.pathSegments.last(),url,bytes,quotaMb)
        }
    }

fun openOriginal(context: Context, id: String) {
    val file = localFile(context,id)
    check(file.isFile) { "Выберите оригинал снова" }
    val content = FileProvider.getUriForFile(context,"${context.packageName}.materials",file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(content, suffixes[id.substringAfterLast('.')])
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(intent)
}

fun failure(e: Throwable): String = when (e) {
    is SecurityException, is FileNotFoundException -> "Нет доступа. Выберите файл повторно."
    is android.content.ActivityNotFoundException -> "На устройстве нет подходящего приложения"
    is IOException -> "Не удалось прочитать или записать файл. Проверьте подключение и доступ."
    is UnsatisfiedLinkError -> "Распознавание не поддерживается устройством. Введите текст вручную."
    is IllegalStateException, is IllegalArgumentException -> e.message?.takeIf { it.firstOrNull()?.let { ch -> ch in 'А'..'Я' } == true }
        ?: "Проверьте формат и повторите"
    else -> "Не удалось обработать. Повторите или внесите текст вручную."
}

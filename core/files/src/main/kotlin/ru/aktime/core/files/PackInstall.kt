package ru.aktime.core.files

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val client by lazy { OkHttpClient.Builder().followSslRedirects(false).build() }

internal fun sources(url: String) = when {
    url.startsWith(CENTRAL) -> listOf(url, url.replace(CENTRAL,"https://repo1.maven.org/maven2/"),
        url.replace(CENTRAL,"https://maven-central.storage-download.googleapis.com/maven2/"))
    url.startsWith(LANG) -> listOf(url, url.replace(LANG,"https://cdn.jsdelivr.net/gh/tesseract-ocr/tessdata_fast@4.1.0/"))
    else -> listOf(url)
}

// HTTP 200 is allowed for mirrors that ignore Range. Never trust a server-supplied offset or size.
internal suspend fun InputStream.readSection(skip: Int, length: Int, done: (Int) -> Unit): ByteArray {
    val bytes = ByteArray(length)
    var position = -skip
    while (position < length) {
        currentCoroutineContext().ensureActive()
        val n = if (position < 0) read(bytes,0,minOf(length,-position))
            else read(bytes,position,minOf(length-position,65536))
        if (n < 0) throw EOFException()
        position += n
        if (position > 0) done(position)
    }
    return bytes
}

private suspend fun fetch(url: String, start: Int, end: Int, block: suspend (InputStream, Int) -> Unit) {
    var last: IOException? = null
    for (mirror in sources(url)) {
        currentCoroutineContext().ensureActive()
        val request = Request.Builder().url(mirror).header("Accept-Encoding","identity").apply {
            if (start > 0) header("Range","bytes=$start-${end-1}")
        }.build()
        try {
            client.newCall(request).execute().use { response ->
                val skip = when {
                    response.code == 200 -> start
                    response.code == 206 && response.header("Content-Range")?.startsWith("bytes $start-") == true -> 0
                    else -> throw IOException("HTTP ${response.code}")
                }
                block(response.body.byteStream(), skip)
            }
            return
        } catch (e: IOException) { last = e }
    }
    throw requireNotNull(last)
}

private suspend fun Pack.save(context: Context, part: Piece, input: InputStream, done: (Int) -> Unit) {
    val target = if (part == voiceArchive) File(context.noBackupFilesDir, part.name) else target(context,part)
    target.parentFile!!.mkdirs()
    val temp = File(target.parentFile, target.name+".part")
    try {
        check(!temp.exists() || temp.delete())
        temp.outputStream().use { out ->
            // Open first, then make the file immutable to other writers before the first byte.
            check(temp.setReadOnly())
            var count = 0
            val buffer = ByteArray(65536)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                if (count > part.size) throw IOException("Invalid length")
                out.write(buffer,0,n)
                done((count.toLong()*part.packed/part.size).toInt())
            }
            out.fd.sync()
        }
        if (part == voiceArchive) unpackVerifiedVoiceModel(context,temp)
        else {
            if (!temp.valid(part.size,part.sha)) throw IOException("Invalid recognition file")
            check(temp.renameTo(target))
        }
    } finally { temp.delete() }
}

internal suspend fun Pack.extractSection(context: Context, parts: List<Piece>, bytes: ByteArray) {
    val start = parts.minOf { it.start }
    for (part in parts) {
        val decoder = Inflater(true)
        try {
            val stream = ByteArrayInputStream(bytes,part.start-start,part.packed)
            InflaterInputStream(stream,decoder).use { save(context,part,it) {} }
        } finally { decoder.end() }
    }
}

internal suspend fun Pack.install(
    context: Context,
    local: (() -> InputStream)? = null,
    progress: (Float) -> Unit = {}
) = withContext(Dispatchers.IO) {
    lock.withLock {
        try {
            val missing = missing(context, true)
            if (missing.isEmpty()) return@withLock
            val needed = missing.sumOf { it.size.toLong() } + if (voiceArchive in missing) 96_000_000 else 1_000_000
            check(context.noBackupFilesDir.usableSpace >= needed) { "Освободите место. Нужно ${needed/1000000+1} МБ" }
            val total = missing.sumOf { it.packed }
            var received = 0
            fun report(delta: Int) = progress(((received+delta).toFloat()/total).coerceIn(0f, 0.99f))
            if (local != null) {
                // No paths from the untrusted archive are ever used for writing.
                val pending = missing.associateBy { it.name }.toMutableMap()
                val allowed = (if (this@install == Pack.VOICE) files()+voiceArchive else files()).associateBy { it.name }.toMutableMap()
                ZipInputStream(local().buffered()).use { zip ->
                    while (pending.isNotEmpty()) {
                        currentCoroutineContext().ensureActive()
                        val entry = zip.nextEntry ?: error("Неполный пакет")
                        val part = allowed.remove(entry.name) ?: error("Проверьте выбранный пакет")
                        check(entry.size == -1L || entry.size == part.size.toLong()) { "Пакет для другого процессора" }
                        if (pending.remove(entry.name) != null) {
                            save(context,part,zip,::report)
                            received += part.packed
                        } else {
                            var bytes = 0
                            val buffer = ByteArray(65536)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = zip.read(buffer)
                                if (count < 0) break
                                bytes += count
                                check(bytes <= part.size)
                            }
                        }
                    }
                }
            } else for ((url,parts) in missing.groupBy { it.source }) {
                val start = parts.minOf { it.start }
                val end = parts.maxOf { it.start+it.packed }
                fetch(url,start,end) { input, skip ->
                    if (start == 0) save(context,parts.single(),input,::report)
                    else extractSection(context,parts,input.readSection(skip,end-start,::report))
                }
                received += parts.sumOf { it.packed }
            }
            check(missing(context, true).isEmpty())
            progress(1f)
        } finally { revision.update { it+1 } }
    }
}

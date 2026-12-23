package ru.aktime.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File

internal fun bitmap(file: File, limit: Int = 2450): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path,opts)
    require(opts.outWidth > 0 && opts.outHeight > 0) { "Повреждённое фото" }
    opts.inJustDecodeBounds = false
    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
    while (maxOf(opts.outWidth,opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > limit) {
        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
    }
    return requireNotNull(BitmapFactory.decodeFile(file.path,opts)) { "Не удалось прочитать фото" }
}

private suspend fun ocr(context: Context,file: File): String = Pack.TEXT.lock.withLock {
    NativeBridge.prepare(context, Pack.TEXT)
    val dir = Pack.TEXT.data(context)
    val t = TessBaseAPI()
    fun read(b: Bitmap) = try {
        t.setImage(b)
        t.getUTF8Text().orEmpty().trim()
    } finally { b.recycle() }
    try {
        check(t.init(dir.absolutePath,"rus+eng")) { "Не удалось открыть словари" }
        if (file.extension != "pdf") return@withLock read(bitmap(file))
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                require(pdf.pageCount <= 60) { "Разделите документ на части по 60 страниц" }
                val result = StringBuilder()
                repeat(pdf.pageCount) { i ->
                    currentCoroutineContext().ensureActive()
                    pdf.openPage(i).use { page ->
                        val scale = 1850.0 / maxOf(page.width,page.height)
                        val b = Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
                            (page.height*scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE)
                        page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        result.appendLine(read(b)).appendLine()
                    }
                }
                result.toString()
            }
        }
    } finally { t.recycle() }
}

internal fun extractDocx(bytes: ByteArray): String {
    val doc = Jsoup.parse(docxXml(bytes).toString(Charsets.UTF_8),"",Parser.xmlParser())
    return doc.getElementsByTag("w:p").joinToString("\n") { p ->
        p.getElementsByTag("w:t").joinToString("") { it.wholeText() }
    }
}

suspend fun readText(context: Context, id: String): String = withContext(Dispatchers.IO) {
    val file = localFile(context,id)
    check(file.isFile) { "Копия не найдена. Выберите оригинал ещё раз." }
    val text = when (file.extension) {
        "txt" -> file.readText()
        "html" -> Jsoup.parse(file,"UTF-8").body().wholeText()
        "docx" -> extractDocx(file.readBytes())
        "pdf", "png", "jpg", "webp" -> ocr(context,file)
        else -> transcribe(context,file)
    }
    require(text.isNotBlank()) { "Не удалось разобрать текст. Проверьте оригинал или введите вручную." }
    require(text.length <= 250_000) { "Разделите текст на части до 250 000 символов" }
    text.trim()
}

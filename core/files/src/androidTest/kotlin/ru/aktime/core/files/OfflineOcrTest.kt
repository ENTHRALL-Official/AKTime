package ru.aktime.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineOcrTest {
    @Test fun spokenTask() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
        org.junit.Assume.assumeTrue("Укажите папку с проверенным files-ru.zip через -PaktimeVoiceFixtures",
            assets.list("").orEmpty().contains("files-ru.zip"))
        val archive = java.io.File.createTempFile("fixture",".zip",app.cacheDir)
        val id="8".repeat(64)+".wav"
        val f=localFile(app,id)
        f.parentFile!!.mkdirs()
        try {
            assets.open("files-ru.zip").use { input -> archive.outputStream().use { input.copyTo(it) } }
            Pack.VOICE.remove(app)
            installNative(app,Pack.VOICE)
            unpackVerifiedVoiceModel(app,archive)
            assertTrue(Pack.VOICE.status(app,true).ready)
            assets.open("speech-check.wav").use { input -> f.outputStream().use { input.copyTo(it) } }
            val text=readText(app,id).lowercase()
            assertTrue(text,text.contains("завтра"))
            assertTrue(text,text.contains("практик") || text.contains("отч") || text.contains("документ"))
            Pack.VOICE.remove(app)
            assertTrue(f.isFile && Pack.VOICE.status(app).used == 0L)
        } finally { archive.delete(); f.delete() }
    }

    @Test fun photographedTask() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val id="7".repeat(64)+".png"
        val f=localFile(app,id)
        f.parentFile!!.mkdirs()
        try {
            Pack.TEXT.remove(app)
            installNative(app, Pack.TEXT)
            val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
            val dir = Pack.TEXT.data(app).resolve("tessdata").apply { mkdirs() }
            for (name in listOf("rus.traineddata","eng.traineddata")) {
                assets.open("tessdata/$name").use { src -> dir.resolve(name).outputStream().use { src.copyTo(it) } }
            }
            assertTrue(Pack.TEXT.status(app,true).ready)
            val b=Bitmap.createBitmap(1320,440,Bitmap.Config.ARGB_8888)
            val c=Canvas(b)
            c.drawColor(Color.WHITE)
            val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK;textSize=68f }
            c.drawText("Задание по информатике",80f,120f,pen)
            c.drawText("Подготовить отчёт",80f,240f,pen)
            c.drawText("Количество страниц 120",80f,360f,pen)
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
            b.recycle()
            val text=readText(app,id).lowercase()
            assertTrue(text,text.contains("задание"))
            assertTrue(text,text.contains("120"))
            Pack.TEXT.remove(app)
            assertTrue(f.isFile && Pack.TEXT.status(app).used == 0L)
        } finally { f.delete() }
    }
}

private suspend fun installNative(app: Context, pack: Pack) {
    val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context.assets
    for ((url,parts) in pack.files().filter { it.start > 0 }.groupBy { it.source }) {
        val name = url.substringAfterLast('/')
        val start = parts.minOf { it.start }
        val length = parts.maxOf { it.start + it.packed } - start
        val bytes = assets.open(name).use { it.readSection(start,length) {} }
        pack.extractSection(app,parts,bytes)
    }
}

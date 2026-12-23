package ru.aktime.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35])
class ExportTest {
    @Test fun syntheticPractice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val root = File("build/test-output").apply { mkdirs() }
        val id = "a".repeat(64)+".jpg"
        val f = localFile(ctx,id)
        f.parentFile!!.mkdirs()
        val bmp = Bitmap.createBitmap(640,300,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        canvas.drawText("Задание № 4. Печать 120",24f,120f,Paint().apply { textSize=38f; color=Color.BLACK })
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG,92,it) }
        bmp.recycle()
        f.copyTo(File(root,"task.jpg"),overwrite=true)
        val rows = (1..65).filter { it!=3 }.map { n ->
            Entry(java.time.LocalDate.of(2026,2,1).plusDays(n.toLong()-1L).toString(),
                "Учебный тест $n. Проверка устройства и ввод данных. Кириллица, числа 10 20 30.","2 ч 30 мин",
                if(n==7) "Нужна" else "По отметке студента", "Номер $n",if(n==7) id else "")
        }
        val paper = Paper("Дневник практики · черновик",listOf("Тестовая организация"),rows)
        val docx = File(root,"test.docx")
        docx.outputStream().use { writeDocx(ctx,paper,it) }
        assertTrue(extractDocx(docx.readBytes()).contains("Учебный тест 65"))
        val pdf = File(root,"test.pdf")
        pdf.outputStream().use { writePdf(ctx,paper,it) }
        assertTrue(pdf.readBytes().take(5).toByteArray().decodeToString()=="%PDF-")
    }
    @Test fun practiceTemplate() {
        val input=File("../../tools/guide/.cache/4_129_TO_formaTL2025.docx")
        val fields=CoverFields("Учебная мастерская & К","Сети","СЕТИ-00","14")
        assertThrows(IllegalArgumentException::class.java) { fillCover(byteArrayOf(0,1),fields) }
        org.junit.Assume.assumeTrue("Для проверки бланка загрузите источники АКТ",input.isFile)
        val result=fillCover(input.readBytes(),fields)
        val text=extractDocx(result)
        assertTrue(text.contains(fields.org) && text.contains(fields.specialty))
        assertTrue(text.contains(fields.group) && text.contains("по ПМ.14"))
        assertTrue(text.contains("(Подпись)"))
        File("build/test-output").apply { mkdirs() }.resolve("test-cover.docx").writeBytes(result)
    }
    @Test fun malformedAndUnsafe() {
        assertThrows(IllegalArgumentException::class.java) { localFile(ApplicationProvider.getApplicationContext(),"../bad") }
        assertThrows(IllegalArgumentException::class.java) { ByteArray(11).inputStream().limited(10) }
        assertThrows(IllegalStateException::class.java) { detect(byteArrayOf(0,0,0),"test.jpg") }
        assertEquals("txt",detect("Отчёт 2".toByteArray(),"text/plain"))
    }
}

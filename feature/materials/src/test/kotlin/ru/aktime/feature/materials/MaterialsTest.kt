package ru.aktime.feature.materials

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.model.Note

class MaterialsTest {
    @Test fun latestFirstAndRestore() {
        val first=Note("materials","1","Отчёт",mapOf("file" to "a.jpg"),100)
        val second=Note("materials","2","Отчёт",mapOf("root" to "1","file" to "b.jpg"),200)
        val other=first.copy(id="3",updated=300)
        assertEquals(listOf(second,first),versions(listOf(other,first,second),"1"))
        val restored=first.copy(id="4",updated=400,fields=first.fields+("root" to "1"))
        val history=versions(listOf(other,first,second,restored),"1")
        assertEquals("a.jpg",history.first()["file"])
        assertEquals("b.jpg",history[1]["file"])
        assertEquals(3,history.size)
    }
    @Test fun contentSearch() {
        val item=Note("materials","1","Фото",mapOf("text" to "Расчёт 5-7","subject" to "Сети"))
        assertTrue(matches(item,"расчет 57"))
        assertTrue(matches(item,"СЕТИ"))
        assertFalse(matches(item,"ОСНОВЫ"))
    }
    @Test fun longRecognizedTextIsKeptUpToExtractionLimit() {
        val text="а".repeat(40_000)
        assertEquals(text,materialText(text))
        assertEquals(MATERIAL_TEXT_LIMIT,materialText("а".repeat(MATERIAL_TEXT_LIMIT+1)).length)
    }
}

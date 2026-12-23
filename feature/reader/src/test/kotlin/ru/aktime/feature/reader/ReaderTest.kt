package ru.aktime.feature.reader

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.model.Note

class ReaderTest {
    @Test fun preserveRows() {
        val input="\nРасчёт № 15\r\n\n Строка А   120    0.05\nБ — 17"
        val expected=listOf("Расчёт № 15","Строка А   120    0.05","Б — 17")
        assertEquals(expected,paragraphs(input))
        assertEquals(expected[1],paragraphs(input)[1])
    }
    @Test fun splitLongParagraphs() {
        val raw="я".repeat(6600)
        val parts=paragraphs(raw)
        assertTrue(parts.all { it.length<=2400 })
        assertEquals(raw,parts.joinToString(""))
        assertTrue(paragraphs(" \n\r ").isEmpty())
    }
}

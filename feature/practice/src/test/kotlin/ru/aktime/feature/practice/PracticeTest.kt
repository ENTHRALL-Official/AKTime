package ru.aktime.feature.practice

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.model.Note

class PracticeTest {
    @Test fun validateDatesBeforeOpeningDiary() {
        assertNull(practicePeriod("16:30","17:20"))
        assertNull(practicePeriod("","2026-12-19"))
        assertNull(practicePeriod("2026-02-29","2026-03-01"))
        assertNull(practicePeriod("2026-02-02","2026-02-01"))
        assertNull(practicePeriod("2026-02-01","2028-02-02"))
        assertNotNull(practicePeriod("2026-02-01","2028-02-01"))
    }

    @Test fun gapsAndMissingSignatures() {
        val start=LocalDate.of(2026,12,14)
        val work=Note("practice","123","Проверка",mapOf("start" to "$start","end" to "${start.plusDays(2)}",
            "mentor" to "Руководитель","contact" to "ПРИВАТНЫЙ КОНТАКТ"))
        val row=Note("diary","1","Работа", mapOf("date" to "$start","minutes" to "95","photo" to "img"))
        val end=start.plusDays(2)
        val rows=listOf(row.change("date" to "$end","signed" to "true"),row)
        assertEquals(listOf(start.plusDays(1)),missing(start,end,rows,true))
        val doc=paper(work,rows,false)
        assertEquals("1 ч 35 мин",doc.rows.first().duration)
        assertEquals(1,doc.rows.count { it.signature=="Нужна" })
        assertTrue(doc.rows.none { it.photo.isNotBlank() })
        assertTrue(doc.lines.none { it.contains("ПРИВАТНЫЙ") })
        assertEquals("img",paper(work,rows,true).rows.first().photo)
    }
    @Test fun noPhantomWeekends() {
        val saturday=LocalDate.of(2026,12,19)
        assertTrue(missing(saturday,saturday.plusDays(1),emptyList(),true).isEmpty())
        assertEquals(2,missing(saturday,saturday.plusDays(1),emptyList(),false).size)
    }
}

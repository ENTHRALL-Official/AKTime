package ru.aktime.feature.schedule

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.aktime.core.model.Note

class StudyRecordsTest {
    private fun grade(value: String, received: String, worked: String = "") =
        Note(gradesModule, value, "Математика", mapOf("grade" to value, "received" to received, "worked" to worked))

    @Test fun creditResultsNeverEnterMean() {
        val date = "2026-09-10"
        val notes = listOf("5", "4", "3", "Зачёт", "Незачёт").map { grade(it, date) }
        assertEquals("4,00", averageGrade(notes))
        assertEquals("—", averageGrade(notes.takeLast(2)))
    }

    @Test fun dayUsesReceiptDate() {
        val notes = listOf(grade("5", "2026-09-10", "2026-09-07"))
        assertEquals(emptyList<Note>(), notes.gradesOn(LocalDate.parse("2026-09-07")))
        assertEquals(notes, notes.gradesOn(LocalDate.parse("2026-09-10")))
    }

    @Test fun teacherInitialsIgnoreSpacingButRemainDistinct() {
        assertEquals(teacherKey("Иванова А. Б."), teacherKey("иванова а.б."))
        org.junit.Assert.assertNotEquals(teacherKey("Иванова А. Б."), teacherKey("Иванова А. В."))
    }
}

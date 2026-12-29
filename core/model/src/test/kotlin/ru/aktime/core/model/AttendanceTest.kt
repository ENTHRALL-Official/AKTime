package ru.aktime.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttendanceTest {
    private val day = LocalDate.of(2026, 12, 14)
    private val lesson = Lesson(day.toString(), 1, "Математика", "Математика", teacher = "Иванова А. А.")
    private val base = Week("1", day.toString(), 16, true, "", null, null, listOf(lesson))
    private val mark = AttendancePair.from("1", lesson).note("mark", "10:05")
    private val before = day.atTime(8, 0)

    @Test fun unchangedSlotKeepsMarkWhenRoomAndTeacherChange() {
        val updated = base.copy(lessons = listOf(lesson.copy(room = "112", teacher = "Петров Б. Б.")))
        assertEquals(mark, reconcileAttendance(mark, base, updated, before))
    }

    @Test fun moveAndReplacementRequireConfirmation() {
        val moved = lesson.copy(date = day.plusDays(1).toString())
        val replacement = lesson.copy(subject = "Физика", raw = "Физика")
        listOf(moved, replacement).forEach { change ->
            val updated = base.copy(lessons = listOf(change))
            val pending = reconcileAttendance(mark, base, updated, before)
            assertEquals("pending", pending["status"])
            assertEquals(change.subject, LessonRef.parse(pending["candidate/0"])?.subject)
            assertEquals(pending, reconcileAttendance(pending, base, updated, before))
        }
    }

    @Test fun cancellationOnlyAffectsFutureMarks() {
        val empty = base.copy(lessons = emptyList())
        assertEquals("cancelled", reconcileAttendance(mark, base, empty, before)["status"])
        assertEquals(mark, reconcileAttendance(mark, base, empty, day.atTime(10, 5)))
        assertTrue(AttendancePair.from("1", lesson).finished(day.atTime(9, 45), shortened = true))
    }
}

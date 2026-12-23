package ru.aktime.core.study

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PlanChecksTest {
    @Test fun overnightShiftIncludesBothTripsAndRest() {
        val shift=ru.aktime.core.model.Note("shifts","night","",mapOf(
            "date" to "2026-12-17","start" to "22:00","end" to "06:00","travel" to "30"))
        val reserved=requireNotNull(shift.shiftCommitment(60))
        assertEquals(java.time.LocalDateTime.parse("2026-12-17T21:30"),reserved.start)
        assertEquals(java.time.LocalDateTime.parse("2026-12-18T07:30"),reserved.end)
    }
    @Test fun capacity() {
        assertEquals(List(8) { 5 },spreadQuestions(40,List(8) { 150 }))
        assertEquals(listOf(10,0,30),spreadQuestions(40,listOf(60,0,180)))
        assertEquals(listOf(0),spreadQuestions(3,listOf(0)))
    }
    @Test fun directions() {
        val date=LocalDate.of(2026,12,18)
        val lesson=Window(date.atTime(10,25),date.atTime(12,0))
        val earlier=Window(date.atTime(8,0),date.atTime(10,10))
        val later=Window(date.atTime(11,40),date.atTime(14,0))
        assertTrue(earlier.conflictHint(lesson,30)!!.contains("09:55"))
        assertTrue(later.conflictHint(lesson,30)!!.contains("12:30"))
        assertNull(earlier.conflictHint(lesson,0))
    }
}

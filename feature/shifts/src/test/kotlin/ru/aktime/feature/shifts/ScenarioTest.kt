package ru.aktime.feature.shifts

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun shiftsScenario() {
        val a=LocalDate.parse("2026-12-31")
        assertEquals(listOf(a,a.plusDays(1),a.plusDays(4)),repeatDays(a,5,2,2))
        val work=Note("shifts","1","Смена",mapOf("date" to a.toString(),"start" to "16:30","end" to "01:30")).interval()!!
        val travel=Window(a.atTime(14,25),a.atTime(16,0)).expand(40)
        assertTrue(work.intersects(travel))
        assertEquals(10,Window(work.start,travel.end).minutes)
        assertEquals(540,work.minutes)
    }
}

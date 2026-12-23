package ru.aktime.feature.planner

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun plannerScenario() {
        val a=LocalDateTime.parse("2026-12-17T10:00")
        val free=Window(a,a.plusHours(5)).gaps(listOf(Window(a.plusHours(1),a.plusHours(3))))
        assertEquals(120,allocate(300,free,true,0).missing)
        assertEquals(2,allocate(300,free,true,0).slots.size)
        assertEquals(300,allocate(300,free,false,0).missing)
    }
}

package ru.aktime.feature.contacts

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun contactsScenario() {
        val a=LocalDateTime.parse("2026-12-17T09:00")
        val day=Window(a,a.plusHours(8))
        assertEquals(1,day.gaps(listOf(Window(a.plusMinutes(10),a.plusHours(4))),30).size)
        assertTrue(day.gaps(listOf(day),30).isEmpty())
    }
}

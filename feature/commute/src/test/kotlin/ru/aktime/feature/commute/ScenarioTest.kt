package ru.aktime.feature.commute

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun commuteScenario() {
        val a=LocalDateTime.parse("2026-12-17T08:30")
        assertEquals("07:45",departure(a,35,10).toLocalTime().toString())
        assertEquals("10:45",departure(a.plusMinutes(170),35,0).toLocalTime().toString())
    }
}

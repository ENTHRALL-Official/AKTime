package ru.aktime.feature.review

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun reviewScenario() {
        assertEquals(listOf(1,2,4),(0..2).map { interval(1,it) })
        assertEquals(8,interval(4,2))
        assertEquals(365,interval(365,2))
    }
}

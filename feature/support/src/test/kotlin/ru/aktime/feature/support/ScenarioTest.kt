package ru.aktime.feature.support

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun supportScenario() {
        assertNotEquals(year(LocalDate.parse("2026-08-31")),year(LocalDate.parse("2026-09-01")))
        assertEquals(2026,year(LocalDate.parse("2027-01-01")))
    }
}

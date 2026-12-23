package ru.aktime.feature.catchup

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun catchupScenario() {
        assertEquals(3,LocalDate.parse("2026-12-31").through(LocalDate.parse("2027-01-02")).size)
        val note=Note("catchup","a","SQL",mapOf("done" to "true","group" to "g"))
        assertTrue(note.forStudent("g",2))
        assertFalse(note.forStudent("a",1))
        assertEquals("true",note.change("material" to "doc")["done"])
    }
}

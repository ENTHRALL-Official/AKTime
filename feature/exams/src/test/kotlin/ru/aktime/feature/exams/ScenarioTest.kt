package ru.aktime.feature.exams

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun examsScenario() {
        val q=topics(((1..40).toList()+1).joinToString("\n"))
        assertEquals(40,q.size)
        assertEquals(5,portion(q.size,10-2))
        assertEquals(6,portion(q.size,7))
    }
}

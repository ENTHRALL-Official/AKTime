package ru.aktime.feature.career

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun careerScenario() {
        assertTrue(matches("Требуется SQL","Kotlin, SQL"))
        assertFalse(matches("PostgreSQL","SQL"))
        val n=Note("career","1","База данных",mapOf("public" to "1","skills" to "SQL","contact" to "secret"))
        assertEquals(listOf("База данных","SQL"),resume(listOf(n,n.copy(title="Скрытый").change("public" to "0"))))
    }
}

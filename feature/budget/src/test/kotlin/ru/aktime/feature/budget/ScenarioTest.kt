package ru.aktime.feature.budget

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun budgetScenario() {
        val values=listOf("3000","600","300","500").mapIndexed { i,v->Note("budget",v,kinds[i],mapOf("amount" to kopecks(v).toString())) }
        assertEquals(20000L,balance(values)/8)
        assertEquals(-140000L,balance(values.drop(1)))
        assertNull(kopecks("1.002"))
        assertEquals(125L,kopecks("1,25"))
    }
}

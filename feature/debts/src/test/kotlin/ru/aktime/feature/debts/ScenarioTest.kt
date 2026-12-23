package ru.aktime.feature.debts

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun debtsScenario() {
        val work=Note("debts","7","Защита",mapOf("task" to "3"))
        val updated=listOf(0,2,1,2,3,4).fold(work) { n,i->n.change("state" to stages[i],"history" to n["history"]+i) }
        assertEquals("Принято",updated["state"])
        assertEquals("021234",updated["history"])
        assertEquals("3",updated["task"])
    }
}

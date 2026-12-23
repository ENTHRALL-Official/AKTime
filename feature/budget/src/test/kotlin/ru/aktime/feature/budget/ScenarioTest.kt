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

    @Test fun futureIncomeDoesNotRaiseAvailableBudget() {
        val today = LocalDate.of(2026, 12, 17)
        val end = today.plusDays(5)
        fun entry(id: String, kind: String, amount: Long, date: LocalDate) =
            Note("budget", id, kind, mapOf("amount" to amount.toString(), "date" to date.toString()))
        val wallet = listOf(
            entry("balance", "Поступление", 300000, today),
            entry("reserve", "Резерв", 30000, today),
            entry("expected", "Поступление", 100000, today.plusDays(1)),
            entry("payment", "Платёж", 60000, end),
            entry("later", "Расход", 99000, end.plusDays(1)),
        ).spending(today, end)
        assertEquals(210000L, wallet.available)
        assertEquals(310000L, wallet.forecast)
    }
}

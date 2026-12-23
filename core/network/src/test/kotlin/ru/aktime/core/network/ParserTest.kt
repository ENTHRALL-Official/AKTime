package ru.aktime.core.network

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import ru.aktime.core.model.*

class ParserTest {
    private fun fixture(name: String) = javaClass.getResourceAsStream("/$name.html")!!.bufferedReader().use { it.readText() }
    private val mon = LocalDate.parse("2026-12-14")
    private fun week(file: String, group: String, date: LocalDate = mon) =
        ArcotelParser.week(fixture(file), group, date)

    @Test fun fullCatalogOnly() {
        val all = ArcotelParser.catalog(fixture("catalog"))
        assertEquals(47, all.count { !it.program })
        assertEquals(12, all.count { it.program })
        assertEquals("1001", all.search(" дЕмО – 62 ").single().id)
        assertThrows(IllegalArgumentException::class.java) { ArcotelParser.catalog(fixture("ispp")) }
    }

    @Test fun variantsAndBells() {
        val week = week("ispp", "1002")
        assertTrue(week.even)
        assertEquals(16, week.number)
        assertEquals("2026-12-21", week.next)
        val variants = week.slots(mon.plusDays(3), 0, false).single { it.number == 2 }.courses.single().variants
        assertEquals(listOf(1, 2), variants.map { it.subgroup })
        assertEquals(listOf("201", "202"), variants.map { it.room })
        assertEquals("Корпус А", variants.first().building)
        assertTrue(variants.last().teacher == "Преподаватель Б")
        assertTrue(week.lessons.first { it.number == 0 }.teacher.isEmpty())
        assertEquals("11:15", week.slots(mon, 0, false).single { it.number == 2 }.bell!!.start.toString())
        assertEquals("10:25", week.slots(mon.plusDays(1), 0, false).single { it.number == 2 }.bell!!.start.toString())
    }

    @Test fun reverseOrderAndConsecutiveSlots() {
        val oib = week("oib", "1003")
        assertNull(oib.slots(mon.plusDays(1), 0, false).single { it.number == 7 }.bell)
        val slots = oib.slots(mon, 0, false)
        assertEquals(listOf(4,5), slots.filter { it.courses.first().variants.size == 2 }.map { it.number })
        assertEquals(listOf("0115", "0209"), slots.single { it.number == 5 }.courses.single().variants.map { it.room })
        val subgroup = week("ksk", "1004").slots(mon.plusDays(4), 2, false).single()
        assertEquals(2, subgroup.courses.single().variants.single().subgroup)
    }

    @Test fun emptyAndBoundary() {
        assertTrue(week("rpo", "1001").slots(mon.plusDays(5), 0, false).isEmpty())
        assertEquals("2027-01-04", week("boundary", "1001", mon.plusWeeks(2)).next)
        assertTrue(week("empty", "1001", mon.plusWeeks(3)).lessons.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { ArcotelParser.week("<html/>", "1001", mon) }
        assertThrows(IllegalArgumentException::class.java) { week("rpo","1003") }
    }
}

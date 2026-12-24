package ru.aktime.feature.widgets

import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.model.Lesson
import ru.aktime.core.model.Week
import java.time.LocalDate

class WidgetDayTest {
    private val monday = LocalDate.parse("2026-12-21")
    private val now = monday.atTime(8, 30)

    private fun week(vararg lessons: Lesson) =
        Week("g", monday.toString(), 1, false, "", null, null, lessons.toList())

    private fun lesson(number: Int, title: String, room: String, subgroup: Int? = null, date: LocalDate = monday) =
        Lesson(date.toString(), number, title, title, subgroup = subgroup, room = room)

    @Test fun compactKeepsEveryCourseAndDisplaysBothSubgroupRooms() {
        val week = week(lesson(1, "Математика", "101", 1), lesson(1, "Математика", "202", 2),
            lesson(0, "Классный час", "010"), lesson(2, "Физика", "305", 1),
            lesson(2, "История", "206", 2), lesson(8, "Практикум", "408"))
        val both = widgetDay(monday, now, week, 0, false, true)
        assertEquals(listOf("Математика", "Классный час", "Физика", "История", "Практикум"),
            both.lessons.map { it.subject })
        assertEquals("101 / 202", both.lessons.first().room)
        assertEquals("08:30", both.lessons.first().start)
        assertEquals("№ 8", both.lessons.last().start)
        assertTrue(both.lessons.first().current)
        assertEquals(listOf("Математика", "Классный час", "История", "Практикум"),
            widgetDay(monday, now, week, 2, false, true).lessons.map { it.subject })
    }

    @Test fun missingDataAndConfirmedFreeDayHaveDifferentStates() {
        assertEquals(DayState.MISSING, widgetDay(monday, now, null, 0, false, true).state)
        assertEquals(DayState.FREE, widgetDay(monday, now, week(), 0, false, true).state)
        assertEquals(DayState.NO_GROUP, widgetDay(monday, now, null, 0, false, false).state)
    }

    @Test fun schedulesTheNextBellOrMoscowMidnight() {
        val content = widgetDay(monday, now, week(lesson(1, "Чертёж", "102")), 0, true, true)
        assertEquals("09:45", content.lessons.single().end)
        assertEquals(monday.atTime(9, 45), nextWidgetUpdate(now, listOf(content)))
        assertEquals(monday.plusDays(1).atStartOfDay(), nextWidgetUpdate(monday.atTime(9, 45), listOf(content)))
        assertEquals(monday.plusDays(1).atStartOfDay(), nextWidgetUpdate(now, emptyList()))
    }

    @Test fun newWidgetsUseTheirProviderDayAndDisplayBothTimes() {
        val settings = WidgetSettings.decode(null, WidgetDay.TOMORROW)
        assertEquals(WidgetDay.TOMORROW, settings.day)
        assertTrue(settings.endTime)
    }
}

package ru.aktime.core.model

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RulesTest {
    private val monday = LocalDate.of(2026,12,14)
    private val rows = listOf(
        Lesson("$monday",1,"A (1)","A",1), Lesson("$monday",1,"A (2)","A",2),
        Lesson("$monday",2,"A","A"),Lesson("$monday",2,"B","B"),
        Lesson("$monday",0,"Классный час","Классный час")
    )
    private val week = Week("1","$monday",16,true,"",null,null,rows)
    @Test fun everyBell() {
        val mon = listOf("10:15 – 10:55","08:30 – 10:05","11:15 – 12:50","13:30 – 15:05","15:15 – 16:50","17:00 – 18:35","18:45 – 20:20")
        val regular = listOf(null,"08:30 – 10:05","10:25 – 12:00","12:40 – 14:15","14:25 – 16:00","16:10 – 17:45","17:55 – 19:30")
        val short = listOf(null,"08:30 – 09:45","09:55 – 11:10","11:40 – 12:55","13:05 – 14:20","14:30 – 15:45",null)
        DayOfWeek.entries.forEach { day ->
            for (i in 0..6) {
                val standard = when(day) { DayOfWeek.MONDAY -> mon[i]; DayOfWeek.SUNDAY -> null; else -> regular[i] }
                assertEquals(standard,BellScheduleResolver.resolve(day,i)?.label)
                assertEquals(if (day == DayOfWeek.SUNDAY) null else short[i],BellScheduleResolver.resolve(day,i,true)?.label)
            }
        }
    }
    @Test fun variantNormalization() {
        listOf(" (1)"," (1 п/г)"," (1 подгруппа)"," [п/г 1]").forEach {
            assertEquals("Сети" to 1,parseSubject("Сети$it"))
        }
        assertEquals("Курс (2026)" to null,parseSubject("Курс (2026)"))
        val slots = week.slots(monday,0,false)
        assertEquals(listOf(1,0,2),slots.map { it.number })
        assertEquals(2,slots.count { it.number > 0 })
        assertEquals(2,slots.first().courses.single().variants.size)
        assertEquals(2,slots.last().courses.size)
        assertEquals(1,week.slots(monday,2,false).first().courses.single().variants.size)
    }
    @Test fun intervalsAndHiding() {
        val slots = week.slots(monday,0,false)
        assertTrue(slots.first().current(monday.atTime(8,30)))
        assertFalse(slots.first().current(monday.atTime(10,5)))
        assertEquals(2,slots.visible(monday.atTime(10,5),true).size)
        assertEquals(3,slots.visible(monday.plusDays(1).atTime(10,5),true).size)
        assertEquals(0,listOf(week).upcoming(monday.atTime(10,10),0,emptySet(),false)?.number)
        assertTrue(slots.visible(monday.atTime(12,50),true).isEmpty())
    }
    @Test fun monthCoverage() {
        assertEquals(4,YearMonth.of(2027,2).mondays().size)
        assertEquals(5,YearMonth.of(2026,12).mondays().size)
        assertEquals(6,YearMonth.of(2027,5).mondays().size)
        assertEquals(LocalDate.parse("2026-12-28"),YearMonth.of(2027,1).mondays().first())
    }
    @Test fun personalTasks() {
        val list = listOf(Assignment(1,"A","B"),Assignment(2,"B","A",due="2026-12-10",done=true))
        assertEquals(2L,list.ordered("due",false).first().id)
        assertEquals(1,list.ordered("created",true).size)
        assertEquals("A",list.ordered("subject",false).first().subject)
    }
}

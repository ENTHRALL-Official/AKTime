package ru.aktime.core.model

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class DayToolsTest {
    private val day=LocalDate.of(2026,12,18)
    @Test fun futureCashIsNotAvailableToday() {
        fun item(name:String,rub:Int,offset:Long)=Note("budget","$rub",name,mapOf("date" to day.plusDays(offset).toString(),"amount" to "$rub"))
        val wallet=listOf(item("Поступление",3000,0),item("Расход",600,0),item("Питание",300,1),
            item("Поступление",2000,1),item("Печать",1000,8)).spending(day,day.plusDays(7))
        assertEquals(2400L,wallet.now)
        assertEquals(2100L,wallet.available)
        assertEquals(4100L,wallet.forecast)
    }
    @Test fun nextExcludesLessonUnderway() {
        val rows=(1..2).map { Slot(day,it,BellScheduleResolver.resolve(day.dayOfWeek,it,false),emptyList()) }
        assertEquals(1,rows.nextDeparture(day.atTime(8,29))?.number)
        assertEquals(2,rows.nextDeparture(day.atTime(8,30))?.number)
        assertNull(rows.nextDeparture(day.atTime(12,0)))
        assertEquals("Завтра","2027-01-01".displayDate(LocalDate.of(2026,12,31)))
    }
}

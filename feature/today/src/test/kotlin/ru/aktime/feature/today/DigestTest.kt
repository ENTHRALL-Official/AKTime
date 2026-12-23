package ru.aktime.feature.today

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.model.*

class DigestTest {
    private val date = LocalDate.of(2026,12,17)
    private val week = Week("1", date.monday().toString(),16,true,"",null,null,
        listOf(1,2,2,3,4).mapIndexed { i,n ->
            Lesson(date.toString(), n, "Сети","Сети",if(n == 2) i else null)
        })
    @Test fun regularDay() {
        val day = digest(week, date.atTime(12,15),0,false)
        assertEquals(Phase.BREAK,day.phase)
        assertEquals(4,day.lessons)
        assertEquals(2,day.done)
        assertEquals(380,day.minutes)
        assertEquals("6 ч 20 мин", minutesLabel(day.minutes))
        assertEquals(40,day.longestBreak)
        assertEquals(2,day.slots[1].courses.single().variants.size)
        assertEquals(1,digest(week, date.atTime(12,15),2,false).slots[1].courses.single().variants.size)
    }

    @Test fun transitions() {
        fun phase(h:Int,m:Int,short:Boolean=false) = digest(week,date.atTime(h,m),0,short).phase
        assertEquals(Phase.BEFORE,phase(8,29))
        assertEquals(Phase.CLASS,phase(8,30))
        assertEquals(Phase.BREAK,phase(10,5))
        assertEquals(Phase.CLASS,phase(15,59))
        assertEquals(Phase.AFTER,phase(16,0))
        assertEquals(Phase.AFTER,phase(14,20,true))
    }

    @Test fun unavailableNotFree() {
        val now = date.atTime(18,0)
        assertEquals(Phase.OFFLINE,digest(null,now,1,false).phase)
        assertEquals(Phase.FREE,digest(week.copy(lessons=emptyList()),now,1,false).phase)
        val late = week.copy(lessons = listOf(week.lessons.first().copy(number=6)))
        assertEquals(Phase.UNTIMED,digest(late,now,0,true).phase)
    }

    @Test fun classHourIsNotNumbered() {
        val mon = date.monday()
        val special = week.copy(lessons=listOf(Lesson(mon.toString(),0,"Классный час","Классный час")))
        val day = digest(special,mon.atTime(10,20),0,false)
        assertEquals(Phase.CLASS,day.phase)
        assertEquals(0,day.lessons)
        assertEquals(40,day.minutes)
    }
}

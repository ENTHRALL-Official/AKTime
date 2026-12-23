package ru.aktime.feature.changes

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun changesScenario() {
        val base=Lesson("2026-12-14",1,"SQL (2)","SQL",2,"А","0209")
        val first=base.copy(subgroup=1,room="110")
        val old=Week("a",base.date,5,false,"",null,null,listOf(first,base))
        assertTrue(detectChanges(old,old.copy(lessons=listOf(base,first)),100).isEmpty())
        val changed=old.copy(lessons=listOf(base.copy(room="404а"),first))
        val event=detectChanges(old,changed,101).single()
        assertEquals("Аудитория",event["kind"])
        assertTrue(event["before"].contains("0209"))
        assertFalse(event.forStudent("a",1))
        assertTrue(event.forStudent("a",2))
        assertTrue(detectChanges(changed,changed,102).isEmpty())
        assertEquals("Перенос",detectChanges(old,old.copy(lessons=listOf(first,base.copy(number=3))),103).single()["kind"])
    }
}

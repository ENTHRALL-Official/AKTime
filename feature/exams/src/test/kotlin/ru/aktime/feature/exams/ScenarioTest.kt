package ru.aktime.feature.exams

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import ru.aktime.core.model.*
import ru.aktime.core.study.*

class ScenarioTest {
    @Test fun examsScenario() {
        val q=topics(((1..40).toList()+1).joinToString("\n"))
        assertEquals(40,q.size)
        assertEquals(5,portion(q.size,10-2))
        assertEquals(6,portion(q.size,7))
    }

    @Test fun scheduleKeepsEventKind() {
        val lesson=Lesson("2026-12-17",1,"","Базы данных",kind="зачет")
        assertEquals("Зачёт",eventKind(lesson))
        assertEquals("Консультация",eventKind(lesson.copy(subject="Экзамен по БД",kind="консультация")))
        assertNull(eventKind(lesson.copy(kind="Практика")))
    }

    @Test fun planDoesNotExceedKnownCapacity() {
        assertEquals(listOf(1,0,0,2),questionsByDay(12,listOf(19,null,9,20)))
        assertEquals(listOf(0,1),questionsByDay(1,listOf(20,30)))
    }
}

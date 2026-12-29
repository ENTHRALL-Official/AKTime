package ru.aktime.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.aktime.core.model.*
import ru.aktime.core.network.ScheduleSource
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RepositoryTest {
    @Test fun cacheAndTransactions() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),AkDatabase::class.java).build()
        try {
            val hits = AtomicInteger()
            val monday = LocalDate.of(2026,12,14)
            var broken = false
            val source = object : ScheduleSource {
                override suspend fun catalog() = emptyList<CatalogItem>()
                override suspend fun week(group: String, monday: LocalDate): Week {
                    hits.incrementAndGet()
                    delay(100)
                    if (broken) error("Network")
                    return Week(group,"$monday",16,true,"",null,null,emptyList())
                }
            }
            val repo = LocalRepository(db,source) {
                """[{"id":"1","name":"A"},{"id":"2","name":"B","program":true}]"""
            }
            repo.initialize()
            assertFalse(repo.refreshCatalog())
            assertEquals("A",repo.groups.first().single().name)
            assertTrue(List(3) { async { repo.refresh("1",listOf(monday)) } }.awaitAll().all { it })
            assertEquals(1,hits.get())
            assertEquals(1,repo.weeks("1",monday,monday).first().size)
            val notesBeforeTeacherLookup = repo.notes.first()
            assertNull(repo.teacherWeek("other", monday, download = false))
            assertNotNull(repo.teacherWeek("other", monday, download = true))
            assertNotNull(repo.teacherWeek("other", monday, download = true))
            assertEquals(2, hits.get())
            assertEquals(notesBeforeTeacherLookup, repo.notes.first())
            assertTrue(repo.weeks("other", monday, monday).first().isEmpty())
            broken = true
            assertFalse(repo.refresh("1",listOf(monday),true))
            assertEquals(16,repo.weeks("1",monday,monday).first().single().number)
            assertTrue(repo.weeks("2",monday,monday).first().isEmpty())
            repo.save(Assignment(title="ДЗ",subject="Алгебра"))
            val task = repo.tasks.first().single()
            repo.save(task.copy(done=true))
            assertTrue(repo.tasks.first().single().done)
            assertTrue(runCatching { repo.saveAll(listOf(Assignment(title="Первая"),Assignment(title=" "))) }.isFailure)
            assertEquals(1,repo.tasks.first().size)
            val full=task.copy(priority=true,steps=listOf("Разобрать","Сдать"),checked=setOf(0),repeatWeeks=2)
            repo.save(full)
            assertEquals(full,repo.tasks.first().single())
            val backup=repo.snapshot(mapOf("group" to listOf("a")))
            repo.save(task.copy(title="Обновлено"))
            assertTrue(runCatching { repo.restoreMissing(backup) }.isFailure)
            assertEquals("Обновлено",repo.tasks.first().single().title)
            repo.remove(task)
            repo.restoreMissing(backup)
            assertEquals(full,repo.tasks.first().single())
            repo.remove(task)
            assertTrue(repo.tasks.first().isEmpty())
            repo.put(Note("aiChats", "chat-1", "Секретный чат", mapOf("json" to """{"id":"chat-1","title":"Секрет","messages":[]}""")))
            repo.put(Note("materials", "mat-1", "Конспект", mapOf("text" to "Обычный материал")))
            val absence = AttendancePair("1", monday, 1, "Алгебра", null).note("absence", "10:05")
            val grade = Note("grades", "grade", "Алгебра", mapOf("grade" to "5", "received" to monday.toString()))
            repo.putAll(listOf(absence, grade))
            val copy = repo.snapshot(emptyMap())
            assertTrue(copy.records.containsAll(listOf(absence, grade)))
            repo.remove(absence.module, absence.id)
            repo.remove(grade.module, grade.id)
            repo.restoreMissing(copy)
            repo.restoreMissing(copy)
            assertEquals(setOf(absence, grade), repo.notes.first().filter { it.module in setOf(absence.module, grade.module) }.toSet())
            assertTrue(copy.records.none { it.module == "aiChats" })
            assertTrue(copy.records.any { it.module == "materials" && it.id == "mat-1" })
        } finally { db.close() }
    }
}

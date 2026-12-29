package ru.aktime.core.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.aktime.core.ai.tools.parseKopecks
import ru.aktime.core.ai.tools.shiftRepeatDays
import ru.aktime.core.model.Assignment
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Personalization
import ru.aktime.core.navigation.Registry

class AllDomainsToolsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun registryHasAllDomainsAndZeroDuplicates() {
        val reg = AiToolRegistry.default()
        assertTrue(reg.all.size >= 45)
        val domains = reg.domainSummary().map { it.first }.toSet()
        assertEquals(
            setOf(
                ToolDomain.SETTINGS_NAV, ToolDomain.SCHEDULE_WEEK, ToolDomain.STUDY,
                ToolDomain.PROJECTS_CAREER, ToolDomain.STUDENT_LIFE, ToolDomain.SYSTEM
            ),
            domains
        )
    }

    @Test fun applyAndUndoAcrossRoomDataStoreAndWidgets() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val prefs = Personalization(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("all.preferences_pb") })
            prefs.choose("55716", "РПО-62", 0)
            val book = FakeWorkbook()
            val repo = FakeScheduleRepo()
            val widgets = FakeWidgets()
            val updates = FakeUpdates()
            val packs = FakePacks()
            val mods = listOf("schedule", "settings", "today", "tasks", "catalog").map { FakeModule(it, it in setOf("schedule", "settings", "catalog")) } +
                listOf("changes", "planner", "widgets", "catchup", "debts", "exams", "review", "practice", "materials", "reader", "thesis", "career", "commute", "shifts", "support", "contacts", "budget", "ai").map { FakeModule(it) }
            val registry = Registry(mods)
            val ctx = ToolContext(
                prefs.flow.first(), LocalDateTime.parse("2026-12-25T10:00"),
                registry, repo, book, prefs, FakeGuideRepo(), widgets, updates, packs
            )
            val tools = AiToolRegistry.default()
            suspend fun plan(name: String, json: String): PlannedAction {
                val args = Json.parseToJsonElement(json).jsonObject
                val res = tools.find(name)!!.plan("c-$name", args, ctx)
                assertTrue("Expected Ready for $name but got $res", res is PlanResult.Ready)
                return (res as PlanResult.Ready).actions.single()
            }

            // Budget validation
            assertEquals(25050L, parseKopecks("250,50"))
            assertNull(parseKopecks("-10"))
            assertEquals(14, shiftRepeatDays(LocalDate.parse("2026-12-01"), 28, 2, 2).size)

            val actions = listOf(
                plan("task_upsert", """{"title":"Лаба 1","subject":"Сети","due":"2026-12-30"}"""),
                plan("budget_add_operation", """{"kind":"Расход","amountRubles":"350.25","date":"2026-12-25"}"""),
                plan("shift_create", """{"date":"2026-12-26","start":"16:00","end":"21:00","days":4,"on":2,"off":2}"""),
                plan("set_weekday_label", """{"dayOfWeek":1,"label":"Тяжёлый понедельник"}"""),
                plan("update_home_widget", """{"widgetId":10,"patch":{"theme":"LIGHT","opacity":80}}"""),
                plan("route_upsert", """{"title":"Дом","minutes":25,"buffer":10}"""),
                plan("exam_upsert", """{"title":"Базы данных","kind":"Экзамен","date":"2027-01-15","questions":["SQL","ACID"]}"""),
                plan("review_upsert_card", """{"topic":"Сети","question":"TCP vs UDP","answer":"Надёжность vs скорость"}"""),
                plan("thesis_upsert", """{"title":"Агентный модуль","kind":"Дипломный проект","goal":"Сделать ИИ"}"""),
                plan("portfolio_upsert", """{"title":"AKTime","skills":"Kotlin, Compose","publicInResume":true}"""),
                plan("debt_upsert", """{"title":"Практическая 4","subject":"Сети","state":"Выполнить"}"""),
                plan("material_upsert", """{"title":"Конспект лекция 1","subject":"Сети","text":"OSI 7 уровней"}""")
            )
            val batch = PendingPlan("batch-1", actions)
            val applied = ActionExecutor.applyBatch(batch, actions.map { it.id }.toSet(), ctx)
            assertTrue(applied.updatedPlan.items.all { it.status == ActionStatus.APPLIED })
            assertEquals(1, repo.tasks.first().size)
            assertEquals("LIGHT", widgets.map[10]!!.theme)
            assertEquals("Тяжёлый понедельник", prefs.flow.first().weekdayLabel(java.time.DayOfWeek.MONDAY))
            assertTrue(book.state.value.any { it.module == "budget" })
            assertTrue(book.state.value.any { it.module == "shifts" })
            assertTrue(book.state.value.any { it.module == "thesis" })
            assertTrue(book.state.value.any { it.module == "career" })
            assertTrue(book.state.value.any { it.module == "materials" })

            // Verify Undo restores EVERYTHING cleanly
            val undo = ActionExecutor.undoBatch(applied.undoSnapshot!!, ctx)
            assertTrue(undo.ok)
            assertTrue(repo.tasks.first().isEmpty())
            assertEquals("DARK", widgets.map[10]!!.theme)
            assertNull(prefs.flow.first().weekdayLabel(java.time.DayOfWeek.MONDAY))
            assertTrue(book.state.value.isEmpty())

            // Verify destructive pack delete is HIGH_RISK & irreversible
            val delPack = plan("delete_offline_pack", """{"packId":"TEXT"}""")
            assertEquals(ActionRisk.HIGH_RISK, delPack.risk)
            assertFalse(delPack.reversible)
            val packApplied = ActionExecutor.applyBatch(PendingPlan("b2", listOf(delPack)), setOf(delPack.id), ctx)
            assertTrue(packs.list.isEmpty())
            assertNull(packApplied.undoSnapshot)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test fun readBudgetRedactedByDefault() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val prefs = Personalization(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("r.preferences_pb") })
            val book = FakeWorkbook()
            book.put(ru.aktime.core.model.Note("budget", "b1", "Поступление", mapOf("amount" to "500000", "date" to "2026-12-25")))
            val ctx = ToolContext(
                prefs.flow.first(), LocalDateTime.parse("2026-12-25T10:00"),
                Registry(listOf(FakeModule("budget"))), FakeScheduleRepo(), book, prefs,
                FakeGuideRepo(), FakeWidgets(), FakeUpdates(), FakePacks()
            )
            val result = AiToolRegistry.default().find("get_budget_summary")!!.read(
                kotlinx.serialization.json.JsonObject(emptyMap()), ctx
            )
            assertEquals("redacted", result.status)
            assertFalse(result.json.contains("5000"))
            assertTrue(result.json.contains(AiOptions.allowBudget.id))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test fun suggestNavigationNormalizesDueAndBackCompat() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val prefs = Personalization(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("n.preferences_pb") })
            val ctx = ToolContext(
                prefs.flow.first(), LocalDateTime.parse("2026-12-26T13:50"),
                Registry(listOf(FakeModule("tasks"))), FakeScheduleRepo(), FakeWorkbook(), prefs,
                FakeGuideRepo(), FakeWidgets(), FakeUpdates(), FakePacks()
            )
            val tool = AiToolRegistry.default().find("suggest_navigation")!!
            val todayRes = tool.read(
                Json.parseToJsonElement("""{"label":"Новая задача","targetType":"new_task","text":"Прибраться","due":"сегодня"}""").jsonObject,
                ctx
            )
            assertEquals("2026-12-26", todayRes.navSuggestion?.due)
            assertEquals("Прибраться", todayRes.navSuggestion?.text)

            val isoRes = tool.read(
                Json.parseToJsonElement("""{"label":"Новая задача","targetType":"new_task","text":"Лаба","due":"2026-12-30"}""").jsonObject,
                ctx
            )
            assertEquals("2026-12-30", isoRes.navSuggestion?.due)

            val badRes = tool.read(
                Json.parseToJsonElement("""{"label":"Новая задача","targetType":"new_task","text":"Лаба","due":"bad-date"}""").jsonObject,
                ctx
            )
            assertEquals("", badRes.navSuggestion?.due)

            val legacy = Json { ignoreUnknownKeys = true }.decodeFromString<NavSuggestion>(
                """{"id":"1","label":"Задачи","targetType":"tasks"}"""
            )
            assertEquals("", legacy.due)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
}

package ru.aktime.app

import android.graphics.Bitmap
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.AkTheme
import ru.aktime.core.designsystem.LiquidGlassHost
import ru.aktime.core.guide.GuideRepository
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.Profile
import ru.aktime.feature.guide.GuideContent
import ru.aktime.feature.schedule.Load
import ru.aktime.feature.schedule.ScheduleScreen
import ru.aktime.feature.schedule.ScreenDate
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h800dp-night-mdpi", application = AkApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class DocumentationScreenshotsTest {
    @get:Rule val ui = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<AkApplication>()
    private val day = LocalDate.of(2026, 12, 17)
    private val now = day.atTime(8, 15)
    private val group = "demo"
    private val lessons = listOf(
        lesson(day.minusDays(1), 2, "Компьютерные сети", "207"),
        lesson(day, 1, "Компьютерные сети", "207", 1, "А. В."),
        lesson(day, 1, "Компьютерные сети", "305", 2, "М. К."),
        lesson(day, 2, "Базы данных", "214"),
        lesson(day, 3, "Английский язык", "208"),
        lesson(day.plusDays(1), 1, "Программирование", "302"),
        lesson(day.plusDays(4), 2, "Экзамен · Компьютерные сети", "207"),
    )
    private val weeks = (-2L..4L).map { offset ->
        val monday = day.monday().plusWeeks(offset)
        val weekLessons = lessons.filter { it.date.isoDate().monday() == monday }
        Week(group, monday.toString(), offset.toInt() + 16, true, "", null, null, weekLessons)
    }
    private val profile = Profile(preferencesOf(
        stringPreferencesKey("look.theme") to "dark",
        stringPreferencesKey("look.preset") to "glass",
        stringPreferencesKey("schedule.weekdayLabel.4") to "День практики",
        stringPreferencesKey("student.group") to group,
        stringPreferencesKey("student.name") to "Демонстрационная группа",
        stringPreferencesKey("budget.basis") to "all",
    ))

    @After fun finish() { stopKoin() }

    @Test fun day() = schedule("day", ScreenDate(day))
    @Test fun month() = schedule("month", ScreenDate(day, month = YearMonth.from(day)), refreshing = true)
    @Test fun guide() {
        setup()
        val key = GuideKey()
        val repo = GlobalContext.get().get<GuideRepository>()
        val book = app.repository
        render(key) {
            val answers by repo.answers.collectAsState(null)
            GuideContent(key, repo, book, answers) {}
        }
        ui.waitUntil(12_000) {
            ui.onAllNodesWithText("Избранное").fetchSemanticsNodes().isNotEmpty()
        }
        capture("guide")
    }
    @Test fun planner() = module("planner", "Распределить дело")
    @Test fun exams() = module("exams", "Изучено 1 из 3")
    @Test fun review() = module("review", "Повторение на сегодня")
    @Test fun changes() = module("changes", "№ 2 · 405")
    @Test fun commute() = module("commute", "Кабинеты")
    @Test fun shifts() = module("shifts", "Добавить смену")
    @Test fun catchup() = module("catchup", "Компьютерные сети")
    @Test fun debts() = module("debts", "Схема локальной сети")
    @Test fun materials() = module("materials", "Конспект по сетям")
    @Test fun reader() = module("reader", "Подготовка лабораторной работы", action = "Открыть текст",
        text = "Подготовка лабораторной работы\n\nСоберите схему локальной сети.\nПроверьте связь между узлами и запишите результат.")
    @Test fun practice() = module("practice", "Учебная мастерская")
    @Test fun thesis() = module("thesis", "Мониторинг учебной сети")
    @Test fun career() = module("career", "Макет панели мониторинга")
    @Test fun support() = module("support", "Социальная стипендия", ref = "support-social")
    @Test fun contacts() = module("contacts", "Секретарь учебной части", ref = "forms-study")
    @Test fun budget() = module("budget", "350,00 ₽ в день")
    @Test fun aiChat() {
        val thread = ChatThread(
            id = "demo-chat",
            title = "Ближайшая пара",
            updated = 1797494400000,
            messages = listOf(
                ChatMessage(id = "u1", role = "user", content = "Какая у меня ближайшая пара и где?"),
                ChatMessage(
                    id = "a1",
                    role = "assistant",
                    reasoning = "Нужно проверить расписание на сегодня и найти ближайшее занятие.",
                    toolSteps = listOf(
                        ToolStepSummary(
                            callId = "c1",
                            toolName = "get_next_lesson",
                            domain = "schedule_week",
                            status = "ok",
                            summary = "Найдена пара 1 · Компьютерные сети"
                        )
                    )
                ),
                ChatMessage(
                    id = "a2",
                    role = "assistant",
                    reasoning = "Пара начинается в 08:30, аудитория зависит от подгруппы.",
                    content = "Ближайшая пара: **Компьютерные сети** (пара 1).\nПодгруппа 1 — каб. `207`, подгруппа 2 — каб. `305`.\nМожно сразу создать задачу для подготовки к занятию.",
                    navSuggestions = listOf(
                        NavSuggestion(
                            id = "n1",
                            label = "Новая задача",
                            targetType = "new_task",
                            ref = "Компьютерные сети",
                            text = "Повторить модель OSI",
                            due = "$day"
                        )
                    )
                )
            )
        )
        setupAiDemo(listOf(thread))
        val key = ModuleKey("ai")
        val feature = app.registry.modules.single { it.id == "ai" }
        render(key) { feature.Screen(key) }
        waitText("Чаты (1)")
        ui.onNodeWithText("Чаты (1)").performClick()
        waitText("Ближайшая пара")
        ui.onNodeWithText("Ближайшая пара").performClick()
        waitText("Рассуждение модели (2)")
        ui.onNodeWithText("Новая задача").assertIsDisplayed()
        capture("ai-chat")
    }
    @Test fun aiPlan() {
        val plan = PendingPlan(
            id = "demo-plan",
            resolved = false,
            items = listOf(
                PlannedAction(
                    id = "act-1",
                    callId = "c1",
                    toolName = "set_module_enabled",
                    title = "Отключить «Работа по сменам»",
                    summary = "Модуль скроется из каталога и с нижней панели.",
                    before = "Включён",
                    after = "Отключён (скрыт)",
                    risk = ActionRisk.HIGH_RISK,
                    reversible = true,
                    riskNote = "Смены могут перестать учитываться в плане недели (можно изменить в «Вкладки и модули»).",
                    payloadJson = "{}"
                )
            )
        )
        val thread = ChatThread(
            id = "demo-plan-chat",
            title = "Отключение модуля",
            updated = 1797494400000,
            messages = listOf(
                ChatMessage(id = "u1", role = "user", content = "Отключи модуль «Работа по сменам»"),
                ChatMessage(
                    id = "a1",
                    role = "assistant",
                    content = "Подготовил план. Проверьте изменения и подтвердите:",
                    pendingPlan = plan
                )
            )
        )
        setupAiDemo(listOf(thread))
        val key = ModuleKey("ai")
        val feature = app.registry.modules.single { it.id == "ai" }
        render(key) { feature.Screen(key) }
        waitText("Чаты (1)")
        ui.onNodeWithText("Чаты (1)").performClick()
        waitText("Отключение модуля")
        ui.onNodeWithText("Отключение модуля").performClick()
        waitText("Высокий риск")
        ui.onNodeWithText("Применить выбранное (1)").assertIsDisplayed()
        capture("ai-plan")
    }
    @Test fun aiProviders() {
        setupAiDemo(emptyList())
        val key = ModuleKey("ai", ref = "providers")
        val feature = app.registry.modules.single { it.id == "ai" }
        render(key) { feature.Screen(key) }
        waitText("Добавить провайдер")
        ui.onNodeWithText("Добавить провайдер").performClick()
        waitText("Новый провайдер")
        capture("ai-providers")
    }

    private fun setupAiDemo(threads: List<ChatThread>) {
        setup()
        val demoProvider = ProviderProfile(
            id = "demo-provider",
            name = "Демо ИИ",
            preset = ProviderPreset.AITUNNEL.id,
            baseUrl = "https://api.aitunnel.ru/v1/",
            model = "demo-model",
            apiKey = "demo-placeholder-0000"
        )
        GlobalContext.get().declare<ProviderStore>(FakeDemoProviderStore(demoProvider), allowOverride = true)
        val chatJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        runBlocking {
            app.repository.putAll(threads.map { t ->
                Note(AI_CHAT_MODULE, t.id, t.title, mapOf("json" to chatJson.encodeToString(t)), updated = t.updated)
            })
        }
    }

    private fun waitText(text: String) {
        ui.waitUntil(12_000) {
            ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class FakeDemoProviderStore(initial: ProviderProfile) : ProviderStore {
        private val items = MutableStateFlow(listOf(initial))
        private val active = MutableStateFlow<String?>(initial.id)
        override val profiles: Flow<List<MaskedProviderProfile>> = items.asStateFlow().map { list -> list.map { it.masked() } }
        override val activeProfileId: Flow<String?> = active.asStateFlow()
        override suspend fun upsert(profile: ProviderProfile) {
            items.value = items.value.filterNot { it.id == profile.id } + profile
            if (active.value == null) active.value = profile.id
        }
        override suspend fun delete(id: String) {
            items.value = items.value.filterNot { it.id == id }
            if (active.value == id) active.value = items.value.firstOrNull()?.id
        }
        override suspend fun setActive(id: String) { active.value = id }
        override suspend fun getActive(): ProviderProfile? = items.value.firstOrNull { it.id == active.value }
        override suspend fun getById(id: String): ProviderProfile? = items.value.firstOrNull { it.id == id }
        override suspend fun clearAll() { items.value = emptyList(); active.value = null }
    }

    private fun schedule(name: String, focus: ScreenDate, refreshing: Boolean = false) {
        setup()
        render(ScheduleDayKey(day.toString())) {
            ScheduleScreen(focus, weeks, now, Load(loading = refreshing), { _, _, _ -> }, {}, {}, {})
        }
        if (refreshing) {
            ui.mainClock.autoAdvance = false
            ui.mainClock.advanceTimeBy(750)
        }
        capture(name)
    }

    private fun module(id: String, marker: String, ref: String = "", text: String = "", action: String = "") {
        setup()
        val key = ModuleKey(id, ref, text)
        val feature = app.registry.modules.single { it.id == id }
        render(key) { feature.Screen(key) }
        ui.waitUntil(12_000) {
            ui.onAllNodesWithText(marker, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        if (action.isNotBlank()) ui.onNodeWithText(action).performClick()
        capture(id)
    }

    private fun render(key: androidx.navigation3.runtime.NavKey, screen: @Composable () -> Unit) {
        val registry = app.registry
        ui.setContent {
            val nav = Navigator(rememberNavBackStack(key))
            CompositionLocalProvider(LocalNavigator provides nav, LocalRegistry provides registry) {
                AkTheme(profile) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        LiquidGlassHost(content = screen)
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        ui.waitForIdle()
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/documentation-screenshots/$name.png")
        check(file.parentFile.isDirectory || file.parentFile.mkdirs())
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private fun setup() {
        val repo = app.repository
        GlobalContext.get().declare<CollegeClock>(object : CollegeClock {
            override fun now() = now
            override val minutes = flowOf(now)
        }, allowOverride = true)
        GlobalContext.get().declare<ScheduleRepository>(object : ScheduleRepository by repo {
            override fun weeks(group: String, start: LocalDate, end: LocalDate) = flowOf(weeks)
        }, allowOverride = true)
        fun note(module: String, id: String, title: String, vararg fields: Pair<String, String>) =
            Note(module, id, title, mapOf(*fields), updated = 1797494400000)
        runBlocking {
            repo.putAll(listOf(
                note("planner", "study", "Подготовить отчёт", "date" to "$day", "start" to "16:00", "end" to "17:00", "fixed" to "true"),
                note("exams", "net", "Компьютерные сети", "date" to "${day.plusDays(4)}", "kind" to "Экзамен",
                    "source" to "Личная запись", "questions" to "Модель OSI\nМаршрутизация\nПодсети", "level/Модель OSI" to "Знаю"),
                note("review", "osi", "Какие уровни есть у модели OSI?", "date" to "$day", "topic" to "Сети", "answer" to "Семь уровней"),
                note("changes", "room", "Аудитория · Базы данных", "kind" to "Аудитория", "subject" to "Базы данных",
                    "before" to "№ 2 · 214", "after" to "№ 2 · 405", "date" to "$day", "newDate" to "$day"),
                note("commute", "home", "Маршрут до колледжа", "minutes" to "35", "buffer" to "10", "active" to "true"),
                note("shifts", "friday", "Вечерняя смена", "date" to "${day.plusDays(1)}", "start" to "16:30", "end" to "21:00", "travel" to "25"),
                note("debts", "network", "Схема локальной сети", "date" to "${day.plusDays(3)}", "state" to "Выполнить", "subject" to "Компьютерные сети"),
                note("materials", "notes", "Конспект по сетям", "subject" to "Компьютерные сети",
                    "text" to "Маршрутизация, подсети и проверка связности.", "date" to "$day", "number" to "1"),
                note("practice", "shop", "Учебная мастерская", "start" to "${day.minusDays(3)}", "end" to "${day.plusDays(4)}", "type" to "Учебная"),
                note("diary", "work", "Собрал стенд для проверки сети", "practice" to "shop", "date" to "$day", "minutes" to "180"),
                note("thesis", "panel", "Мониторинг учебной сети", "kind" to "Курсовой проект",
                    "goal" to "Собрать панель доступности устройств.", "Тема утверждена" to "1"),
                note("career", "portfolio", "Макет панели мониторинга", "role" to "Настроил сбор показателей",
                    "result" to "На панели видна доступность пяти узлов", "skills" to "Linux, Docker", "public" to "1"),
                note("budgetPeriod", "period", "Срок", "date" to "${day.plusDays(6)}"),
                note("budget", "income", "Поступление", "date" to "$day", "amount" to "300000"),
                note("budget", "reserve", "Резерв", "date" to "$day", "amount" to "30000"),
                note("budget", "transport", "Транспорт", "date" to "${day.plusDays(1)}", "amount" to "25000"),
                note("budget", "expected", "Поступление", "date" to "${day.plusDays(5)}", "amount" to "140000"),
            ))
        }
    }

    private fun lesson(date: LocalDate, number: Int, subject: String, room: String, subgroup: Int? = null, teacher: String = "Т. С.") =
        Lesson(date.toString(), number, subject, subject, subgroup, teacher, room)

    private fun String.isoDate() = LocalDate.parse(this)
}

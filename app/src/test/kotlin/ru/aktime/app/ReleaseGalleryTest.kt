package ru.aktime.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.CollegeClock
import ru.aktime.core.model.Lesson
import ru.aktime.core.model.ScheduleRepository
import ru.aktime.core.model.Week
import ru.aktime.core.model.monday
import ru.aktime.core.preferences.Opt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h800dp-night-mdpi", application = AkApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReleaseGalleryTest {
    @get:Rule val ui = createEmptyComposeRule()

    @After fun finish() = stopKoin()

    @Test fun captureReleaseScreens() {
        assumeTrue(System.getenv("AKTIME_CAPTURE_RELEASE_GALLERY") == "1")
        setupDemo()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Гайд по AKTime")
            val chooser = ui.onNode(isDialog()).captureToImage().asAndroidBitmap()
            ui.onNodeWithText("Пропустить").performClick()
            waitFor("Базы данных")
            ui.onNodeWithText("Моделирование сетей").assertIsDisplayed()
            ui.onNodeWithText("Обновить · сохранённые данные").assertDoesNotExist()
            val day = screen()
            save("day", day)
            val choice = day.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(choice).apply {
                drawColor(Color.argb(82, 0, 0, 0))
                drawBitmap(chooser, (choice.width - chooser.width) / 2f, (choice.height - chooser.height) / 2f, null)
            }
            save("tour-choice", choice)

            ui.onNodeWithText("Завтра").performClick()
            waitFor("Программирование")
            ui.onNodeWithText("Проектирование интерфейсов").assertIsDisplayed()
            ui.onNodeWithText("Обновить · сохранённые данные").assertDoesNotExist()
            save("tomorrow", screen())

            ui.onNodeWithText("Настройки").performClick()
            waitFor("Гайд")
            save("tour-settings", screen())
            ui.onNodeWithText("Гайд").performClick()
            ui.onNodeWithText("Подробный").performClick()
            waitFor("Шаг 1 из 28")
            repeat(4) { ui.onNodeWithText("Далее").performClick() }
            waitFor("Шаг 5 из 28")
            save("tour-step", screen())

            ui.onNodeWithText("Пропустить").performClick()
            waitFor("Управление модулями")
            ui.onNodeWithText("Управление модулями").performClick()
            waitFor("Открыть каталог")
            ui.onNodeWithText("Открыть каталог").performClick()
            waitFor("Наборы")
            ui.onNode(hasSetTextAction()).performTextInput("ИИ")
            ui.waitUntil(12_000) { ui.onAllNodesWithContentDescription("Настроить · ИИ").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription("Настроить · ИИ").performClick()
            ui.waitUntil(12_000) { ui.onAllNodesWithText("Лимит шагов агента", substring = true).fetchSemanticsNodes().isNotEmpty() }
            save("ai-options", screen())
        }
    }

    private fun setupDemo() {
        val app = ApplicationProvider.getApplicationContext<AkApplication>()
        val today = LocalDate.of(2026, 12, 17)
        val now = today.atTime(7, 30)
        val group = "demo"
        val subjects = listOf("Компьютерные сети", "Базы данных", "Русский язык",
            "Математика", "Информационная безопасность", "Моделирование сетей")
        val tomorrow = listOf("Программирование", "Английский язык", "Физика",
            "Операционные системы", "Техническая графика", "Проектирование интерфейсов")
        fun schedule(date: LocalDate, names: List<String>) = names.mapIndexed { index, name ->
            Lesson(date.toString(), index + 1, name, name, teacher = "А. В.", room = (207 + index).toString())
        }
        val unchanged = schedule(today, subjects)
        val first = unchanged.first()
        val lessons = listOf(first.copy(subgroup = 1), first.copy(subgroup = 2, room = "305", teacher = "М. К.")) +
            unchanged.drop(1) + schedule(today.plusDays(1), tomorrow)
        val weeks = (-1L..2L).map { offset ->
            val monday = today.monday().plusWeeks(offset)
            Week(group, monday.toString(), offset.toInt() + 16, true, "", null, null,
                lessons.filter { LocalDate.parse(it.date).monday() == monday })
        }
        GlobalContext.get().declare<CollegeClock>(object : CollegeClock {
            override fun now() = now
            override val minutes = flowOf(now)
        }, allowOverride = true)
        GlobalContext.get().declare<ScheduleRepository>(object : ScheduleRepository by app.repository {
            override val tasks = flowOf(listOf(Assignment(1L, "Подготовить отчёт", "Компьютерные сети", due = today.plusDays(1).toString())))
            override fun weeks(group: String, start: LocalDate, end: LocalDate) = flowOf(weeks)
            override suspend fun refresh(group: String, mondays: List<LocalDate>, force: Boolean) = true
            override suspend fun refreshCatalog() = true
        }, allowOverride = true)
        runBlocking {
            app.preferences.set(Opt.theme, "dark")
            app.preferences.choose(group, "Демонстрационная группа", 0)
        }
    }

    private fun waitFor(text: String) {
        ui.waitUntil(12_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun screen(): Bitmap {
        ui.waitForIdle()
        return ui.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun save(name: String, bitmap: Bitmap) {
        val output = File("build/documentation-screenshots/$name.png")
        check(output.parentFile.isDirectory || output.parentFile.mkdirs())
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}

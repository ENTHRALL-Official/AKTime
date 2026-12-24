package ru.aktime.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.koin.core.context.stopKoin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w411dp-h915dp", application = AkApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class JourneyTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @After fun clean() = stopKoin()
    private fun waitFor(label: String) {
        rule.waitUntil(12000) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun firstRunAndTabs() {
        waitFor("Моя группа")
        rule.onNode(hasSetTextAction()).performTextInput("рпо 62")
        waitFor("РПО-62")
        rule.onNodeWithText("РПО-62").performClick()
        rule.onNodeWithText("Готово · РПО-62").performClick()
        waitFor("Гайд по AKTime")
        rule.onNodeWithText("Простой").performClick()
        waitFor("Шаг 1 из 4")
        repeat(3) { rule.onNodeWithText("Далее").performClick() }
        rule.onNodeWithText("Готово").performClick()
        waitFor("Месяц")
        checkDetailedTour()
        rule.activityRule.scenario.recreate()
        waitFor("Настройки")
        rule.onNodeWithText("Гайд по AKTime").assertDoesNotExist()
        rule.onNodeWithText("Месяц").performClick()
        rule.onNodeWithText("Задания").assertDoesNotExist()
        rule.onNodeWithText("Модули").assertDoesNotExist()
        rule.onNodeWithText("Настройки").performClick()
        rule.onNodeWithText("Гайд").performClick()
        waitFor("Гайд по AKTime")
        rule.onNodeWithText("Пропустить").performClick()
        rule.onNodeWithText("Управление модулями").performClick()
        rule.onNodeWithText("Открыть каталог").performClick()
        waitFor("Наборы")
        rule.onNodeWithText("Задания").performClick()
        rule.onNodeWithContentDescription("Добавить задание").performClick()
        rule.onNodeWithText("Что сделать").performTextInput("Отчёт")
        rule.onNodeWithText("Сохранить").performClick()
        waitFor("Отчёт")
        rule.onNodeWithText("Настройки").performClick()
        rule.onNodeWithText("Управление модулями").performClick()
        rule.onAllNodesWithText("Задания").onFirst().assertExists()
        val catalog = "Вкладка «Модули»"
        rule.onNodeWithText(catalog).performClick()
        waitFor("Модули")
        rule.onNodeWithText(catalog).performClick()
        rule.waitUntil(8000) { rule.onAllNodesWithText("Модули").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("Задания").performClick()
        rule.waitUntil(8000) { rule.onAllNodesWithContentDescription("Задания").fetchSemanticsNodes().single().config[androidx.compose.ui.semantics.SemanticsProperties.ToggleableState] == androidx.compose.ui.state.ToggleableState.Off }
        rule.onNodeWithText("Открыть каталог").performClick()
        waitFor("Наборы")
        rule.onAllNodesWithText("Задания").assertCountEquals(0)
        rule.onNodeWithContentDescription("Назад").performClick()
        waitFor(catalog)
        rule.onNodeWithContentDescription("Задания").performClick()
        rule.onNodeWithText(catalog).performClick()
        waitFor("Модули")
        rule.onAllNodesWithText("Задания").onLast().performClick()
        waitFor("Отчёт")
    }

    private fun checkDetailedTour() {
        val prefs = (rule.activity.application as AkApplication).preferences
        runBlocking { prefs.moduleEnabled("exams", false) }
        rule.onNodeWithText("Настройки").performClick()
        rule.onNodeWithText("Гайд").performClick()
        waitFor("Гайд по AKTime")
        rule.onNodeWithText("Подробный").performClick()
        waitFor("Шаг 1 из 27")
        var sawDisabledModule = false
        for (step in 1..27) {
            waitFor("Шаг $step из 27")
            if (rule.onAllNodesWithText("Сессия").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithText("Модуль отключён.", substring = true).assertExists()
                sawDisabledModule = true
            }
            rule.onNodeWithText(if (step == 27) "Готово" else "Далее").performClick()
        }
        Assert.assertTrue(sawDisabledModule)
        waitFor("Настройки")
        rule.onAllNodesWithText("Пары").onLast().performClick()
        rule.onNodeWithText("Модули").assertDoesNotExist()
        rule.onNodeWithText("Задания").assertDoesNotExist()
    }
}

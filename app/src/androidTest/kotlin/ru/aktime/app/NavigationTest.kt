package ru.aktime.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    @Test fun onboardingAndCalendar() {
        rule.waitUntil(15000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextInput("испп 31")
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.onNodeWithText("ИСПП-31").performClick()
        rule.onNodeWithText("Готово · ИСПП-31").performClick()
        rule.waitUntil(15000) { rule.onAllNodesWithText("Месяц").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Месяц").performClick()
        rule.onAllNodes(hasContentDescription("пар:", substring = true) or
            hasContentDescription("нет данных", substring = true)).onFirst().performClick()
        rule.onNodeWithContentDescription("К месяцу").performClick()
        rule.onNodeWithContentDescription("Следующий месяц").assertExists()

        rule.onNode(hasText("Настройки") or hasContentDescription("Настройки")).performClick()
        rule.onNodeWithContentDescription("Поиск").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("память")
        rule.onNodeWithText("Хранилище").performScrollTo().performClick()
        rule.waitUntil(15000) { rule.onAllNodesWithText("Установить из ZIP").fetchSemanticsNodes().size == 2 }
        rule.onNodeWithText("Приложение (APK)").assertExists()
        rule.onNodeWithText("Мои файлы").assertExists()
        rule.onNodeWithText("Фото и PDF").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Русская речь").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Не установлен").assertCountEquals(2)
        rule.onAllNodesWithText("Удалить", substring = true).assertCountEquals(0)
    }
}

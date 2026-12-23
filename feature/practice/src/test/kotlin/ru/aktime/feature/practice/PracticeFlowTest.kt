package ru.aktime.feature.practice

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import ru.aktime.core.files.testing.FlowFixture
import ru.aktime.core.navigation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-w411dp-h915dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class PracticeFlowTest : FlowFixture() {
    @Test fun invalidPeriodKeepsDiaryAndOffersRepair() {
        val profile=ru.aktime.core.model.Note("practice","test","Мастерская",mapOf("start" to "16:30","end" to "17:20"))
        val diary=ru.aktime.core.model.Note("diary","entry","Моя работа",mapOf("practice" to profile.id))
        notes.value=listOf(profile,diary)
        launchScreen(Feature)
        await("Проверьте даты практики. Дневник сохранён.")
        press("Изменить практику")
        ui.onNodeWithText("Начало · Выбрать").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Сохранить практику").assertIsNotEnabled()
        assertEquals(listOf(profile,diary), notes.value)
    }

    @Test fun completePath() {
        launchScreen(Feature)
        press("Добавить практику")
        input("Организация","Тестовая мастерская")
        press("Сохранить практику")
        press("Записать сегодня")
        input("Выполненная работа","Сборка кабеля")
        input("Минуты работы","65")
        press("Сохранить запись")
        await("Проверить подпись")
        assertEquals("65",notes.value.single { it.module=="diary" }["minutes"])
        val row=notes.value.single { it.module=="diary" }
        press("Работу в портфолио")
        assertEquals(PortfolioSource("diary",row.id).key,navigator.stack.last())
        capture("diary")
        press("Практику в портфолио")
        assertEquals(PortfolioSource("practice",row["practice"]).key,navigator.stack.last())
        press("Отчёт");press("Проверить перед экспортом")
        await("Сохранить DOCX")
        ui.onNodeWithText("Сохранить PDF").performScrollTo().assertIsDisplayed()
        capture("export")
        press("Что нужно сдать?")
        assertEquals(GuideKey("practice","practice-submit"),navigator.stack.last())
    }
}

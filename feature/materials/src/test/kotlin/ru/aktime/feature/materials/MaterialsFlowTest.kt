package ru.aktime.feature.materials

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
import ru.aktime.core.model.*
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-w411dp-h915dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class MaterialsFlowTest : FlowFixture() {
    @Test fun lessonLinkFiltersAndPreservesTheBinding() {
        val lesson=LessonRef(LocalDate.parse("2026-12-17"),2,"Сети / практика")
        val fields=mapOf("subject" to lesson.subject,"date" to lesson.date.toString(),"text" to "Схема")
        notes.value=listOf(Note("materials","exact","Точная пара",fields+("slot" to "2")),
            Note("materials","other","Другая пара",fields+("slot" to "3")))
        launchScreen(Feature,ModuleKey("materials",lesson.reference))
        await("Точная пара")
        ui.onNodeWithText("Другая пара").assertDoesNotExist()
        press("По предмету")
        await("Другая пара")
        press("К этой паре")
        press("Добавить материал")
        input("Название","Новый конспект")
        input("Конспект или распознанный текст","Пример")
        press("Сохранить")
        await("Новый конспект")
        assertTrue(lesson.matchesMaterial(notes.value.first()))
        capture("lesson-materials")
    }
    @Test fun completePath() {
        launchScreen(Feature)
        press("Добавить материал")
        input("Название","Расчёт")
        input("Конспект или распознанный текст","Сети и маршрутизация")
        press("Сохранить")
        press("Открыть")
        press("Новая версия")
        input("Конспект или распознанный текст","Сети и коммутаторы")
        press("Сохранить")
        press("Открыть")
        press("История версий · 2")
        capture("versions")
        press("Восстановить как новую")
        await("Открыть")
        assertEquals("Сети и маршрутизация",notes.value.first()["text"])
        assertEquals("Сети и коммутаторы",notes.value[1]["text"])
    }
}

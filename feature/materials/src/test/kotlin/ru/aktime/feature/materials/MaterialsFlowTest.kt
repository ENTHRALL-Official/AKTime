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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-w411dp-h915dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class MaterialsFlowTest : FlowFixture() {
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
        capture("versions")
        press("Восстановить как новую")
        await("Открыть")
        assertEquals("Сети и маршрутизация",notes.value.first()["text"])
        assertEquals("Сети и коммутаторы",notes.value[1]["text"])
    }
}

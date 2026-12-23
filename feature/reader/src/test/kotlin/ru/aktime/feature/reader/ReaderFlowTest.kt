package ru.aktime.feature.reader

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
class ReaderFlowTest : FlowFixture() {
    @Test fun completePath() {
        launchScreen(Feature)
        input("Текст для чтения","Первый абзац\nТок 120 мА")
        press("Открыть текст")
        await("1 / 2")
        ui.onNodeWithContentDescription("Следующий абзац").performClick()
        await("2 / 2")
        capture("paragraph")
        assertEquals("1",notes.value.single()["line"])
        ui.onNodeWithContentDescription("К списку чтения").performClick()
        press("Первый абзац")
        await("2 / 2")
        ui.onNodeWithText("В материалы").performClick()
        assertEquals(ModuleKey("materials",text="Ток 120 мА"),navigator.stack.last())
    }
}

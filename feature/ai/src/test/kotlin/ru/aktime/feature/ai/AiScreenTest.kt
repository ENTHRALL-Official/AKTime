package ru.aktime.feature.ai

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.AkTheme
import ru.aktime.core.preferences.Profile

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w320dp-h720dp-normal-notlong-notround-any-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
class AiScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actionPlanCardAllowsPartialSelectionAndShowsHighRisk() {
        val item1 = PlannedAction(
            id = "a1", callId = "c1", toolName = "set_option",
            title = "Стиль «Минимализм»", summary = "look.preset",
            before = "glass", after = "minimal",
            risk = ActionRisk.NORMAL, payloadJson = "{}"
        )
        val item2 = PlannedAction(
            id = "a2", callId = "c2", toolName = "set_module_enabled",
            title = "Отключить «Смены»", summary = "shifts",
            before = "Включён", after = "Отключён",
            risk = ActionRisk.HIGH_RISK, riskNote = "Записи не будут учитываться",
            payloadJson = "{}"
        )
        var appliedIds: Set<String>? = null
        var rejected = false
        compose.setContent {
            AkTheme(Profile()) {
                ActionPlanCard(
                    plan = PendingPlan("p1", listOf(item1, item2)),
                    undoSnapshot = null,
                    busy = false,
                    onApply = { appliedIds = it },
                    onReject = { rejected = true },
                    onUndo = {}
                )
            }
        }
        compose.onNodeWithText("Высокий риск").assertIsDisplayed()
        compose.onNodeWithText("Записи не будут учитываться").assertIsDisplayed()
        compose.onNodeWithText("Отключить «Смены»").performClick()
        compose.onNodeWithText("Применить выбранное (1)").performClick()
        assertEquals(setOf("a1"), appliedIds)
        compose.onNodeWithText("Отклонить").performClick()
        assertTrue(rejected)
    }
}

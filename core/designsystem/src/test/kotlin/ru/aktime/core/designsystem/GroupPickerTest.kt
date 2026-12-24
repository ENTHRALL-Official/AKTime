package ru.aktime.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.aktime.core.model.CatalogItem
import ru.aktime.core.preferences.Profile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class GroupPickerTest {
    @get:Rule val rule = createComposeRule()

    @Test fun searchKeepsFocusWhenKeyboardReducesAvailableHeight() {
        val height = mutableStateOf(560.dp)
        rule.setContent {
            AkTheme(Profile()) {
                Box(Modifier.height(height.value)) {
                    GroupPicker(listOf(CatalogItem("1", "ИСПП-31")), Profile()) { _, _, _ -> }
                }
            }
        }
        val search = rule.onNode(hasSetTextAction())
        search.performClick().assertIsFocused().performTextInput("ИСП")
        rule.runOnIdle { height.value = 290.dp }
        search.assertIsFocused().performTextInput("П")
        search.assertTextContains("ИСПП")
        rule.runOnIdle { height.value = 560.dp }
        search.assertIsFocused().assertTextContains("ИСПП")
    }
}

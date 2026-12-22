package io.writeopia.designsystem

import androidx.compose.runtime.Composable
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import io.writeopia.theme.WriteopiaTheme

@OptIn(ExperimentalTestApi::class)
class ComponentsUiTest {

    @Test
    fun `a button calls back on click`() = runComposeUiTest {
        var clicks = 0
        setThemed { WrButton(text = "Continue", onClick = { clicks++ }) }

        onNodeWithText("Continue").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun `a disabled button does not call back`() = runComposeUiTest {
        var clicks = 0
        setThemed {
            WrButton(
                text = "Continue",
                onClick = { clicks++ },
                enabled = false,
                modifier = Modifier.testTag("button")
            )
        }

        onNodeWithTag("button").assertIsNotEnabled().performClick()

        assertEquals(0, clicks)
    }

    @Test
    fun `a field keeps its label for screen readers once text is typed`() = runComposeUiTest {
        setThemed {
            var value by remember { mutableStateOf("") }
            WrField(label = "Email") {
                WrTextField(
                    value = value,
                    onValueChange = { value = it },
                    placeholder = "you@example.com",
                    modifier = Modifier.testTag("field")
                )
            }
        }

        onNodeWithTag("field").performTextInput("ana@example.com")

        onNodeWithTag("field").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Email"))
        )
    }

    private fun ComposeUiTest.setThemed(content: @Composable () -> Unit) {
        setContent { WriteopiaTheme(darkTheme = false, content = content) }
    }
}

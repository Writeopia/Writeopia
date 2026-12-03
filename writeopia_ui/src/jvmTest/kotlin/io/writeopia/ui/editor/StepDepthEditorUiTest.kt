@file:OptIn(ExperimentalTime::class, ExperimentalTestApi::class)

package io.writeopia.ui.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import io.writeopia.sdk.manager.WriteopiaManager
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.utils.iterables.Rank
import io.writeopia.ui.WriteopiaEditor
import io.writeopia.ui.drawer.factory.DefaultDrawersDesktop
import io.writeopia.ui.manager.WriteopiaStateManager
import io.writeopia.ui.model.DrawState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** The desktop editor, as the app mounts it, shifting a line with the keyboard. */
class StepDepthEditorUiTest {

    private val line = Rank.at(1)

    private fun managerWith(text: String, depth: Int): WriteopiaStateManager {
        val now = Clock.System.now()
        val manager = WriteopiaStateManager.create(writeopiaManager = WriteopiaManager())
        manager.loadDocument(
            Document(
                content = mapOf(
                    Rank.at(0) to StoryStep(type = StoryTypes.TITLE.type, text = "Title"),
                    line to StoryStep(type = StoryTypes.TEXT.type, text = text, depth = depth)
                ),
                workspaceId = "",
                createdAt = now,
                lastUpdatedAt = now,
                parentId = "root",
                lastSyncedAt = null,
            )
        )
        return manager
    }

    private fun ComposeUiTest.showEditor(manager: WriteopiaStateManager) {
        setContent {
            MaterialTheme {
                val drawState by manager.toDraw.collectAsState(DrawState())
                WriteopiaEditor(
                    drawers = DefaultDrawersDesktop.create(
                        manager = manager,
                        editable = true,
                        aiExplanation = "AI",
                        isDarkTheme = false,
                        onHeaderClick = {},
                        drawConfig = io.writeopia.ui.model.DrawConfig(),
                        fontFamily = null,
                        generateSection = {},
                        receiveExternalFile = { _, _ -> },
                        onDocumentLinkClick = {},
                        linkLeadingIcon = null,
                        customDrawers = emptyMap()
                    ),
                    storyState = drawState
                )
            }
        }
    }

    private fun WriteopiaStateManager.lineNow(): StoryStep = currentStory.value.stories.getValue(line)

    @Test
    fun `tab and shift tab shift the line without typing a tab`() = runComposeUiTest {
        val manager = managerWith("item", depth = 0)
        showEditor(manager)
        val field = onNodeWithTag("MessageDrawer_$line")
        field.performClick()

        field.performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        field.performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        field.performKeyInput { pressKey(Key.Tab) }
        waitForIdle()
        assertEquals(2, manager.lineNow().depth)

        onNodeWithTag("MessageDrawer_$line").performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        waitForIdle()
        assertEquals(1, manager.lineNow().depth)
        assertEquals("item", manager.lineNow().text)
    }

    @Test
    fun `backspace at the start shifts the line back before erasing`() = runComposeUiTest {
        val manager = managerWith("item", depth = 2)
        showEditor(manager)
        val field = onNodeWithTag("MessageDrawer_$line")
        field.performClick()
        field.performTextInputSelection(TextRange(0))

        field.performKeyInput { pressKey(Key.Backspace) }
        waitForIdle()

        assertEquals(1, manager.lineNow().depth)
        assertEquals("item", manager.lineNow().text)
        assertEquals(2, manager.currentStory.value.stories.size, "the line was not merged")
    }

    @Test
    fun `deleting the first letter keeps the shift`() = runComposeUiTest {
        val manager = managerWith("item", depth = 2)
        showEditor(manager)
        val field = onNodeWithTag("MessageDrawer_$line")
        field.performClick()
        field.performTextInputSelection(TextRange(1))

        field.performKeyInput { pressKey(Key.Backspace) }
        waitForIdle()

        assertEquals(2, manager.lineNow().depth, "deleting a letter must not shift the line back")
        assertEquals(2, manager.currentStory.value.stories.size)
    }
}

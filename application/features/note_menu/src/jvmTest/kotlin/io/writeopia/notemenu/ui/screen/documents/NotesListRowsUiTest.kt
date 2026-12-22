package io.writeopia.notemenu.ui.screen.documents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTestApi::class, ExperimentalTime::class)
class NotesListRowsUiTest {

    private val twoHoursAgo = Clock.System.now().toEpochMilliseconds() - 2 * 60 * 60 * 1000
    private val edited = mutableListOf<String>()
    private val opened = mutableListOf<String>()

    private val groceries = document(
        "Groceries",
        StoryStep(type = StoryTypes.TITLE.type, text = "Groceries"),
        StoryStep(type = StoryTypes.CHECK_ITEM.type, text = "Corn"),
        StoryStep(type = StoryTypes.TEXT.type, text = "Something for the weekend"),
    )

    @Test
    fun `the list shows short rows with the first line and the date`() = runComposeUiTest {
        showList(folder("Work"), groceries, presentation("Trip deck"))

        val row = onNodeWithTag("${DOCUMENT_ITEM_TEST_TAG}Groceries")
        assertTrue(row.getUnclippedBoundsInRoot().height <= 60.dp)
        val deck = onNodeWithTag("${PRESENTATION_ITEM_TEST_TAG}Trip deck")
        assertTrue(deck.getUnclippedBoundsInRoot().height <= 60.dp)

        onNodeWithText("Work", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Corn", useUnmergedTree = true).assertIsDisplayed()
        // Only the first line of the document is shown.
        onNodeWithText("Something for the weekend", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a row opens its document and the button of a folder edits it`() = runComposeUiTest {
        showList(folder("Work"), groceries)

        onNodeWithTag("${DOCUMENT_ITEM_TEST_TAG}Groceries").performClick()
        onNodeWithContentDescription("Edit folder", useUnmergedTree = true).performClick()

        assertEquals(listOf("Groceries"), opened)
        assertEquals(listOf("Work"), edited)
    }

    @Test
    fun `a document with only a title has no snippet`() {
        assertEquals("Corn", groceries.previewSnippet())
        assertEquals(
            "",
            document("Empty", StoryStep(type = StoryTypes.TITLE.type, text = "Empty")).previewSnippet()
        )
    }

    private fun ComposeUiTest.showList(vararg items: MenuItemUi) {
        setContent {
            CompositionLocalProvider(LocalPlatform provides PlatformType.MOBILE_PORTRAIT) {
                WriteopiaTheme {
                    SharedTransitionLayout {
                        AnimatedVisibility(visible = true) {
                            NotesCardsScreen(
                                isDarkTheme = false,
                                documents = ResultData.Complete(
                                    NotesUi(items.toList(), NotesArrangement.LIST)
                                ),
                                showAddMenuState = MutableStateFlow(false),
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
                                loadNote = { id, _ -> opened.add(id) },
                                selectionListener = { _, _ -> },
                                folderClick = {},
                                moveRequest = { _, _ -> },
                                changeIcon = { _, _, _, _ -> },
                                onSelection = {},
                                newNote = {},
                                newFolder = {},
                                hideShowMenu = {},
                                editFolder = { folder -> edited.add(folder.documentId) },
                                modifier = Modifier
                                    .width(390.dp)
                                    .background(WriteopiaTheme.colorScheme.globalBackground)
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun folder(title: String) =
        MenuItemUi.FolderUi(documentId = title, title = title, lastUpdatedAt = twoHoursAgo)

    private fun document(title: String, vararg preview: StoryStep) = MenuItemUi.DocumentUi(
        documentId = title,
        title = title,
        selected = false,
        isFavorite = true,
        lastEdit = "",
        parentId = "root",
        preview = preview.toList(),
        highlighted = false,
        isSynced = false,
        lastUpdatedAt = twoHoursAgo
    )

    private fun presentation(title: String) = MenuItemUi.PresentationUi(
        documentId = title,
        title = title,
        selected = false,
        isFavorite = false,
        parentId = "root",
        url = "https://example.com",
        workspaceId = "workspace",
        lastUpdatedAt = twoHoursAgo
    )
}

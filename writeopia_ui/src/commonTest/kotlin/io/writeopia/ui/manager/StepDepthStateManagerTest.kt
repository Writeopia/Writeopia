@file:OptIn(ExperimentalTime::class)

package io.writeopia.ui.manager

import io.writeopia.sdk.manager.WriteopiaManager
import io.writeopia.sdk.model.action.Action
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.repository.UserRepository
import io.writeopia.sdk.utils.iterables.Rank
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalCoroutinesApi::class)
class StepDepthStateManagerTest {

    private val userRepository: UserRepository = object : UserRepository {
        override suspend fun getUser(): WriteopiaUser = WriteopiaUser.disconnectedUser()

        override suspend fun getWorkspace(): Workspace = Workspace.disconnectedWorkspace()
    }

    private fun managerWith(vararg lines: StoryStep): WriteopiaStateManager {
        val now = Clock.System.now()
        val manager = WriteopiaStateManager.create(
            writeopiaManager = WriteopiaManager(),
            dispatcher = UnconfinedTestDispatcher(),
            userRepository = userRepository,
        )
        val content = buildMap {
            put(Rank.at(0), StoryStep(type = StoryTypes.TITLE.type, text = "Title"))
            lines.forEachIndexed { index, step -> put(Rank.at(index + 1), step) }
        }
        manager.loadDocument(
            Document(
                content = content,
                workspaceId = "",
                createdAt = now,
                lastUpdatedAt = now,
                parentId = "root",
                lastSyncedAt = null,
            )
        )
        return manager
    }

    private fun WriteopiaStateManager.depthAt(position: String): Int =
        currentStory.value.stories.getValue(position).depth

    @Test
    fun aStepShiftsRightUpToTheMaximumAndBackToZero() = runTest {
        val manager = managerWith(StoryStep(type = StoryTypes.UNORDERED_LIST_ITEM.type, text = "item"))
        val position = Rank.at(1)

        assertTrue(manager.changeDepth(position, 1))
        assertEquals(1, manager.depthAt(position))
        assertTrue(manager.changeDepth(position, 1))
        assertEquals(2, manager.depthAt(position))
        assertFalse(manager.changeDepth(position, 1), "the depth stops at the maximum")
        assertEquals(StoryStep.MAX_DEPTH, manager.depthAt(position))

        manager.changeDepth(position, -1)
        manager.changeDepth(position, -1)
        assertFalse(manager.changeDepth(position, -1), "the depth stops at 0")
        assertEquals(0, manager.depthAt(position))
        assertEquals("item", manager.currentStory.value.stories.getValue(position).text)
    }

    @Test
    fun theTitleNeverShifts() = runTest {
        val manager = managerWith()

        assertFalse(manager.changeDepth(Rank.at(0), 1))
        assertEquals(0, manager.depthAt(Rank.at(0)))
    }

    @Test
    fun aShiftCanBeUndone() = runTest {
        val manager = managerWith(StoryStep(type = StoryTypes.TEXT.type, text = "line"))

        manager.changeDepth(Rank.at(1), 1)
        assertEquals(1, manager.depthAt(Rank.at(1)))

        manager.undo()
        advanceUntilIdle()
        assertEquals(0, manager.depthAt(Rank.at(1)))
    }

    @Test
    fun theSameShiftAppliesAgainAfterTheDocumentIsReplaced() = runTest {
        val manager = managerWith(StoryStep(type = StoryTypes.TEXT.type, text = "line"))
        val original = manager.currentStory.value.stories

        manager.changeDepth(Rank.at(1), 1)
        assertEquals(1, manager.depthAt(Rank.at(1)))

        // A sync brings back the line at depth 0, the very same step as before the shift.
        val now = Clock.System.now()
        manager.updateDocument(
            Document(
                content = original,
                workspaceId = "",
                createdAt = now,
                lastUpdatedAt = now,
                parentId = "root",
                lastSyncedAt = null,
            )
        )
        assertEquals(0, manager.depthAt(Rank.at(1)))

        assertTrue(manager.changeDepth(Rank.at(1), 1))
        assertEquals(1, manager.depthAt(Rank.at(1)), "the shift was dropped as a repeat")
    }

    @Test
    fun aNewLineKeepsTheDepthOfTheLineItCameFrom() = runTest {
        val manager = managerWith(StoryStep(type = StoryTypes.UNORDERED_LIST_ITEM.type, text = "first", depth = 2))
        val step = manager.currentStory.value.stories.getValue(Rank.at(1))

        manager.onLineBreak(Action.LineBreak(step.copy(text = "first\nsecond"), Rank.at(1)))
        advanceUntilIdle()

        val steps = manager.currentStory.value.stories.values.drop(1)
        assertEquals(listOf("first", "second"), steps.map { it.text })
        assertEquals(listOf(2, 2), steps.map { it.depth })
    }
}

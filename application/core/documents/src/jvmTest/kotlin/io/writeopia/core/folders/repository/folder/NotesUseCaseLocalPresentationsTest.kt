package io.writeopia.core.folders.repository.folder

import io.mockk.coEvery
import io.mockk.mockk
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.common.utils.presentations.LocalPresentationStatus
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.core.configuration.repository.ConfigurationRepository
import io.writeopia.localpresentations.DesktopPresentations
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.persistence.core.repository.InMemoryDocumentRepository
import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.structured.StructuredAi
import io.writeopia.structured.StructuredRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The presentations of the local AI are items of the documents menu like the others. */
class NotesUseCaseLocalPresentationsTest {
    private val workspace = "w1"
    private val folder = Files.createTempDirectory("menu-presentations").toFile()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val desktop = DesktopPresentations(folder, AiTaskManager(scope = work), { FakeModel(*GARDEN) }, { true }, port = 0)
    private val library = desktop.forWorkspace(workspace)

    private val folders = mockk<FolderRepository>(relaxed = true) {
        val inside = Folder.fromName("Talks", workspace).copy(id = "talks", parentId = Folder.ROOT_PATH)
        coEvery { listenForFoldersByParentId(any(), any()) } returns MutableStateFlow(mapOf(Folder.ROOT_PATH to listOf(inside)))
        coEvery { listenForFavoriteFolders(any()) } returns flowOf(emptyList())
        coEvery { getFolderById(any()) } returns null
        coEvery { getFolderById("talks") } returns inside
    }
    private val config = mockk<ConfigurationRepository>(relaxed = true) {
        coEvery { listenOrderPreference(any()) } returns flowOf("")
    }
    private val useCase = NotesUseCase(
        InMemoryDocumentRepository(),
        config,
        folders,
        localPresentationsOf = { id -> library.takeIf { id == workspace } },
    )

    @AfterTest
    fun cleanUp() = runBlocking {
        // Slides may still be written, which would start the server again.
        work.coroutineContext.job.cancelAndJoin()
        desktop.stop()
        folder.deleteRecursively()
        Unit
    }

    private suspend fun shownIn(navigation: NotesNavigation, workspaceId: String = workspace): List<PresentationMenuItem> =
        useCase.listenForMenuItemsPerFolderId(navigation, "user", workspaceId).first()
            .getValue(navigation.id)
            .filterIsInstance<PresentationMenuItem>()

    @Test
    fun `it is listed, moved, made a favorite and deleted`() = runBlocking {
        val id = library.create(PresentationRequest(source = "A school garden", language = "en"))
        withTimeout(20.seconds) { library.activity(id).first { !it.isWorking } }

        val item = shownIn(NotesNavigation.Root).single()
        assertEquals("Garden", item.title)
        assertEquals(LocalPresentationStatus.READY, item.localStatus)
        assertTrue(shownIn(NotesNavigation.Root, "w2").isEmpty(), "another workspace doesn't show it")

        useCase.favoriteDocuments(setOf(id), workspace)
        assertEquals(listOf(id), shownIn(NotesNavigation.Favorites).map { it.id })

        useCase.moveItemsById(setOf(id), workspace, "talks")
        assertEquals("talks", library[id]?.info?.folderId)

        assertTrue(useCase.deletePresentations(setOf(id), workspace).isSuccess)
        assertTrue(library.presentations.value.isEmpty())
    }
}

/** Answers in order, as a small model would. */
private class FakeModel(vararg answers: String) : StructuredAi {
    override val otherComputer: String? = null
    private val answers = ArrayDeque(answers.toList())

    override suspend fun generate(request: StructuredRequest): String =
        answers.removeFirstOrNull() ?: throw LocalAiUnreachableException(Exception("refused"))

    override suspend fun prewarm() = Unit
}

private val GARDEN = arrayOf(
    """{"slides":"none"}""",
    """{"language":"en","title":"Garden","theme":"mono","cover":{"layout":"cover","title":"A garden"},""" +
        """"slides":[{"layout":"timeline","title":"The plan"},{"layout":"timeline","title":"The people"}],""" +
        """"closing":{"layout":"closing","title":"Go"}}""",
    """{"subtitle":"Now"}""",
    """{"step":[{"label":"One","text":"Dig"},{"label":"Two","text":"Sow"},{"label":"Three","text":"Water"}]}""",
    """{"point":["Ana","Rui","Bia"]}""",
    """{"text":"Now"}""",
)

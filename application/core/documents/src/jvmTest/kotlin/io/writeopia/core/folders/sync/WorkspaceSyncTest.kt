@file:OptIn(ExperimentalTime::class)

package io.writeopia.core.folders.sync

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.api.WorkspaceNewData
import io.writeopia.core.folders.repository.folder.FolderRepository
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.persistence.core.repository.InMemoryDocumentRepository
import io.writeopia.sdk.repository.DocumentRepository
import io.writeopia.sdk.serialization.response.DeletedStoryStepsResponse
import io.writeopia.sdk.serialization.response.StoryStepSyncResponse
import io.writeopia.sdk.utils.iterables.Rank
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class WorkspaceSyncTest {

    private val workspaceId = "testWorkspace"

    @Test
    fun `the whole workspace is asked for when it was never received`() = runBlocking {
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        coEvery { folderRepository.getContentSyncedAt(WorkspaceSync.WATERMARK_ID, workspaceId) } returns null
        val (workspaceSync, documentsApi) = successfulSync(folderRepository)

        val before = Clock.System.now()
        val result = workspaceSync.syncWorkspace(workspaceId, force = true)

        assertTrue(result is ResultData.Complete)
        coVerify { documentsApi.getWorkspaceNewData(workspaceId, Instant.DISTANT_PAST, any()) }
        // The watermark is the time taken before the request, on this device's clock.
        val saved = slot<Instant>()
        coVerify { folderRepository.setContentSyncedAt(WorkspaceSync.WATERMARK_ID, workspaceId, capture(saved)) }
        assertTrue(saved.captured >= before)
    }

    @Test
    fun `only what changed since the last sync is asked for`() = runBlocking {
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val syncedAt = Instant.fromEpochMilliseconds(1_000_000)
        coEvery { folderRepository.getContentSyncedAt(WorkspaceSync.WATERMARK_ID, workspaceId) } returns syncedAt
        val (workspaceSync, documentsApi) = successfulSync(folderRepository)

        workspaceSync.syncWorkspace(workspaceId, force = true)

        coVerify { documentsApi.getWorkspaceNewData(workspaceId, syncedAt, any()) }
    }

    @Test
    fun `the received documents are merged step by step and the favorites come after them`() = runBlocking {
        val documentSyncService = syncService()
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val received = document("doc1", "Elsewhere", parentId = "neverOpenedFolder")
        val (workspaceSync, _) = successfulSync(
            folderRepository,
            documentSyncService = documentSyncService,
            newData = WorkspaceNewData(documents = listOf(received), folders = emptyList())
        )

        workspaceSync.syncWorkspace(workspaceId, force = true)

        coVerifyOrder {
            documentSyncService.sendDeletedSteps(workspaceId)
            documentSyncService.syncDocuments(any(), workspaceId)
            documentSyncService.receiveDeletedSteps(workspaceId, any())
            documentSyncService.mergeReceivedDocuments(match { it.size == 1 && it.first().id == received.id }, any(), any())
            // A document favorited elsewhere is on the device by now, so marking it works.
            documentSyncService.receiveFavorites(workspaceId)
        }
    }

    @Test
    fun `the watermark doesn't move while the workspace can't be received`() = runBlocking {
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val documentsApi = mockk<DocumentsApi>()
        coEvery { documentsApi.getWorkspaceNewData(workspaceId, any(), any()) } returns ResultData.Error()
        val workspaceSync = workspaceSync(documentsApi = documentsApi, folderRepository = folderRepository)

        val result = workspaceSync.syncWorkspace(workspaceId, force = true)

        assertTrue(result is ResultData.Error)
        coVerify(exactly = 0) { folderRepository.setContentSyncedAt(any(), any(), any()) }
    }

    @Test
    fun `nothing is received and the watermark doesn't move while the folders can't be sent`() = runBlocking {
        val documentSyncService = syncService()
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val documentsApi = mockk<DocumentsApi>()
        val (workspaceSync, _) = successfulSync(folderRepository, documentsApi, documentSyncService = documentSyncService)
        coEvery { documentsApi.sendFolders(any(), workspaceId) } returns ResultData.Error()

        val result = workspaceSync.syncWorkspace(workspaceId, force = true)

        assertTrue(result is ResultData.Error)
        coVerify(exactly = 0) { documentSyncService.receiveDeletedSteps(any(), any()) }
        coVerify(exactly = 0) { documentSyncService.mergeReceivedDocuments(any(), any(), any()) }
        coVerify(exactly = 0) { folderRepository.setContentSyncedAt(any(), any(), any()) }
    }

    @Test
    fun `the outdated documents and folders of every folder are sent`() = runBlocking {
        val documentRepository = mockk<DocumentRepository>(relaxed = true)
        val documentSyncService = syncService()
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val folderConflictHandler = mockk<FolderConflictHandler>()
        val edited = document("movedDoc", "Moved", parentId = "otherFolder")
        val movedFolder = Folder.fromName("Moved Folder", workspaceId).copy(id = "movedFolder", parentId = "otherFolder")
        coEvery { documentRepository.loadOutdatedDocumentsForWorkspace(workspaceId) } returns listOf(edited)
        coEvery { folderRepository.localOutDatedFolders(workspaceId) } returns listOf(movedFolder)
        coEvery { folderConflictHandler.handleConflict(any(), any()) } returns listOf(movedFolder)
        val (workspaceSync, documentsApi) = successfulSync(
            folderRepository,
            documentRepository = documentRepository,
            documentSyncService = documentSyncService,
            folderConflictHandler = folderConflictHandler,
        )

        workspaceSync.syncWorkspace(workspaceId, force = true)

        coVerify { documentSyncService.syncDocuments(listOf(edited), workspaceId) }
        coVerify { documentsApi.sendFolders(listOf(movedFolder), workspaceId) }
        coVerify { documentSyncService.receiveFavorites(workspaceId) }
    }

    @Test
    fun `nothing is synced for the disconnected workspace`() = runBlocking {
        val documentsApi = mockk<DocumentsApi>()
        val documentSyncService = syncService()
        val workspaceSync = workspaceSync(documentsApi = documentsApi, documentSyncService = documentSyncService)

        val result = workspaceSync.syncWorkspace("disconnected_user", force = true)

        assertTrue(result is ResultData.Complete)
        coVerify(exactly = 0) { documentsApi.getWorkspaceNewData(any(), any(), any()) }
        coVerify(exactly = 0) { documentSyncService.sendDeletedSteps(any()) }
    }

    @Test
    fun `a second sync waits for the one running instead of receiving the workspace twice`() = runBlocking {
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val documentsApi = mockk<DocumentsApi>()
        val firstRequest = CompletableDeferred<Unit>()
        var requests = 0
        coEvery { documentsApi.getWorkspaceNewData(workspaceId, any(), any()) } coAnswers {
            requests++
            if (requests == 1) firstRequest.await()
            ResultData.Complete(WorkspaceNewData(documents = emptyList(), folders = emptyList()))
        }
        coEvery { folderRepository.localOutDatedFolders(workspaceId) } returns emptyList()
        coEvery { documentsApi.sendFolders(any(), workspaceId) } returns ResultData.Complete(Unit)
        // Two instances, like the login screen's and the documents screen's.
        val first = workspaceSync(documentsApi = documentsApi, folderRepository = folderRepository)
        val second = workspaceSync(documentsApi = documentsApi, folderRepository = folderRepository)

        val firstSync = async { first.syncWorkspace(workspaceId, force = true) }
        while (requests == 0) yield()
        val secondSync = async { second.syncWorkspace(workspaceId, force = true) }
        repeat(10) { yield() }
        // The second has not asked the backend: the first still holds the sync.
        assertEquals(1, requests)

        firstRequest.complete(Unit)
        assertTrue(firstSync.await() is ResultData.Complete)
        assertTrue(secondSync.await() is ResultData.Complete)
        assertEquals(2, requests)
    }

    @Test
    fun `a sync right after another is skipped unless forced, whichever instance synced`() = runBlocking {
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val (first, documentsApi) = successfulSync(folderRepository, minSyncInternal = 10_000.milliseconds)
        val second = workspaceSync(
            documentsApi = documentsApi,
            folderRepository = folderRepository,
            minSyncInternal = 10_000.milliseconds
        )

        assertTrue(first.syncWorkspace(workspaceId, force = true) is ResultData.Complete)
        assertTrue(second.syncWorkspace(workspaceId) is ResultData.Idle)
        assertFalse(second.syncWorkspace(workspaceId, force = true) is ResultData.Idle)

        coVerify(exactly = 2) { documentsApi.getWorkspaceNewData(workspaceId, any(), any()) }
    }

    @Test
    fun `a document made in a folder stays there when its steps reached the backend first`() = runBlocking {
        // The editor sends the steps as they are typed; the backend makes the document they belong
        // to at the top level, and only the sync sends its folder. The listing, fetched before
        // that send, still has it at the top level and newer than the copy here.
        val repository = InMemoryDocumentRepository()
        val step = StoryStep(id = "s1", type = StoryTypes.TEXT.type, text = "Hello", lastUpdatedAt = 1_000)
        val local = document("newDoc", "New", parentId = "writeopiaFolder").copy(
            content = mapOf(Rank.at(0) to step),
            lastUpdatedAt = Instant.fromEpochMilliseconds(1_000),
        )
        repository.saveDocument(local)
        val listed = local.copy(parentId = Folder.ROOT_PATH, lastUpdatedAt = Instant.fromEpochMilliseconds(2_000))

        val documentsApi = mockk<DocumentsApi>(relaxed = true)
        val sentParents = mutableListOf<String>()
        coEvery { documentsApi.sendDocuments(any(), workspaceId) } answers {
            sentParents += firstArg<List<Document>>().map { it.parentId }
            ResultData.Complete(Unit)
        }
        coEvery { documentsApi.getUserFavorites(workspaceId) } returns ResultData.Complete(emptyList())
        coEvery { documentsApi.getDeletedStoryStepIds(workspaceId, any()) } returns
            ResultData.Complete(DeletedStoryStepsResponse(stepIds = emptyList(), serverTimestamp = 0))
        val documentSyncService = DocumentSyncService(
            documentRepository = repository,
            syncApi = { request ->
                StoryStepSyncResponse(serverTimestamp = request.requestTimestamp, updatedSteps = emptyList(), deletedIds = emptyList())
            },
            documentsApi = documentsApi,
        )
        val folderRepository = mockk<FolderRepository>(relaxed = true)
        val (workspaceSync, _) = successfulSync(
            folderRepository,
            documentsApi = documentsApi,
            documentRepository = repository,
            documentSyncService = documentSyncService,
            newData = WorkspaceNewData(documents = listOf(listed), folders = emptyList()),
        )

        val result = workspaceSync.syncWorkspace(workspaceId, force = true)

        assertTrue(result is ResultData.Complete)
        assertEquals(listOf("writeopiaFolder"), sentParents)
        val stored = repository.loadDocumentById("newDoc", workspaceId)!!
        assertEquals("writeopiaFolder", stored.parentId)
        assertEquals("Hello", stored.content.values.single().text)
    }

    @Test
    fun `a move made here survives a listing fetched before it was sent`() = runBlocking {
        // Moved here, then typed in: the typing reached the backend, which stamped its copy (still
        // in the old folder) later than the move. The listing carries that copy; the sync sends
        // the move after fetching it.
        val repository = InMemoryDocumentRepository()
        val step = StoryStep(id = "s1", type = StoryTypes.TEXT.type, text = "Typed", lastUpdatedAt = 3_000)
        val local = document("movedDoc", "Moved", parentId = "newFolder").copy(
            content = mapOf(Rank.at(0) to step),
            lastUpdatedAt = Instant.fromEpochMilliseconds(3_000),
            lastSyncedAt = Instant.fromEpochMilliseconds(1_000),
        )
        repository.saveDocument(local)
        val listed = local.copy(
            parentId = "oldFolder",
            lastUpdatedAt = Instant.fromEpochMilliseconds(4_000),
            lastSyncedAt = Instant.fromEpochMilliseconds(4_000),
        )

        val documentsApi = mockk<DocumentsApi>(relaxed = true)
        coEvery { documentsApi.sendDocuments(any(), workspaceId) } returns ResultData.Complete(Unit)
        coEvery { documentsApi.getUserFavorites(workspaceId) } returns ResultData.Complete(emptyList())
        coEvery { documentsApi.getDeletedStoryStepIds(workspaceId, any()) } returns
            ResultData.Complete(DeletedStoryStepsResponse(stepIds = emptyList(), serverTimestamp = 0))
        val documentSyncService = DocumentSyncService(
            documentRepository = repository,
            syncApi = { request ->
                StoryStepSyncResponse(serverTimestamp = request.requestTimestamp, updatedSteps = emptyList(), deletedIds = emptyList())
            },
            documentsApi = documentsApi,
        )
        val (workspaceSync, _) = successfulSync(
            mockk(relaxed = true),
            documentsApi = documentsApi,
            documentRepository = repository,
            documentSyncService = documentSyncService,
            newData = WorkspaceNewData(documents = listOf(listed), folders = emptyList()),
        )

        workspaceSync.syncWorkspace(workspaceId, force = true)

        assertEquals("newFolder", repository.loadDocumentById("movedDoc", workspaceId)!!.parentId)
    }

    private fun document(
        id: String,
        title: String,
        parentId: String = Folder.ROOT_PATH,
    ) = Document(
        id = id,
        title = title,
        createdAt = Instant.DISTANT_PAST,
        lastUpdatedAt = Instant.DISTANT_PAST,
        lastSyncedAt = null,
        workspaceId = workspaceId,
        parentId = parentId
    )

    /** A step sync that succeeds at everything and receives nothing. */
    private fun syncService(): DocumentSyncService = mockk<DocumentSyncService>(relaxed = true).also { service ->
        coEvery { service.sendDeletedSteps(any()) } returns emptySet()
        coEvery { service.syncDocuments(any(), any()) } returns emptyList()
        coEvery { service.receiveDeletedSteps(any(), any()) } returns
            DocumentSyncService.ReceivedDeletions(emptySet(), Instant.fromEpochMilliseconds(0))
        coEvery { service.receiveFavorites(any()) } returns true
    }

    private fun workspaceSync(
        documentRepository: DocumentRepository = mockk(relaxed = true),
        documentsApi: DocumentsApi,
        documentSyncService: DocumentSyncService = syncService(),
        folderConflictHandler: FolderConflictHandler = mockk<FolderConflictHandler>().also {
            coEvery { it.handleConflict(any(), any()) } returns emptyList()
        },
        folderRepository: FolderRepository = mockk(relaxed = true),
        minSyncInternal: kotlin.time.Duration = 0.milliseconds,
    ): WorkspaceSync = WorkspaceSync(
        folderRepository = folderRepository,
        documentRepository = documentRepository,
        documentsApi = documentsApi,
        documentSyncService = documentSyncService,
        folderConflictHandler = folderConflictHandler,
        imageSync = mockk(relaxed = true),
        minSyncInternal = minSyncInternal,
    )

    private fun successfulSync(
        folderRepository: FolderRepository,
        documentsApi: DocumentsApi = mockk(),
        documentRepository: DocumentRepository = mockk(relaxed = true),
        documentSyncService: DocumentSyncService = syncService(),
        folderConflictHandler: FolderConflictHandler = mockk<FolderConflictHandler>().also {
            coEvery { it.handleConflict(any(), any()) } returns emptyList()
        },
        newData: WorkspaceNewData = WorkspaceNewData(documents = emptyList(), folders = emptyList()),
        minSyncInternal: kotlin.time.Duration = 0.milliseconds,
    ): Pair<WorkspaceSync, DocumentsApi> {
        coEvery { documentsApi.getWorkspaceNewData(workspaceId, any(), any()) } returns ResultData.Complete(newData)
        coEvery { folderRepository.localOutDatedFolders(workspaceId) } returns emptyList()
        coEvery { documentsApi.sendFolders(any(), workspaceId) } returns ResultData.Complete(Unit)

        val workspaceSync = workspaceSync(
            documentRepository = documentRepository,
            documentsApi = documentsApi,
            documentSyncService = documentSyncService,
            folderConflictHandler = folderConflictHandler,
            folderRepository = folderRepository,
            minSyncInternal = minSyncInternal,
        )
        return workspaceSync to documentsApi
    }
}

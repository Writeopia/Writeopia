@file:OptIn(ExperimentalTime::class)

package io.writeopia.core.folders.repository.folder

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.writeopia.common.utils.presentations.LocalPresentationState
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.core.presentations.WebPresentationsRepository
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.persistence.core.repository.InMemoryDocumentRepository
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class NotesUseCaseLocalPresentationsTest {

    private val web = mockk<WebPresentationsRepository>(relaxed = true) {
        coEvery { byIds(any(), any()) } returns emptyList()
    }
    private val folders = mockk<FolderRepository>(relaxed = true) {
        coEvery { getFolderById(any()) } returns null
    }
    private val local = mockk<LocalPresentations>(relaxed = true) {
        every { this@mockk.contains(any()) } answers { firstArg<String>() == "here" }
    }
    private val useCase = NotesUseCase(InMemoryDocumentRepository(), mockk(relaxed = true), folders, { web }, { local })

    private val item = PresentationMenuItem(
        id = "here",
        title = "Bread",
        createdAt = Instant.fromEpochMilliseconds(0),
        lastUpdatedAt = Instant.fromEpochMilliseconds(0),
        workspaceId = "w",
        favorite = false,
        parentId = Folder.ROOT_PATH,
        url = "",
        documentId = "",
        local = LocalPresentationState.READY,
    )

    @Test
    fun `the ones on this computer are deleted here, never asked to the backend`() = runBlocking<Unit> {
        useCase.deletePresentations(setOf("here"), "w")
        coVerify { local.delete("here") }
        coVerify(exactly = 0) { web.delete(any(), any()) }

        useCase.deletePresentations(setOf("here", "published"), "w")
        coVerify { web.delete(setOf("published"), "w") }
    }

    @Test
    fun `moving and finding them reaches both`() = runBlocking<Unit> {
        every { local.menuItems(setOf("here"), "w") } returns listOf(item)
        assertEquals(listOf("here"), useCase.moveItemsById(listOf("here"), "w", "folder").map { it.id })

        coVerify { local.move(listOf("here"), "folder") }
    }
}

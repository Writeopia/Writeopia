package io.writeopia.api.documents.webpresentation

import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.databse.configurePersistence
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A page is in the public place only while its presentation is published. */
class WebPresentationPublishingTest {

    private val db = configurePersistence()
    private val debugStorage = DebugWebPresentationStorage()
    private val workspaceId = "ws-publishing-${UUID.randomUUID()}"

    /** Runs right after a public copy is written, before the service looks at the row again. */
    private var afterPublicCopy: suspend () -> Unit = {}

    private val storage = object : WebPresentationStorage by debugStorage {
        override suspend fun publish(workspaceId: String, presentationId: String, html: ByteArray) {
            debugStorage.publish(workspaceId, presentationId, html)
            afterPublicCopy()
        }
    }
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })

    @AfterTest
    fun tearDown() {
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    private suspend fun save(html: String, id: String? = null): WebPresentationRow =
        assertIs<WebPresentationsService.Result.Published>(
            service.publish(workspaceId, "doc", "user", "Deck", html, presentationId = id)
        ).presentation

    private suspend fun publicPage(id: String) = debugStorage.publicPage(id)?.decodeToString()

    @Test
    fun `a new page is never public, nor is a new version of a private one`() = runTest {
        val deck = save("v1")
        assertFalse(deck.published)
        assertNull(publicPage(deck.id))

        assertFalse(save("v2", deck.id).published)
        assertNull(publicPage(deck.id))
    }

    @Test
    fun `a new version of a published page replaces the public copy`() = runTest {
        val deck = save("v1")
        assertTrue(assertNotNull(service.setPublished(workspaceId, deck.id, true)).published)
        assertEquals("v1", publicPage(deck.id))

        assertTrue(save("v2", deck.id).published)
        assertEquals("v2", publicPage(deck.id))
    }

    @Test
    fun `a page unpublished while a new version is written doesn't stay public`() = runTest {
        val deck = save("v1")
        service.setPublished(workspaceId, deck.id, true)

        afterPublicCopy = {
            afterPublicCopy = {}
            db.setWebPresentationPublished(deck.id, workspaceId, false)
        }
        assertFalse(save("v2", deck.id).published)
        assertNull(publicPage(deck.id))
        assertEquals("v2", debugStorage.read(workspaceId, deck.id)?.decodeToString())
    }

    @Test
    fun `a presentation whose public copy fails stays private`() = runTest {
        val deck = save("v1")
        afterPublicCopy = { error("bucket down") }

        assertFailsWith<IllegalStateException> { service.setPublished(workspaceId, deck.id, true) }
        assertFalse(assertNotNull(db.webPresentation(deck.id, workspaceId)).published)
        assertNull(publicPage(deck.id))
    }

    @Test
    fun `deleting a published presentation takes its public copy down`() = runTest {
        val deck = save("v1")
        service.setPublished(workspaceId, deck.id, true)

        assertTrue(service.delete(workspaceId, deck.id))
        assertNull(publicPage(deck.id))
        assertNull(debugStorage.read(workspaceId, deck.id))
    }
}

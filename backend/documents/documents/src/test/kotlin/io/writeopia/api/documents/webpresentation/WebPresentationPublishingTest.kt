package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.backend.models.WebPresentationStorage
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

    private val db = configureTestPersistence()
    private val debugStorage = DebugWebPresentationStorage()
    private val workspaceId = "ws-publishing-${UUID.randomUUID()}"

    /** Runs right after a public copy is written, before the service looks at the row again. */
    private var afterPublicCopy: suspend () -> Unit = {}

    /** Runs before a public copy is taken down. */
    private var beforeUnpublish: suspend () -> Unit = {}

    private val storage = object : WebPresentationStorage by debugStorage {
        override suspend fun unpublish(workspaceId: String, presentationId: String) {
            beforeUnpublish()
            debugStorage.unpublish(workspaceId, presentationId)
        }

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
    fun `a presentation whose public copy can't be taken down still says it is public`() = runTest {
        val deck = save("v1")
        service.setPublished(workspaceId, deck.id, true)

        beforeUnpublish = { error("bucket down") }
        assertFailsWith<IllegalStateException> { service.setPublished(workspaceId, deck.id, false) }
        assertTrue(assertNotNull(db.webPresentation(deck.id, workspaceId)).published)

        beforeUnpublish = {}
        assertFalse(assertNotNull(service.setPublished(workspaceId, deck.id, false)).published)
        assertNull(publicPage(deck.id))
    }

    @Test
    fun `a page made public while it is being unpublished doesn't stay public`() = runTest {
        val deck = save("v1")
        service.setPublished(workspaceId, deck.id, true)

        // A new version, written between the first removal of the copy and the row.
        var removals = 0
        beforeUnpublish = { if (++removals == 2) debugStorage.publish(workspaceId, deck.id, "v2".toByteArray()) }
        service.setPublished(workspaceId, deck.id, false)

        assertNull(publicPage(deck.id))
    }

    @Test
    fun `the key of a private page opens it for an hour`() = runTest {
        var time = 0L
        val pages = DebugWebPresentationStorage(baseUrl = "http://test", now = { time })
        pages.store(workspaceId, "p1", "v1".toByteArray())
        val key = pages.temporaryUrl(workspaceId, "p1").substringAfter("key=")

        time = 60 * 60 * 1000L - 1
        assertEquals("v1", pages.temporaryPage("p1", key)?.decodeToString())
        time++
        assertNull(pages.temporaryPage("p1", key))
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

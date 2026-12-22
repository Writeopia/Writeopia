package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * An edit admitted before a workspace deletion started may write its page after the deletion
 * swept the pages: it must take the page down itself, like a publish does.
 */
class WebPresentationsServiceClosingTest {

    private val db = configureTestPersistence()
    private val storage = DebugWebPresentationStorage()
    private val workspaceId = "ws-closing-${UUID.randomUUID()}"
    private var closed = false
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { closed })

    private val page = "<!doctype html><html><head>" +
        "<script type=\"application/json\" id=\"writeopia-content\">" +
        "{\"slides\":[{\"id\":\"s1\",\"fields\":[{\"key\":\"title\",\"text\":\"Hello\"}]}]}</script>\n" +
        PresentationContent.BINDING_SCRIPT +
        "</head><body><section><h2 data-wr=\"s1.title\"></h2></section>" +
        "<script>window.writeopiaDeck = {count: 1, current: () => 0, go: (i) => {}};</script></body></html>"

    @AfterTest
    fun tearDown() {
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    private suspend fun published(): WebPresentationRow =
        assertIs<WebPresentationsService.Result.Published>(
            service.publish(workspaceId, "doc", "user", "Deck", page, presentationId = null)
        ).presentation

    @Test
    fun `a text edit that lands after the deletion started takes its page down`() = runTest {
        val presentation = published()
        closed = true

        val edited = WebPresentationContentApi(
            listOf(WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "Bye"))))
        )
        val result = service.updateContent(workspaceId, presentation.id, "user", edited)

        assertEquals(
            WebPresentationsService.WORKSPACE_BEING_DELETED,
            assertIs<WebPresentationsService.Content.Invalid>(result).message
        )
        assertNull(storage.read(workspaceId, presentation.id))
        assertNull(db.webPresentation(presentation.id, workspaceId))
    }

    @Test
    fun `a page replaced after the deletion started is taken down`() = runTest {
        val presentation = published()
        closed = true

        val result = service.replacePage(workspaceId, presentation.id, "user", page.replace("Hello", "Bye"), basedOn = page)

        assertIs<WebPresentationsService.Result.Invalid>(result)
        assertNull(storage.read(workspaceId, presentation.id))
        assertNull(db.webPresentation(presentation.id, workspaceId))
    }
}

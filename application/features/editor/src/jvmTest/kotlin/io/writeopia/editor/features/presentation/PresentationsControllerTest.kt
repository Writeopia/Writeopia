@file:OptIn(ExperimentalTime::class)

package io.writeopia.editor.features.presentation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.mockk
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.core.presentations.jobs.InAppPresentationJobFollower
import io.writeopia.editor.features.presentation.viewmodel.PresentationsController
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.assertIs
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class PresentationsControllerTest {

    /** Runs the AI tasks right away, instead of in the background like the app does. */
    private fun TestScope.aiTasks() = AiTaskManager(
        dispatcher = UnconfinedTestDispatcher(testScheduler),
        scope = backgroundScope,
        autoRemoveDelayMs = 0
    )

    private fun auth(workspace: Workspace?, tier: Tier): AuthRepository = mockk(relaxed = true) {
        coEvery { getWorkspace() } returns workspace
        coEvery { getUser() } returns WriteopiaUser(id = "u1", email = "u@w.io", name = "U", tier = tier)
    }

    private val online = Workspace(
        id = "w1",
        userId = "u1",
        name = "Team",
        lastSync = Instant.fromEpochMilliseconds(0),
        selected = true,
        role = "ADMIN"
    )

    /**
     * The backend's generate route and its job: the POST answers a queued job (or [failure]), the
     * job is then read as writing and done. With [hold], the POST answers once it completes (a slow AI);
     * with [holdDone], the job stays writing until it completes.
     */
    private fun api(
        requests: MutableList<String> = mutableListOf(),
        failure: String? = null,
        hold: CompletableDeferred<Unit>? = null,
        /** How many POSTs answer 404 before the document is there. */
        notSyncedFor: Int = 0,
        holdDone: CompletableDeferred<Unit>? = null,
        /** How many reads of the job fail (the network) before it answers. */
        failedReads: Int = 0,
    ): WebPresentationsApi {
        var posts = 0
        var failures = failedReads
        val reads = ArrayDeque(
            listOf(
                """{"id":"j1","documentId":"d1","status":"writing"}""",
                """{"id":"j1","documentId":"d1","status":"done","presentation":{"id":"wp2","documentId":"d1",""" +
                    """"folderId":"f1","title":"Sky","url":"https://pages.test/wp2","sizeBytes":1,"createdAt":5,"updatedAt":5}}""",
            )
        )
        return WebPresentationsApi(
            clientProvider = {
                HttpClient(
                    MockEngine { request ->
                        synchronized(requests) { requests.add("${request.method.value} ${request.url.encodedPath}") }
                        val json = headersOf(HttpHeaders.ContentType, "application/json")
                        when {
                            request.method == HttpMethod.Get && failures > 0 -> {
                                failures--
                                respond("", HttpStatusCode.ServiceUnavailable, json)
                            }
                            request.method == HttpMethod.Get -> {
                                if (reads.size == 1) holdDone?.await()
                                respond(reads.removeFirst(), HttpStatusCode.OK, json)
                            }
                            failure != null -> respond("""{"error":"$failure"}""", HttpStatusCode.NotFound, json)
                            posts++ < notSyncedFor -> respond("""{"error":"not synced"}""", HttpStatusCode.NotFound, json)
                            else -> {
                                hold?.await()
                                respond("""{"id":"j1","documentId":"d1","status":"queued"}""", HttpStatusCode.Accepted, json)
                            }
                        }
                    }
                )
            },
            baseUrl = "https://api.test",
            sleep = {},
        )
    }

    private fun TestScope.controller(
        workspace: Workspace?,
        tier: Tier,
        api: WebPresentationsApi = api(),
        aiTaskManager: AiTaskManager = aiTasks(),
        dispatcher: CoroutineDispatcher? = null,
    ) = PresentationsController(
        scope = this,
        documentId = { "d1" },
        authRepository = auth(workspace, tier),
        api = api,
        // The desktop's follower: an AI task, the card kept in a repository that does nothing here.
        follower = InAppPresentationJobFollower(api, mockk(relaxed = true), aiTaskManager),
        dispatcher = dispatcher ?: UnconfinedTestDispatcher(testScheduler),
        beforeGenerate = {},
        notSyncedRetryMs = 0,
        handOffScope = this,
    )

    @Test
    fun `a new presentation is a published web page, opened and shown with its link`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val controller = controller(online, Tier.PREMIUM, api(requests))
        assertTrue(controller.isAvailable.value)

        controller.openDialog()
        assertTrue(controller.showDialog.value)
        controller.generate()

        // The client answers on a thread of its own: wait for it.
        val page = controller.publishedPage.first { it != null }!!
        assertEquals("https://pages.test/wp2", page.url)
        assertEquals("f1", page.folderId)
        assertEquals("wp2", controller.created.value?.id)
        assertEquals(
            listOf("POST /api/docs/workspace/w1/document/d1/web-presentations/generate") +
                List(2) { "GET /api/docs/workspace/w1/web-presentation-job/j1" },
            requests
        )
        controller.isGenerating.first { !it }
        assertNull(controller.error.value)
        assertNull(controller.stage.value)

        controller.consumePublishedPage()
        assertNull(controller.publishedPage.value)
        // Still shown in the dialog, with its link.
        assertEquals("wp2", controller.created.value?.id)
    }

    @Test
    fun `the AI tasks list tells the stage the generation is at`() = runTest(UnconfinedTestDispatcher()) {
        val aiTasks = aiTasks()
        // The job stays at "writing" until the list has shown it: the tasks are a StateFlow, so a
        // stage replaced at once by the next could be missed by a collector.
        val done = CompletableDeferred<Unit>()
        val controller = controller(online, Tier.PREMIUM, api(holdDone = done), aiTaskManager = aiTasks)

        controller.openDialog()
        controller.generate()

        aiTasks.tasks.first { tasks -> tasks.any { it.description == "Creating a presentation: Writing the page…" } }
        done.complete(Unit)
        controller.publishedPage.first { it != null }
    }

    @Test
    fun `a page the cloud AI could not make shows the reason`() = runTest(UnconfinedTestDispatcher()) {
        val controller = controller(online, Tier.PREMIUM, api(failure = "Sync it and try again."))

        controller.generate()

        assertEquals("Sync it and try again.", controller.error.first { it != null })
        controller.isGenerating.first { !it }
        assertNull(controller.created.value)
        assertNull(controller.publishedPage.value)
    }

    @Test
    fun `a document not on the backend yet is asked for once more`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val controller = controller(online, Tier.PREMIUM, api(requests, notSyncedFor = 1))

        controller.openDialog()
        controller.generate()

        assertEquals("wp2", controller.publishedPage.first { it != null }!!.id)
        assertEquals(2, requests.count { it.startsWith("POST") })
    }

    @Test
    fun `a free account is shown the premium notice instead of the dialog`() = runTest(UnconfinedTestDispatcher()) {
        val controller = controller(online, Tier.FREE)

        assertTrue(controller.isAvailable.value)
        controller.openDialog()

        assertTrue(controller.premiumRequested.value)
        assertFalse(controller.showDialog.value)
        controller.dismissPremium()
        assertFalse(controller.premiumRequested.value)
    }

    @Test
    fun `the private space has no presentations`() = runTest(UnconfinedTestDispatcher()) {
        assertFalse(controller(Workspace.disconnectedWorkspace(), Tier.PREMIUM).isAvailable.value)
        assertFalse(controller(null, Tier.PREMIUM).isAvailable.value)
    }

    @Test
    fun `opening the dialog again starts clean`() = runTest(UnconfinedTestDispatcher()) {
        val controller = controller(online, Tier.PREMIUM)
        controller.openDialog()
        controller.generate()
        controller.created.first { it != null }
        controller.isGenerating.first { !it }

        controller.hideDialog()
        controller.openDialog()

        assertNull(controller.created.value)
        assertNull(controller.error.value)
    }

    @Test
    fun `the job is followed as an AI task that can be cancelled from outside the editor`() = runTest(UnconfinedTestDispatcher()) {
        val aiTasks = aiTasks()
        // The job stays at "writing" until released, like a slow AI.
        val holdDone = CompletableDeferred<Unit>()
        val requests = mutableListOf<String>()
        val controller = controller(online, Tier.PREMIUM, api(requests, holdDone = holdDone), aiTasks)

        controller.generate()

        // The client answers on a thread of its own: wait for the task to run.
        val task = aiTasks.tasks.first { tasks -> tasks.any { it.status == AiTaskStatus.RUNNING } }.single()
        assertEquals(AiTaskType.PRESENTATION, task.type)
        assertTrue(controller.isGenerating.value)
        // A second click starts nothing.
        controller.generate()
        assertEquals(1, aiTasks.tasks.value.size)

        // What the indicator's cancel does
        aiTasks.cancelTask(task.id)
        holdDone.complete(Unit)

        controller.isGenerating.first { !it }
        assertNull(controller.created.value)
        assertNull(controller.error.value)
        // Stopped on the backend too, not only no longer followed.
        awaitRequest(requests, CANCEL_J1)
    }

    @Test
    fun `cancelling from the dialog stops the job on the backend`() = runTest(UnconfinedTestDispatcher()) {
        val aiTasks = aiTasks()
        val requests = mutableListOf<String>()
        val holdDone = CompletableDeferred<Unit>()
        val controller = controller(online, Tier.PREMIUM, api(requests, holdDone = holdDone), aiTasks)

        controller.generate()
        aiTasks.tasks.first { tasks -> tasks.any { it.status == AiTaskStatus.RUNNING } }
        controller.cancel()

        assertFalse(controller.isGenerating.value)
        awaitRequest(requests, CANCEL_J1)
        assertEquals(1, requests.count { it == CANCEL_J1 }, "asked once")
        holdDone.complete(Unit)
        assertNull(controller.error.value)
    }

    /** The client sends on threads of its own: waits, in real time, for [request] to be sent. */
    private suspend fun awaitRequest(requests: List<String>, request: String) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (synchronized(requests) { request !in requests }) delay(10)
        }
    }

    private companion object {
        const val CANCEL_J1 = "POST /api/docs/workspace/w1/web-presentation-job/j1/cancel"
    }

    @Test
    fun `after Do in background the page is made but not opened in the browser`() = runTest(UnconfinedTestDispatcher()) {
        val holdDone = CompletableDeferred<Unit>()
        val controller = controller(online, Tier.PREMIUM, api(holdDone = holdDone))
        controller.openDialog()
        controller.generate()

        // "Do in background": the person goes back to writing.
        controller.hideDialog()
        holdDone.complete(Unit)

        assertEquals("wp2", controller.created.first { it != null }!!.id)
        controller.isGenerating.first { !it }
        assertNull(controller.publishedPage.value)
    }

    @Test
    fun `a cancel before the generation even started leaves the button usable`() = runTest(UnconfinedTestDispatcher()) {
        // The listener is queued, not run: cancelled before its first line.
        val queued = StandardTestDispatcher(testScheduler)
        val requests = mutableListOf<String>()
        // The start request answers only after the cancel: the mock engine answers on its own
        // thread, and an answer before the cancel would have the job followed instead.
        val hold = CompletableDeferred<Unit>()
        val controller = controller(online, Tier.PREMIUM, api(requests, hold = hold), dispatcher = queued)

        controller.generate()
        assertTrue(controller.isGenerating.value)
        controller.cancel()

        assertFalse(controller.isGenerating.value)
        assertNull(controller.stage.value)
        hold.complete(Unit)
        advanceUntilIdle()
        assertFalse(controller.isGenerating.value)
        // The job the start request got is stopped on the backend once it answers.
        awaitRequest(requests, CANCEL_J1)

        // A new press starts a new generation.
        controller.openDialog()
        controller.generate()
        assertTrue(controller.isGenerating.value)
        advanceUntilIdle()
        assertEquals("wp2", controller.publishedPage.first { it != null }!!.id)
    }

    @Test
    fun `a job whose following gave up is followed again, not made again`() = runTest(UnconfinedTestDispatcher()) {
        val requests = mutableListOf<String>()
        val aiTasks = aiTasks()
        // The first following gives up after its failed reads.
        val api = api(requests, failedReads = 3)
        val follower = InAppPresentationJobFollower(api, mockk(relaxed = true), aiTasks)

        val first = follower.follow("w1", "j1", "Creating a presentation").last()
        assertIs<PresentationJobUpdate.Failed>(first)

        val second = follower.follow("w1", "j1", "Creating a presentation").last()
        assertEquals("wp2", assertIs<PresentationJobUpdate.Done>(second).presentation.id)
        assertTrue(requests.none { it.startsWith("POST") }, "no new job: the same one is read again")
    }
}

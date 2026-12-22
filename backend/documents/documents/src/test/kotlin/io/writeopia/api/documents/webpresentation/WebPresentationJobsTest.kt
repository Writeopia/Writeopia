@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class WebPresentationJobsTest {

    private val db = configureTestPersistence()
    private val storage = DebugWebPresentationStorage()
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })
    private val workspaceId = "ws-jobs-${UUID.randomUUID()}"

    private val document = Document(
        id = "doc-1",
        title = "Roadmap",
        content = mapOf("0001000000" to StoryStep(type = StoryTypes.TEXT.type, text = "Ship the editor")),
        createdAt = Instant.fromEpochMilliseconds(0),
        lastUpdatedAt = Instant.fromEpochMilliseconds(0),
        lastSyncedAt = null,
        workspaceId = workspaceId,
        parentId = "root",
    )

    private fun TestScope.jobs(
        ai: PresentationAi,
        now: () -> Long = { 1_000L },
        hold: CompletableDeferred<Unit>? = null,
        dailyLimit: Int = 10,
    ) =
        WebPresentationJobs(
            db = db,
            generator = { _ ->
                WebPresentationGenerator(
                    service = service,
                    document = { _, _ -> hold?.await(); document },
                    ai = ai,
                    renderer = FakeRenderer(),
                    now = now,
                )
            },
            scope = this,
            now = now,
            dailyLimit = dailyLimit,
        )

    private fun WebPresentationJobs.started(userId: String = "user-1", documentId: String = "doc-1") =
        assertIs<WebPresentationJobs.Start.Started>(start(workspaceId, documentId, userId, null))

    @AfterTest
    fun tearDown() {
        db.webPresentationJobEntityQueries.deleteByWorkspaceId(workspaceId)
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    @Test
    fun `a job is queued, runs in the background and ends with the published presentation`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi())

        val (job, running) = jobs.started()
        assertEquals(WebPresentationJobStatus.QUEUED, job.status)

        running!!.join()
        val done = assertNotNull(jobs.job(job.id, workspaceId))
        assertEquals(WebPresentationJobStatus.DONE, done.status)
        assertEquals(db.webPresentationsOfWorkspace(workspaceId).single().id, done.presentationId)
        assertNull(done.error)
    }

    @Test
    fun `a brief job runs with no document and a second click answers the same job`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi())

        val first = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = null)
        )
        val second = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = null)
        )
        assertEquals(first.job.id, second.job.id)
        assertNull(second.running)
        assertEquals("", first.job.documentId)

        first.running!!.join()
        val done = assertNotNull(jobs.job(first.job.id, workspaceId))
        assertEquals(WebPresentationJobStatus.DONE, done.status)
        assertEquals("", db.webPresentationsOfWorkspace(workspaceId).single().documentId)
    }

    @Test
    fun `a different brief or folder is a job of its own`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi())

        val first = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = null)
        )
        val otherBrief = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about chess clubs", folderId = null)
        )
        val otherFolder = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = "folder-2")
        )

        assertEquals(3, setOf(first.job.id, otherBrief.job.id, otherFolder.job.id).size)
        assertNotNull(otherBrief.running)
        assertNotNull(otherFolder.running)
        assertEquals("", otherBrief.job.documentId)
        listOf(first, otherBrief, otherFolder).forEach { it.running!!.join() }
    }

    @Test
    fun `the same folder written another way is the same request`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi())

        val first = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = "folder-2")
        )
        val again = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = " folder-2 ")
        )
        val root = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = "  ")
        )
        val rootAgain = assertIs<WebPresentationJobs.Start.Started>(
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = null)
        )

        assertEquals(first.job.id, again.job.id)
        assertEquals(root.job.id, rootAgain.job.id)
        listOf(first, root).forEach { it.running!!.join() }
    }

    @Test
    fun `a cancelled job ends at once and never publishes`() = runTest(StandardTestDispatcher()) {
        val hold = CompletableDeferred<Unit>()
        val jobs = jobs(ScriptedAi(), hold = hold)
        val (job, running) = jobs.started()
        // It runs up to reading the document, then waits there.
        testScheduler.runCurrent()

        val cancelled = assertNotNull(jobs.cancel(job.id, workspaceId, "user-1"))
        assertEquals(WebPresentationJobStatus.FAILED, cancelled.status)
        assertEquals(WebPresentationJobs.CANCELLED, cancelled.error)

        // The run here is stopped: the AI isn't asked for anything more.
        hold.complete(Unit)
        running!!.join()
        assertTrue(running.isCancelled)
        assertEquals(WebPresentationJobStatus.FAILED, jobs.job(job.id, workspaceId)!!.status)
        assertTrue(db.webPresentationsOfWorkspace(workspaceId).isEmpty())

        // A new press makes a new job: the cancelled one is over.
        assertNotEquals(job.id, jobs.started().job.id)
    }

    @Test
    fun `only its author cancels a job, and an ended job stays as it is`() = runTest(StandardTestDispatcher()) {
        val hold = CompletableDeferred<Unit>()
        val jobs = jobs(ScriptedAi(), hold = hold)
        val (job, running) = jobs.started()

        assertNull(jobs.cancel(job.id, workspaceId, "user-2"))
        assertNull(jobs.cancel("missing", workspaceId, "user-1"))
        assertNull(jobs.cancel(job.id, "another-workspace", "user-1"))

        hold.complete(Unit)
        running!!.join()
        val done = assertNotNull(jobs.cancel(job.id, workspaceId, "user-1"))
        assertEquals(WebPresentationJobStatus.DONE, done.status)
        assertNotNull(done.presentationId)
    }

    @Test
    fun `a document id shaped like a brief key is told apart`() {
        assertTrue(WebPresentationJobs.isBriefKey(WebPresentationJobs.briefKey("Club", "A deck", null)))
        assertFalse(WebPresentationJobs.isBriefKey("document-1"))
    }

    @Test
    fun `brief jobs count in the daily limit of presentations`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi(), dailyLimit = 1)

        jobs.started().running!!.join()

        assertEquals(
            WebPresentationJobs.Start.LimitReached,
            jobs.startFromBrief(workspaceId, "user-1", "Club", "A deck about clubs", folderId = null)
        )
    }

    @Test
    fun `a failed job keeps the reason for the person`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi(plans = listOf("no", "still no")))

        val (job, running) = jobs.started()
        running!!.join()

        val failed = assertNotNull(jobs.job(job.id, workspaceId))
        assertEquals(WebPresentationJobStatus.FAILED, failed.status)
        assertEquals("The AI could not make the presentation. Please try again.", failed.error)
    }

    @Test
    fun `a second click while a job runs answers the same job`() = runTest(StandardTestDispatcher()) {
        val hold = CompletableDeferred<Unit>()
        val jobs = jobs(ScriptedAi(), hold = hold)

        val (first, running) = jobs.started()
        val (second, none) = jobs.started()
        assertEquals(first.id, second.id)
        assertNull(none)
        // Another person, or another document, gets a job of their own.
        assertNotEquals(first.id, jobs.started(userId = "user-2").job.id)
        assertNotEquals(first.id, jobs.started(documentId = "doc-2").job.id)

        hold.complete(Unit)
        running!!.join()
    }

    @Test
    fun `a job reported stalled while it runs stops and never publishes`() = runTest(StandardTestDispatcher()) {
        var time = 1_000L
        val hold = CompletableDeferred<Unit>()
        val jobs = jobs(ScriptedAi(), now = { time }, hold = hold)
        val (job, running) = jobs.started()
        // It runs up to reading the document, then waits there.
        testScheduler.runCurrent()

        time += 26 * 60 * 1000L
        val stalled = assertNotNull(jobs.job(job.id, workspaceId))
        assertEquals(WebPresentationJobStatus.FAILED, stalled.status)
        assertEquals(WebPresentationJobs.STALLED, stalled.error)

        // It goes on after all: its next stage finds the job ended and stops, so the person, who
        // was told it failed, doesn't get a presentation behind their back.
        hold.complete(Unit)
        running!!.join()
        assertEquals(WebPresentationJobStatus.FAILED, jobs.job(job.id, workspaceId)!!.status)
        assertEquals(emptyList(), db.webPresentationsOfWorkspace(workspaceId))
        // And a new click starts a new job.
        assertNotEquals(job.id, jobs.started().job.id)
    }

    @Test
    fun `a job reported stalled while it waited for a slot never runs`() = runTest(StandardTestDispatcher()) {
        var time = 1_000L
        val ai = ScriptedAi()
        val jobs = jobs(ai, now = { time })
        val (job, running) = jobs.started()

        // Still queued: the slot wait has a longer limit than a running stage.
        time += 10 * 60 * 1000L
        assertEquals(WebPresentationJobStatus.QUEUED, jobs.job(job.id, workspaceId)!!.status)
        time += 16 * 60 * 1000L
        assertEquals(WebPresentationJobStatus.FAILED, jobs.job(job.id, workspaceId)!!.status)

        running!!.join()
        assertTrue(ai.prompts.isEmpty())
        assertEquals(emptyList(), db.webPresentationsOfWorkspace(workspaceId))
    }

    @Test
    fun `a person can start only so many presentations a day`() = runTest(StandardTestDispatcher()) {
        var time = 1_000L
        val jobs = jobs(ScriptedAi(), now = { time }, dailyLimit = 2)
        jobs.started(documentId = "doc-1").running!!.join()
        jobs.started(documentId = "doc-2").running!!.join()

        assertIs<WebPresentationJobs.Start.LimitReached>(jobs.start(workspaceId, "doc-3", "user-1", null))
        // Someone else still can, and so can this person a day later.
        jobs.started(userId = "user-2").running!!.join()
        time += 24 * 60 * 60 * 1000L + 1
        jobs.started(documentId = "doc-3").running!!.join()
    }

    @Test
    fun `an unknown job, or one of another workspace, is not found`() = runTest(StandardTestDispatcher()) {
        val jobs = jobs(ScriptedAi())
        val (job, running) = jobs.started()
        running!!.join()

        assertNull(jobs.job("missing", workspaceId))
        assertNull(jobs.job(job.id, "another-workspace"))
    }
}

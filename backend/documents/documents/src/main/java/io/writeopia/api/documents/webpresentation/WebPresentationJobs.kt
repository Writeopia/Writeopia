package io.writeopia.api.documents.webpresentation

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.genai.service.GenerationOptions
import io.writeopia.sdk.serialization.request.EditedSlideApi
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import io.writeopia.sql.WriteopiaDbBackend
import io.writeopia.sql.Web_presentation_job_entity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A presentation the cloud AI is making or changing, as the apps follow it. */
data class WebPresentationJob(
    val id: String,
    val workspaceId: String,
    val documentId: String,
    val userId: String,
    val kind: String,
    val status: String,
    val presentationId: String?,
    val error: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Runs the [WebPresentationGenerator] in the background: [start] keeps a row and answers at once,
 * the generation moves the row through its stages, and the apps read it with [job].
 *
 * The documents service runs with CPU always allocated in production (`cpu_idle = false`), so the
 * work goes on after the response. A job can't run longer than [jobTimeoutMs]; one whose instance
 * stopped in the middle never ends, so [job] reports it failed once it hasn't moved for
 * [staleAfterMs] ([queuedStaleAfterMs] while it waits for a free slot). A job reported failed that
 * way stops at its next stage if it is in fact still running, so it never publishes a second
 * presentation behind the person's back.
 */
class WebPresentationJobs(
    private val db: WriteopiaDbBackend,
    private val generator: (userId: String) -> WebPresentationGenerator,
    private val slideEditor: ((userId: String) -> WebPresentationSlideEditor)? = null,
    // IO: the jobs block on the database (JDBC) and on the storage between their suspending calls.
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
    private val jobTimeoutMs: Long = 6 * 60 * 1000L,
    private val staleAfterMs: Long = 8 * 60 * 1000L,
    private val queuedStaleAfterMs: Long = 25 * 60 * 1000L,
    /** How many presentations one person may start in a day. */
    private val dailyLimit: Int = dailyLimitFromEnvironment(),
    /** How many slide changes one person may start in a day. */
    private val dailyEditLimit: Int = dailyEditLimitFromEnvironment(),
    /** How many presentations one instance makes at once; the others wait in the queue. */
    maxConcurrent: Int = 2,
) {
    private val permits = Semaphore(maxConcurrent)

    /**
     * Starts on this instance one at a time: two requests at the same moment (a double click)
     * could otherwise each capture its time before the other inserts, so that the first to look
     * sees only its own row and runs, while the second sees an older row that isn't the one
     * running and runs too. Starts on two instances still rely on the oldest row winning.
     */
    private val startLock = Any()

    sealed interface Start {
        /** [running] is null when the job was already running (a second click, another device). */
        data class Started(val job: WebPresentationJob, val running: Job?) : Start

        data object LimitReached : Start

        /** The slides of the presentation are being changed already (by anyone): one change at a time. */
        data object Busy : Start
    }

    /** The job of a run whose row was reported failed meanwhile: the run stops quietly. */
    private class Abandoned : Exception()

    /**
     * Starts making a presentation of [documentId]. The person's job for the same document that
     * hasn't ended is answered instead of a new one, so a double click makes one presentation.
     */
    fun start(workspaceId: String, documentId: String, userId: String, folderId: String?): Start {
        synchronized(startLock) {
            running(userId, documentId, workspaceId).firstOrNull()?.let { return Start.Started(it, null) }

            val time = now()
            val queries = db.webPresentationJobEntityQueries
            if (queries.countSince(userId, KIND_GENERATE, time - DAY_MS).executeAsOne() >= dailyLimit) return Start.LimitReached
            queries.deleteOlderThan(time - DAY_MS)

            val id = UUID.randomUUID().toString()
            queries.insert(id, workspaceId, documentId, userId, KIND_GENERATE, WebPresentationJobStatus.QUEUED, null, time, time)

            // Two starts at the same moment (two devices, two instances) both insert; both see both
            // rows here, and both keep the oldest: the other one is removed before it runs.
            val winner = running(userId, documentId, workspaceId).firstOrNull()
            if (winner != null && winner.id != id) {
                queries.deleteById(id)
                return Start.Started(winner, null)
            }

            val job = scope.launch {
                permits.withPermit {
                    run(id, workspaceId, "the web presentation of document $documentId") { onStage ->
                        generator(userId).generate(workspaceId, documentId, userId, folderId, onStage)
                    }
                }
            }
            track(id, job)
            return Start.Started(job(id, workspaceId)!!, job)
        }
    }

    /**
     * Starts making a presentation from a [brief] (the presentation assistant), with no document.
     * The person's unfinished job for the same title, brief and folder is answered instead of a
     * new one, so a double click makes one presentation; a different brief (or folder) is a job of
     * its own, never answered with another's. The row keeps [briefKey] where a document job keeps
     * its document id; the job reads as having no document. Counts in the same daily limit.
     */
    fun startFromBrief(workspaceId: String, userId: String, title: String, brief: String, folderId: String?): Start {
        synchronized(startLock) {
            val documentId = briefKey(title, brief, folderId)
            running(userId, documentId, workspaceId).firstOrNull()?.let { return Start.Started(it, null) }

            val time = now()
            val queries = db.webPresentationJobEntityQueries
            if (queries.countSince(userId, KIND_GENERATE, time - DAY_MS).executeAsOne() >= dailyLimit) return Start.LimitReached
            queries.deleteOlderThan(time - DAY_MS)

            val id = UUID.randomUUID().toString()
            queries.insert(id, workspaceId, documentId, userId, KIND_GENERATE, WebPresentationJobStatus.QUEUED, null, time, time)

            val winner = running(userId, documentId, workspaceId).firstOrNull()
            if (winner != null && winner.id != id) {
                queries.deleteById(id)
                return Start.Started(winner, null)
            }

            val job = scope.launch {
                permits.withPermit {
                    run(id, workspaceId, "a web presentation from a brief") { onStage ->
                        generator(userId).generateFromBrief(workspaceId, userId, title, brief, folderId, onStage)
                    }
                }
            }
            track(id, job)
            return Start.Started(job(id, workspaceId)!!, job)
        }
    }

    /**
     * Starts changing the slides of [presentation] to [slides] (the edit screen's "Update"). One
     * change of a presentation runs at a time, whoever started it: another one is answered [Start.Busy].
     */
    fun startSlideChange(presentation: WebPresentationRow, userId: String, slides: List<EditedSlideApi>): Start {
        synchronized(startLock) {
            val editor = slideEditor ?: throw IllegalStateException("No slide editor")
            val workspaceId = presentation.workspaceId
            if (runningChanges(presentation.id, workspaceId).isNotEmpty()) return Start.Busy

            val time = now()
            val queries = db.webPresentationJobEntityQueries
            if (queries.countSince(userId, KIND_SLIDES, time - DAY_MS).executeAsOne() >= dailyEditLimit) return Start.LimitReached
            queries.deleteOlderThan(time - DAY_MS)

            val id = UUID.randomUUID().toString()
            queries.insert(
                id,
                workspaceId,
                presentation.documentId,
                userId,
                KIND_SLIDES,
                WebPresentationJobStatus.QUEUED,
                presentation.id,
                time,
                time
            )
            // Two changes at the same moment: the oldest is kept, the other is told to wait.
            val winner = runningChanges(presentation.id, workspaceId).firstOrNull()
            if (winner != null && winner.id != id) {
                queries.deleteById(id)
                return Start.Busy
            }

            val job = scope.launch {
                permits.withPermit {
                    run(id, workspaceId, "the slides of presentation ${presentation.id}") { onStage ->
                        editor(userId).edit(workspaceId, presentation.id, userId, slides, onStage)
                    }
                }
            }
            track(id, job)
            return Start.Started(job(id, workspaceId)!!, job)
        }
    }

    /** The runs of this instance, by job id, so a cancel stops the AI at once. */
    private val runs = ConcurrentHashMap<String, Job>()

    private fun track(id: String, job: Job) {
        runs[id] = job
        job.invokeOnCompletion { runs.remove(id, job) }
    }

    /**
     * Stops the job [id] for its author [userId]: an unfinished job ends failed ([CANCELLED]),
     * its run here is cancelled, and a run on another instance stops at its next stage, like a
     * stalled one. A job already publishing is left to finish (its page then stands). Null when
     * the job isn't the person's or doesn't exist; else the job as it is now.
     */
    fun cancel(id: String, workspaceId: String, userId: String): WebPresentationJob? {
        val job = job(id, workspaceId)?.takeIf { it.userId == userId } ?: return null
        // Publishing: the page is being stored, stopping now could leave it without its row.
        if (WebPresentationJobStatus.isFinal(job.status) || job.status == WebPresentationJobStatus.PUBLISHING) return job
        fail(id, CANCELLED)
        runs[id]?.cancel()
        return job(id, workspaceId)
    }

    fun job(id: String, workspaceId: String): WebPresentationJob? =
        db.webPresentationJobEntityQueries.selectById(id, workspaceId).executeAsOneOrNull()?.toJob()?.let(::withStaleness)

    /** The person's unfinished jobs for the document, the oldest first (stalled ones are failed). */
    private fun running(userId: String, documentId: String, workspaceId: String): List<WebPresentationJob> =
        db.webPresentationJobEntityQueries.selectAllActive(userId, documentId, workspaceId).executeAsList()
            .map { it.toJob() }
            .map(::withStaleness)
            .filterNot { WebPresentationJobStatus.isFinal(it.status) }

    /** The unfinished changes of the slides of a presentation, the oldest first (stalled ones are failed). */
    private fun runningChanges(presentationId: String, workspaceId: String): List<WebPresentationJob> =
        db.webPresentationJobEntityQueries.selectAllActiveOfPresentation(presentationId, workspaceId).executeAsList()
            .map { it.toJob() }
            .map(::withStaleness)
            .filterNot { WebPresentationJobStatus.isFinal(it.status) }

    /** Runs [work] for the job [id]; [what] names it in the logs. */
    private suspend fun run(
        id: String,
        workspaceId: String,
        what: String,
        work: suspend (onStage: suspend (String) -> Unit) -> WebPresentationGenerator.Result,
    ) {
        // Reported stalled while it waited for a slot: the person was told, nothing runs.
        if (job(id, workspaceId)?.status != WebPresentationJobStatus.QUEUED) return

        val result = try {
            withTimeout(jobTimeoutMs) {
                work { stage ->
                    // Nothing updated: the job was reported failed meanwhile, so it stops here.
                    if (db.webPresentationJobEntityQueries.updateStatus(stage, now(), id).await() == 0L) throw Abandoned()
                }
            }
        } catch (e: Abandoned) {
            logger.info("Web presentation job $id was abandoned (reported stalled or cancelled); stopped")
            return
        } catch (e: TimeoutCancellationException) {
            WebPresentationGenerator.Result.Error(TOO_LONG, "The job passed ${jobTimeoutMs / 1000} s")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Making $what failed", e)
            WebPresentationGenerator.Result.Error(FAILED)
        }

        when (result) {
            is WebPresentationGenerator.Result.Published ->
                db.webPresentationJobEntityQueries.finish(result.presentation.id, now(), id)

            is WebPresentationGenerator.Result.NotFound -> fail(id, result.message)
            is WebPresentationGenerator.Result.Invalid -> fail(id, result.message)
            is WebPresentationGenerator.Result.Error -> {
                logger.error("Making $what failed: ${result.detail}")
                fail(id, result.message)
            }
        }
    }

    private fun fail(id: String, message: String) {
        db.webPresentationJobEntityQueries.fail(message, now(), id)
    }

    private fun withStaleness(job: WebPresentationJob): WebPresentationJob {
        if (WebPresentationJobStatus.isFinal(job.status)) return job
        val limit = if (job.status == WebPresentationJobStatus.QUEUED) queuedStaleAfterMs else staleAfterMs
        if (now() - job.updatedAt <= limit) return job
        fail(job.id, STALLED)
        return job.copy(status = WebPresentationJobStatus.FAILED, error = STALLED, updatedAt = now())
    }

    companion object {
        /** Jobs are kept a day, long enough for an app that comes back to read how its job ended. */
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        const val DEFAULT_DAILY_LIMIT = 10
        const val DEFAULT_DAILY_EDIT_LIMIT = 30

        const val KIND_GENERATE = "generate"
        const val KIND_SLIDES = "slides"

        const val FAILED = "The AI could not make the presentation. Please try again."
        const val STALLED = "The presentation could not be finished. Please try again."
        const val CANCELLED = "The presentation was cancelled."
        const val TOO_LONG = "The presentation took too long to make. Please try again."
        const val LIMIT_REACHED = "You reached today's limit of presentations. Try again tomorrow."
        const val EDIT_LIMIT_REACHED = "You reached today's limit of slide changes. Try again tomorrow."
        const val BUSY = "The slides of this presentation are being changed. Wait until that is done."

        /** Marks the rows of brief jobs: real document ids never start with it. */
        private const val BRIEF_KEY_PREFIX = "brief:"

        /** What identifies a brief request among the person's jobs: a hash of what makes it. */
        internal fun briefKey(title: String, brief: String, folderId: String?): String {
            val digest = MessageDigest.getInstance("SHA-256")
            // The folder as the generator reads it: " f " and "f" are the same request.
            val folder = folderId?.trim()?.takeIf { it.isNotEmpty() } ?: WebPresentationsService.ROOT_FOLDER
            listOf(title, brief, folder).forEach { part ->
                // Each part with its length, so "ab"+"c" and "a"+"bc" differ.
                digest.update("${part.length}:$part".toByteArray(Charsets.UTF_8))
            }
            return BRIEF_KEY_PREFIX + digest.digest().joinToString("") { "%02x".format(it) }
        }

        /**
         * True for an id a document job can't have: its row would read as a brief's. Refused
         * when a document's presentation is asked for.
         */
        fun isBriefKey(documentId: String): Boolean = documentId.startsWith(BRIEF_KEY_PREFIX)

        internal fun documentIdOf(key: String): String =
            if (key.startsWith(BRIEF_KEY_PREFIX)) WebPresentationGenerator.NO_DOCUMENT else key

        /** `WEB_PRESENTATIONS_PER_DAY`, [DEFAULT_DAILY_LIMIT] without it. */
        fun dailyLimitFromEnvironment(): Int =
            System.getenv("WEB_PRESENTATIONS_PER_DAY")?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_DAILY_LIMIT

        /** `WEB_PRESENTATION_EDITS_PER_DAY`, [DEFAULT_DAILY_EDIT_LIMIT] without it. */
        fun dailyEditLimitFromEnvironment(): Int =
            System.getenv("WEB_PRESENTATION_EDITS_PER_DAY")?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_DAILY_EDIT_LIMIT
    }
}

private fun Web_presentation_job_entity.toJob() = WebPresentationJob(
    id = id,
    workspaceId = workspace_id,
    documentId = WebPresentationJobs.documentIdOf(document_id),
    userId = user_id,
    kind = kind,
    status = status,
    presentationId = presentation_id,
    error = error,
    createdAt = created_at,
    updatedAt = updated_at,
)

/**
 * [PresentationAi] over Gemini ([GenAiService]); the reviewer answers JSON about PNG screenshots.
 * Each call's tokens go to [onUsage] (the `ai_usage` table), and no call waits longer than
 * [timeoutMs].
 */
class GenAiPresentationAi(
    private val genAi: GenAiService,
    private val model: String? = null,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val onUsage: (TokenUsage) -> Unit = {},
) : PresentationAi {

    override suspend fun text(prompt: String, json: Boolean, thinkingBudget: Int?, maxOutputTokens: Int?): AiGenerateResponse {
        val (answer, usage) = genAi.generateWithOptionsAndUsage(
            prompt,
            model,
            GenerationOptions(json, thinkingBudget, maxOutputTokens, timeoutMs)
        )
        onUsage(usage)
        return answer
    }

    override suspend fun withImages(prompt: String, pngs: List<ByteArray>): AiGenerateResponse {
        val (answer, usage) = genAi.generateWithImagesAndUsage(
            prompt,
            pngs.map { it to "image/png" },
            model,
            GenerationOptions(json = true, thinkingBudget = REVIEW_THINKING, timeoutMs = timeoutMs)
        )
        onUsage(usage)
        return answer
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 180_000
        private const val REVIEW_THINKING = 1024

        /** The operation type of the `ai_usage` rows of this pipeline. */
        const val USAGE_OPERATION = "web_presentation"
    }
}

/** Records [usage] of [userId] in `ai_usage`, so the cost of the presentations shows with the rest. */
internal fun WriteopiaDbBackend.recordPresentationUsage(userId: String, usage: TokenUsage, now: Long) {
    if (usage.totalTokens <= 0) return
    aiUsageEntityQueries.insert(
        id = UUID.randomUUID().toString(),
        user_id = userId,
        operation_type = GenAiPresentationAi.USAGE_OPERATION,
        input_tokens = usage.inputTokens,
        output_tokens = usage.outputTokens,
        total_tokens = usage.totalTokens,
        model = System.getenv("GENAI_MODEL") ?: "default",
        created_at = now,
    )
}

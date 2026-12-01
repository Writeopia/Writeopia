package io.writeopia.api.documents.webpresentation

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.genai.service.GenerationOptions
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
import java.util.UUID

/** A presentation the cloud AI is making, as the apps follow it. */
data class WebPresentationJob(
    val id: String,
    val workspaceId: String,
    val documentId: String,
    val userId: String,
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
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val now: () -> Long = System::currentTimeMillis,
    private val jobTimeoutMs: Long = 6 * 60 * 1000L,
    private val staleAfterMs: Long = 8 * 60 * 1000L,
    private val queuedStaleAfterMs: Long = 25 * 60 * 1000L,
    /** How many presentations one person may start in a day. */
    private val dailyLimit: Int = dailyLimitFromEnvironment(),
    /** How many presentations one instance makes at once; the others wait in the queue. */
    maxConcurrent: Int = 2,
) {
    private val permits = Semaphore(maxConcurrent)

    sealed interface Start {
        /** [running] is null when the job was already running (a second click, another device). */
        data class Started(val job: WebPresentationJob, val running: Job?) : Start

        data object LimitReached : Start
    }

    /** The job of a run whose row was reported failed meanwhile: the run stops quietly. */
    private class Abandoned : Exception()

    /**
     * Starts making a presentation of [documentId]. The person's job for the same document that
     * hasn't ended is answered instead of a new one, so a double click makes one presentation.
     */
    fun start(workspaceId: String, documentId: String, userId: String, folderId: String?): Start {
        running(userId, documentId, workspaceId).firstOrNull()?.let { return Start.Started(it, null) }

        val time = now()
        val queries = db.webPresentationJobEntityQueries
        if (queries.countSince(userId, time - DAY_MS).executeAsOne() >= dailyLimit) return Start.LimitReached
        queries.deleteOlderThan(time - DAY_MS)

        val id = UUID.randomUUID().toString()
        queries.insert(id, workspaceId, documentId, userId, WebPresentationJobStatus.QUEUED, time, time)

        // Two starts at the same moment (two devices, two instances) both insert; both see both
        // rows here, and both keep the oldest: the other one is removed before it runs.
        val winner = running(userId, documentId, workspaceId).firstOrNull()
        if (winner != null && winner.id != id) {
            queries.deleteById(id)
            return Start.Started(winner, null)
        }

        val job = scope.launch {
            permits.withPermit { run(id, workspaceId, documentId, userId, folderId) }
        }
        return Start.Started(job(id, workspaceId)!!, job)
    }

    fun job(id: String, workspaceId: String): WebPresentationJob? =
        db.webPresentationJobEntityQueries.selectById(id, workspaceId).executeAsOneOrNull()?.toJob()?.let(::withStaleness)

    /** The person's unfinished jobs for the document, the oldest first (stalled ones are failed). */
    private fun running(userId: String, documentId: String, workspaceId: String): List<WebPresentationJob> =
        db.webPresentationJobEntityQueries.selectAllActive(userId, documentId, workspaceId).executeAsList()
            .map { it.toJob() }
            .map(::withStaleness)
            .filterNot { WebPresentationJobStatus.isFinal(it.status) }

    private suspend fun run(id: String, workspaceId: String, documentId: String, userId: String, folderId: String?) {
        // Reported stalled while it waited for a slot: the person was told, nothing runs.
        if (job(id, workspaceId)?.status != WebPresentationJobStatus.QUEUED) return

        val result = try {
            withTimeout(jobTimeoutMs) {
                generator(userId).generate(workspaceId, documentId, userId, folderId) { stage ->
                    // Nothing updated: the job was reported failed meanwhile, so it stops here.
                    if (db.webPresentationJobEntityQueries.updateStatus(stage, now(), id).await() == 0L) throw Abandoned()
                }
            }
        } catch (e: Abandoned) {
            logger.info("Web presentation job $id was abandoned (reported stalled); stopped")
            return
        } catch (e: TimeoutCancellationException) {
            WebPresentationGenerator.Result.Error(TOO_LONG, "The job passed ${jobTimeoutMs / 1000} s")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Making the web presentation of document $documentId failed", e)
            WebPresentationGenerator.Result.Error(FAILED)
        }

        when (result) {
            is WebPresentationGenerator.Result.Published ->
                db.webPresentationJobEntityQueries.finish(result.presentation.id, now(), id)

            is WebPresentationGenerator.Result.NotFound -> fail(id, result.message)
            is WebPresentationGenerator.Result.Invalid -> fail(id, result.message)
            is WebPresentationGenerator.Result.Error -> {
                logger.error("Web presentation of document $documentId failed: ${result.detail}")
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

        const val FAILED = "The AI could not make the presentation. Please try again."
        const val STALLED = "The presentation could not be finished. Please try again."
        const val TOO_LONG = "The presentation took too long to make. Please try again."
        const val LIMIT_REACHED = "You reached today's limit of presentations. Try again tomorrow."

        /** `WEB_PRESENTATIONS_PER_DAY`, [DEFAULT_DAILY_LIMIT] without it. */
        fun dailyLimitFromEnvironment(): Int =
            System.getenv("WEB_PRESENTATIONS_PER_DAY")?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_DAILY_LIMIT
    }
}

private fun Web_presentation_job_entity.toJob() = WebPresentationJob(
    id = id,
    workspaceId = workspace_id,
    documentId = document_id,
    userId = user_id,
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

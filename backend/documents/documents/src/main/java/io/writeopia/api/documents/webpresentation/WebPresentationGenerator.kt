package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.DeckPlan
import io.writeopia.api.documents.webpresentation.generation.DeckPrompts
import io.writeopia.api.documents.webpresentation.generation.DeckReview
import io.writeopia.api.documents.webpresentation.generation.PageChecks
import io.writeopia.api.documents.webpresentation.generation.PageProblem
import io.writeopia.api.documents.webpresentation.generation.PageRenderer
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.connection.logger
import io.writeopia.sdk.export.DocumentToMarkdown
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Base64

/** The AI calls of the pipeline, without the types of the SDK (tests answer them with fakes). */
interface PresentationAi {
    suspend fun text(prompt: String, json: Boolean, thinkingBudget: Int?, maxOutputTokens: Int?): AiGenerateResponse

    suspend fun withImages(prompt: String, pngs: List<ByteArray>): AiGenerateResponse
}

/**
 * The Presentation button of the editor: the cloud AI makes a presentation of a document as one
 * web page, which is published like the pages of Claude Code ([WebPresentationsService]) and shows
 * as a card in the documents menu.
 *
 * The steps run one after the other, each AI call with one job and a fixed answer format; this
 * class decides what happens next:
 * 1. Planner: is the document a brief (it says what presentation it wants) or content to present?
 *    The plan of the page (JSON).
 * 2. Writer: the whole page from the plan, scripts included, exposing `window.writeopiaDeck`.
 * 3. Static checks ([PageChecks.static]).
 * 4. Renderer: the page in a headless browser ([PageRenderer]), the opening view and each step.
 * 5. Reviewer: the screenshots against the plan (JSON verdict).
 * 6. Repair: the problems go back to the writer, then 3 to 5 again, at most [maxRepairs] times.
 * The best page without hard problems is published; none means the person is told it failed.
 * Without a [renderer] (local runs), pages are only checked statically and not reviewed.
 */
class WebPresentationGenerator(
    private val service: WebPresentationsService,
    private val document: suspend (documentId: String, workspaceId: String) -> Document?,
    private val ai: PresentationAi,
    private val renderer: PageRenderer?,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxRepairs: Int = 2,
    private val maxAiCalls: Int = 8,
    /** After this long no repair starts: the best page so far is published. */
    private val deadlineMs: Long = 240_000,
) {
    sealed interface Result {
        data class Published(val presentation: WebPresentationRow) : Result

        /** The document isn't in the workspace (not synced yet, or deleted). */
        data class NotFound(val message: String) : Result

        /** The document can't be turned into a presentation. */
        data class Invalid(val message: String) : Result

        /** The AI failed: [message] is for the person, [detail] for the logs. */
        data class Error(val message: String, val detail: String = message) : Result
    }

    /** One page that was checked: what it is, what is wrong with it, and the review's score. */
    internal data class Attempt(val html: String, val problems: List<PageProblem>, val review: DeckReview?) {
        val hardProblems: List<PageProblem> get() = problems.filter { it.hard }
        val score: Int get() = review?.score ?: 5
    }

    private class Budget(private val max: Int) {
        var used = 0
            private set

        fun take(): Boolean = (used < max).also { if (it) used++ }
    }

    suspend fun generate(
        workspaceId: String,
        documentId: String,
        userId: String,
        folderId: String?,
        onStage: suspend (String) -> Unit = {},
    ): Result {
        val document = document(documentId, workspaceId)
            ?: return Result.NotFound("The document was not found on the server. Sync it and try again.")

        val markdown = DocumentToMarkdown.parse(document.content).trim()
        if (markdown.isBlank()) return Result.Invalid("The document has no text to make a presentation from.")
        if (markdown.length > MAX_DOCUMENT_LENGTH) {
            return Result.Invalid(
                "The document is too long for a presentation: ${markdown.length} characters, at most $MAX_DOCUMENT_LENGTH."
            )
        }
        val folder = folderId?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.parentId.takeIf { it.isNotBlank() }
            ?: WebPresentationsService.ROOT_FOLDER

        return make(
            workspaceId = workspaceId,
            documentId = documentId,
            userId = userId,
            documentTitle = document.title.trim().ifEmpty { "Presentation" },
            markdown = markdown,
            folder = folder,
            brief = false,
            onStage = onStage,
        )
    }

    /**
     * The presentation assistant: a presentation made from [brief] (what the interview learned)
     * with no document, published in [folderId] (the top level when null) with an empty document id.
     */
    suspend fun generateFromBrief(
        workspaceId: String,
        userId: String,
        title: String,
        brief: String,
        folderId: String?,
        onStage: suspend (String) -> Unit = {},
    ): Result {
        val text = brief.trim()
        if (text.isEmpty()) return Result.Invalid("The brief is empty.")
        val documentTitle = title.trim().ifEmpty { "Presentation" }

        return make(
            workspaceId = workspaceId,
            documentId = NO_DOCUMENT,
            userId = userId,
            documentTitle = documentTitle,
            markdown = "# $documentTitle\n\n$text",
            folder = folderId?.trim()?.takeIf { it.isNotEmpty() } ?: WebPresentationsService.ROOT_FOLDER,
            brief = true,
            onStage = onStage,
        )
    }

    private suspend fun make(
        workspaceId: String,
        documentId: String,
        userId: String,
        documentTitle: String,
        markdown: String,
        folder: String,
        brief: Boolean,
        onStage: suspend (String) -> Unit,
    ): Result {
        val start = now()
        val budget = Budget(maxAiCalls)

        onStage(WebPresentationJobStatus.PLANNING)
        val plan = plan(documentTitle, markdown, brief, budget)
            ?: return Result.Error(FAILED, "No plan: the planner answered nothing usable")

        onStage(WebPresentationJobStatus.WRITING)
        var html = write(DeckPrompts.writer(plan, markdown), budget)
            ?: return Result.Error(FAILED, "The writer answered no page")

        val attempts = mutableListOf<Attempt>()
        var repairs = 0
        while (true) {
            onStage(WebPresentationJobStatus.CHECKING)
            val attempt = check(html, plan, budget)
            attempts += attempt
            val good = attempt.hardProblems.isEmpty() && (attempt.review == null || attempt.review.ok)
            if (good) break
            if (repairs >= maxRepairs || now() - start > deadlineMs) break

            val problems = attempt.problems.map { it.text } + attempt.review?.problems.orEmpty()
            onStage(WebPresentationJobStatus.FIXING)
            html = write(DeckPrompts.repair(plan, html, problems), budget) ?: break
            repairs++
        }

        // Later attempts win ties: they had the problems of the earlier ones to fix.
        val best = attempts.withIndex()
            .filter { (_, attempt) -> attempt.hardProblems.isEmpty() }
            .maxWithOrNull(compareBy({ it.value.score }, { it.index }))
            ?.value
            ?: return Result.Error(
                "The AI could not make a presentation that works. Please try again.",
                "Every page had hard problems: " + attempts.last().hardProblems.joinToString(" | ") { it.text }
            )

        onStage(WebPresentationJobStatus.PUBLISHING)
        val title = plan.title.trim().ifEmpty { documentTitle }.take(WebPresentationsService.MAX_TITLE_LENGTH)

        logger.info(
            "Web presentation of ${documentId.ifEmpty { "a brief" }}: kind ${plan.kind}, ${attempts.size} page(s), " +
                "$repairs repair(s), ${budget.used} AI call(s), ${now() - start} ms"
        )

        return when (
            val published = service.publish(
                workspaceId = workspaceId,
                documentId = documentId,
                userId = userId,
                title = title,
                html = best.html,
                presentationId = null,
                folderId = folder,
                fromBrief = brief,
            )
        ) {
            is WebPresentationsService.Result.Published -> Result.Published(published.presentation)
            is WebPresentationsService.Result.Invalid -> Result.Invalid(published.message)
            is WebPresentationsService.Result.TooLarge -> Result.Error(FAILED, published.message)
            WebPresentationsService.Result.NotFound -> Result.Error(FAILED, "The presentation could not be saved")
        }
    }

    /** The plan, asked once more when the first answer isn't one. */
    private suspend fun plan(title: String, markdown: String, brief: Boolean, budget: Budget): DeckPlan? {
        repeat(2) {
            if (!budget.take()) return null
            val answer = ai.text(
                DeckPrompts.planner(title, markdown, brief),
                json = true,
                thinkingBudget = PLAN_THINKING,
                maxOutputTokens = null
            )
            answer.response?.let(DeckPrompts::parsePlan)
                ?.let { plan -> if (brief) plan.copy(kind = DeckPlan.KIND_BRIEF) else plan }
                ?.let { return it }
            logger.warn("Presentation plan unusable: ${answer.error ?: answer.response?.take(200)}")
        }
        return null
    }

    private suspend fun write(prompt: String, budget: Budget): String? {
        if (!budget.take()) return null
        val answer = ai.text(prompt, json = false, thinkingBudget = WRITE_THINKING, maxOutputTokens = WRITE_MAX_TOKENS)
        return answer.response?.let(DeckPrompts::extractHtml)
            .also { if (it == null) logger.warn("Presentation page unusable: ${answer.error ?: answer.response?.take(200)}") }
    }

    private suspend fun check(html: String, plan: DeckPlan, budget: Budget): Attempt {
        val problems = PageChecks.static(html).toMutableList()
        val renderer = renderer
        if (problems.any { it.hard } || renderer == null) return Attempt(html, problems, review = null)

        val request = RenderRequest(html = html, steps = minOf(plan.items.size, RenderRequest.MAX_STEPS))
        // Once more after a pause: the renderer may be busy (one page at a time per instance).
        val render = renderOrNull(renderer, request) ?: run {
            delay(RENDER_RETRY_DELAY_MS)
            renderOrNull(renderer, request)
        } ?: run {
            // The renderer being down doesn't stop the presentation: it is only checked statically.
            logger.error("The renderer failed twice; the page is published without being rendered")
            return Attempt(html, problems, review = null)
        }
        problems += PageChecks.rendered(render, PresentationContent.extract(html))

        val review = if (problems.none { it.hard } && budget.take()) review(plan, render) else null
        return Attempt(html, problems, review)
    }

    private suspend fun renderOrNull(renderer: PageRenderer, request: RenderRequest): RenderResponse? =
        try {
            renderer.render(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("The renderer failed: ${e.message}")
            null
        }

    /** The reviewer's verdict on the opening view and a few steps; null when it answers nothing usable. */
    private suspend fun review(plan: DeckPlan, render: RenderResponse): DeckReview? {
        val opening = render.shots.filter { it.step < 0 }.take(1)
        val steps = render.shots.filter { it.step >= 0 }.let { shots ->
            if (shots.size <= REVIEW_STEPS) shots else List(REVIEW_STEPS) { i -> shots[i * (shots.size - 1) / (REVIEW_STEPS - 1)] }
        }
        val shots = opening + steps
        if (shots.isEmpty()) return null
        val pngs = shots.map { Base64.getDecoder().decode(it.png) }
        val answer = ai.withImages(DeckPrompts.reviewer(plan, steps.map { it.step }, render.errors), pngs)
        return answer.response?.let(DeckPrompts::parseReview)
            .also { if (it == null) logger.warn("Presentation review unusable: ${answer.error ?: answer.response?.take(200)}") }
    }

    companion object {
        /** The document id of a presentation made from a brief: it comes from no document. */
        const val NO_DOCUMENT = ""

        /** Keeps a huge document from exceeding the model context. */
        const val MAX_DOCUMENT_LENGTH = 100_000

        private const val FAILED = "The AI could not make the presentation. Please try again."
        private const val PLAN_THINKING = 2048
        private const val WRITE_THINKING = 4096
        private const val WRITE_MAX_TOKENS = 32_000
        private const val RENDER_RETRY_DELAY_MS = 3_000L
        private const val REVIEW_STEPS = 3
    }
}

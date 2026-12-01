package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.DeckPrompts
import io.writeopia.api.documents.webpresentation.generation.DeckReview
import io.writeopia.api.documents.webpresentation.generation.PageChecks
import io.writeopia.api.documents.webpresentation.generation.PageProblem
import io.writeopia.api.documents.webpresentation.generation.PageRenderer
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.api.documents.webpresentation.generation.SlideChange
import io.writeopia.api.documents.webpresentation.generation.SlideChanges
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.connection.logger
import io.writeopia.sdk.export.DocumentToMarkdown
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.CancellationException
import java.util.Base64

/**
 * Adds a slide to a presentation the cloud AI made, or removes one. Only the AI knows how its page
 * lays out the slides (the markup, the count, the dots, the positions), so it rewrites the page;
 * the code then checks that exactly that slide changed:
 * 1. Editor: the whole page with the change made (HTML).
 * 2. Checks without the AI: the page ([PageChecks.static]), and its content block against the
 *    original ([SlideChanges.problems]: the other slides keep their ids, keys and texts, in order).
 * 3. Renderer: the slide count is one more or one less than the original's, every text shows, and
 *    the slides around the change are pictured.
 * 4. Reviewer (adding only): the new slide next to its neighbours.
 * 5. Repair: the problems go back to the AI, then 2 to 4 again, at most [maxRepairs] times.
 * The page is published at the same link only if nobody changed the presentation meanwhile.
 */
class WebPresentationSlideEditor(
    private val db: WriteopiaDbBackend,
    private val storage: WebPresentationStorage,
    private val service: WebPresentationsService,
    private val document: suspend (documentId: String, workspaceId: String) -> Document?,
    private val ai: PresentationAi,
    private val renderer: PageRenderer?,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxRepairs: Int = 2,
    private val maxAiCalls: Int = 6,
    /** After this long no repair starts: the best page so far is published. */
    private val deadlineMs: Long = 240_000,
) {
    private data class Attempt(val html: String, val problems: List<PageProblem>, val review: DeckReview?) {
        val hardProblems: List<PageProblem> get() = problems.filter { it.hard }
        val score: Int get() = review?.score ?: 5
    }

    suspend fun edit(
        workspaceId: String,
        presentationId: String,
        userId: String,
        change: SlideChange,
        onStage: suspend (String) -> Unit = {},
    ): WebPresentationGenerator.Result {
        val start = now()
        val row = db.webPresentation(presentationId, workspaceId) ?: return NOT_FOUND
        val original = storage.read(workspaceId, presentationId)?.decodeToString() ?: return NOT_FOUND
        val content = PresentationContent.extract(original)
            ?: return WebPresentationGenerator.Result.Invalid("This presentation can't be edited in the app.")
        SlideChanges.refusal(content, change)?.let { return WebPresentationGenerator.Result.Invalid(it) }

        val newId = SlideChanges.newSlideId(content)
        val markdown = document(row.documentId, workspaceId)
            ?.let { DocumentToMarkdown.parse(it.content).trim().take(MAX_DOCUMENT_LENGTH) }
            ?.takeIf { it.isNotBlank() }
        var calls = 0

        onStage(WebPresentationJobStatus.WRITING)
        // How many slides the page shows now, so the change is seen to add or remove exactly one.
        val originalCount = render(RenderRequest(html = original, steps = 0))?.count

        calls++
        var html = write(DeckPrompts.slideEditor(original, content, change, newId, markdown))
            ?: return WebPresentationGenerator.Result.Error(FAILED, "The editor answered no page")

        val attempts = mutableListOf<Attempt>()
        var repairs = 0
        while (true) {
            onStage(WebPresentationJobStatus.CHECKING)
            val review = calls < maxAiCalls
            val attempt = check(html, content, change, newId, originalCount, review)
            if (attempt.review != null) calls++
            attempts += attempt
            if (attempt.hardProblems.isEmpty() && (attempt.review == null || attempt.review.ok)) break
            if (repairs >= maxRepairs || calls >= maxAiCalls || now() - start > deadlineMs) break

            val problems = attempt.problems.map { it.text } + attempt.review?.problems.orEmpty()
            onStage(WebPresentationJobStatus.FIXING)
            calls++
            html = write(DeckPrompts.slideRepair(html, content, change, newId, problems)) ?: break
            repairs++
        }

        val best = attempts.withIndex()
            .filter { (_, attempt) -> attempt.hardProblems.isEmpty() }
            .maxWithOrNull(compareBy({ it.value.score }, { it.index }))
            ?.value
            ?: return WebPresentationGenerator.Result.Error(
                when (change) {
                    is SlideChange.Add -> "The AI could not add the slide. Please try again."
                    is SlideChange.Remove -> "The AI could not remove the slide. Please try again."
                },
                "Every page had hard problems: " + attempts.last().hardProblems.joinToString(" | ") { it.text }
            )

        onStage(WebPresentationJobStatus.PUBLISHING)
        logger.info(
            "Slides of presentation $presentationId changed (${change::class.simpleName}): ${attempts.size} page(s), " +
                "$repairs repair(s), $calls AI call(s), ${now() - start} ms"
        )
        return when (val published = service.replacePage(workspaceId, presentationId, userId, best.html, basedOn = original)) {
            is WebPresentationsService.Result.Published -> WebPresentationGenerator.Result.Published(published.presentation)
            is WebPresentationsService.Result.Invalid -> WebPresentationGenerator.Result.Invalid(published.message)
            is WebPresentationsService.Result.TooLarge -> WebPresentationGenerator.Result.Error(FAILED, published.message)
            WebPresentationsService.Result.NotFound -> NOT_FOUND
        }
    }

    private suspend fun write(prompt: String): String? {
        val answer = ai.text(prompt, json = false, thinkingBudget = WRITE_THINKING, maxOutputTokens = WRITE_MAX_TOKENS)
        return answer.response?.let(DeckPrompts::extractHtml)
            .also { if (it == null) logger.warn("Changed presentation page unusable: ${answer.error ?: answer.response?.take(200)}") }
    }

    private suspend fun check(
        html: String,
        original: WebPresentationContentApi,
        change: SlideChange,
        newId: String,
        originalCount: Int?,
        mayReview: Boolean,
    ): Attempt {
        val problems = PageChecks.static(html).toMutableList()
        val edited = PresentationContent.extract(html)
        if (edited != null) {
            problems += SlideChanges.problems(original, change, newId, edited).map { PageProblem(it, hard = true) }
        }
        if (problems.any { it.hard } || renderer == null || edited == null) return Attempt(html, problems, review = null)

        // The slide before the change, the changed place, and the slide after it.
        val position = edited.slides.indexOfFirst { it.id == newId }.takeIf { change is SlideChange.Add && it >= 0 }
            ?: SlideChanges.position(original, change).coerceAtMost(edited.slides.size - 1)
        val from = (position - 1).coerceAtLeast(0)
        val render = render(RenderRequest(html = html, steps = 3, from = from))
            ?: return Attempt(html, problems, review = null).also {
                logger.error("The renderer failed; the changed page is published without being rendered")
            }
        problems += PageChecks.rendered(render, edited)

        val expectedCount = originalCount?.let { if (change is SlideChange.Add) it + 1 else it - 1 }
        if (expectedCount != null && render.count != null && render.count != expectedCount) {
            problems += PageProblem(
                "window.writeopiaDeck.count is ${render.count}; with the change it must be $expectedCount (it was $originalCount).",
                hard = true
            )
        }

        val review = if (change is SlideChange.Add && mayReview && problems.none { it.hard }) {
            review(change, render, position)
        } else {
            null
        }
        return Attempt(html, problems, review)
    }

    private suspend fun render(request: RenderRequest): RenderResponse? {
        val renderer = renderer ?: return null
        return try {
            renderer.render(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("The renderer failed: ${e.message}")
            null
        }
    }

    /** The reviewer's verdict on the new slide (shown first) and its neighbours. */
    private suspend fun review(change: SlideChange.Add, render: RenderResponse, position: Int): DeckReview? {
        val steps = render.shots.filter { it.step >= 0 }
        val slide = steps.firstOrNull { it.step == position } ?: return null
        val shots = listOf(slide) + steps.filter { it.step != position }
        val pngs = shots.map { Base64.getDecoder().decode(it.png) }
        val answer = ai.withImages(DeckPrompts.slideReviewer(change, shots.size - 1, render.errors), pngs)
        return answer.response?.let(DeckPrompts::parseReview)
            .also { if (it == null) logger.warn("Slide review unusable: ${answer.error ?: answer.response?.take(200)}") }
    }

    companion object {
        /** The document is only context here: a long one is cut. */
        const val MAX_DOCUMENT_LENGTH = 30_000

        private const val FAILED = "The AI could not change the presentation. Please try again."
        private const val WRITE_THINKING = 2048
        private const val WRITE_MAX_TOKENS = 32_000

        private val NOT_FOUND = WebPresentationGenerator.Result.NotFound("The presentation is no longer published.")
    }
}

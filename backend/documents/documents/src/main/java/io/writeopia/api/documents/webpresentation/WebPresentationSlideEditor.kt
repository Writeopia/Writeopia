package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.DeckPrompts
import io.writeopia.api.documents.webpresentation.generation.DeckReview
import io.writeopia.api.documents.webpresentation.generation.PageChecks
import io.writeopia.api.documents.webpresentation.generation.PageProblem
import io.writeopia.api.documents.webpresentation.generation.PageRenderer
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.api.documents.webpresentation.generation.PlannedSlide
import io.writeopia.api.documents.webpresentation.generation.SlidePlan
import io.writeopia.api.documents.webpresentation.generation.SlideChanges
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.connection.logger
import io.writeopia.sdk.export.DocumentToMarkdown
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.request.EditedSlideApi
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.CancellationException
import java.util.Base64

/**
 * Makes the changes of the edit screen sent with "Update": slides added (each with how it should
 * look), slides removed, and texts changed. The texts go into the page without the AI (its content
 * block); only the AI knows how the page lays out its slides (the markup, the count, the dots, the
 * positions), so it rewrites the page for the slides, all changes at once; the code then checks
 * that the page has exactly the planned slides:
 * 1. Editor: the whole page with the slides changed (HTML).
 * 2. Checks without the AI: the page ([PageChecks.static]), and its content block against the plan
 *    ([SlideChanges.problems]: the kept slides keep their ids, keys and texts, in order).
 * 3. Renderer: the slide count is the original's plus the new minus the removed, every text shows,
 *    and the slides around the changes are pictured.
 * 4. Reviewer (when slides were added): the new slides next to one that was there.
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

    /** [requested]: the slides as the person left them (see `EditWebPresentationSlidesRequest`). */
    suspend fun edit(
        workspaceId: String,
        presentationId: String,
        userId: String,
        requested: List<EditedSlideApi>,
        onStage: suspend (String) -> Unit = {},
    ): WebPresentationGenerator.Result {
        val start = now()
        val row = db.webPresentation(presentationId, workspaceId) ?: return NOT_FOUND
        val original = storage.read(workspaceId, presentationId)?.decodeToString() ?: return NOT_FOUND
        val originalContent = PresentationContent.extract(original)
            ?: return WebPresentationGenerator.Result.Invalid("This presentation can't be edited in the app.")
        val plan = when (val planned = SlideChanges.plan(originalContent, requested)) {
            is SlideChanges.Planned.Ok -> planned.plan
            is SlideChanges.Planned.Refused -> return WebPresentationGenerator.Result.Invalid(planned.message)
        }
        // The texts first, without the AI: it then works on the page as the person wants it.
        val content = plan.withTexts(originalContent)
        val base = PresentationContent.replace(original, content)

        val markdown = document(row.documentId, workspaceId)
            ?.let { DocumentToMarkdown.parse(it.content).trim().take(MAX_DOCUMENT_LENGTH) }
            ?.takeIf { it.isNotBlank() }
        var calls = 0

        onStage(WebPresentationJobStatus.WRITING)
        // How many slides the page shows now, so the change is seen to add and remove exactly those.
        val expectedCount = render(RenderRequest(html = original, steps = 0))?.count
            ?.let { it - plan.removed.size + plan.added.size }

        calls++
        var html = write(DeckPrompts.slideEditor(base, content, plan, markdown))
            ?: return WebPresentationGenerator.Result.Error(FAILED, "The editor answered no page")

        val attempts = mutableListOf<Attempt>()
        var repairs = 0
        while (true) {
            onStage(WebPresentationJobStatus.CHECKING)
            val attempt = check(html, originalContent, plan, expectedCount, mayReview = calls < maxAiCalls)
            if (attempt.review != null) calls++
            attempts += attempt
            if (attempt.hardProblems.isEmpty() && (attempt.review == null || attempt.review.ok)) break
            if (repairs >= maxRepairs || calls >= maxAiCalls || now() - start > deadlineMs) break

            val problems = attempt.problems.map { it.text } + attempt.review?.problems.orEmpty()
            onStage(WebPresentationJobStatus.FIXING)
            calls++
            html = write(DeckPrompts.slideRepair(html, content, plan, problems)) ?: break
            repairs++
        }

        val best = attempts.withIndex()
            .filter { (_, attempt) -> attempt.hardProblems.isEmpty() }
            .maxWithOrNull(compareBy({ it.value.score }, { it.index }))
            ?.value
            ?: return WebPresentationGenerator.Result.Error(
                "The AI could not change the slides. Please try again.",
                "Every page had hard problems: " + attempts.last().hardProblems.joinToString(" | ") { it.text }
            )

        onStage(WebPresentationJobStatus.PUBLISHING)
        logger.info(
            "Slides of presentation $presentationId changed (+${plan.added.size} -${plan.removed.size}): " +
                "${attempts.size} page(s), $repairs repair(s), $calls AI call(s), ${now() - start} ms"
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
        plan: SlidePlan,
        expectedCount: Int?,
        mayReview: Boolean,
    ): Attempt {
        val problems = PageChecks.static(html).toMutableList()
        val edited = PresentationContent.extract(html)
        if (edited != null) {
            problems += SlideChanges.problems(plan, edited).map { PageProblem(it, hard = true) }
        }
        if (problems.any { it.hard } || renderer == null || edited == null) return Attempt(html, problems, review = null)

        // From the slide before the first change, as many slides as the renderer pictures.
        val from = ((plan.changedPositions(original).minOrNull() ?: 0) - 1).coerceAtLeast(0)
        val render = render(RenderRequest(html = html, steps = RenderRequest.MAX_STEPS, from = from))
            ?: return Attempt(html, problems, review = null).also {
                logger.error("The renderer failed; the changed page is published without being rendered")
            }
        problems += PageChecks.rendered(render, edited)

        if (expectedCount != null && render.count != null && render.count != expectedCount) {
            problems += PageProblem(
                "window.writeopiaDeck.count is ${render.count}; with the changes it must be $expectedCount " +
                    "(the number of slides of the content block).",
                hard = true
            )
        }

        val review = if (plan.added.isNotEmpty() && mayReview && problems.none { it.hard }) review(plan, render) else null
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

    /** The reviewer's verdict on the new slides pictured (at most [MAX_REVIEWED]) and one slide that was there. */
    private suspend fun review(plan: SlidePlan, render: RenderResponse): DeckReview? {
        val shots = render.shots.filter { it.step >= 0 }.associateBy { it.step }
        val newPositions = plan.slides.withIndex().filter { it.value is PlannedSlide.New }
        val pictured = newPositions.filter { it.index in shots }.take(MAX_REVIEWED)
        if (pictured.isEmpty()) return null
        val kept = plan.slides.withIndex().firstOrNull { it.value is PlannedSlide.Kept && it.index in shots }
        val pngs = (pictured.map { shots.getValue(it.index) } + listOfNotNull(kept?.let { shots.getValue(it.index) }))
            .map { Base64.getDecoder().decode(it.png) }
        val prompt = DeckPrompts.slideReviewer(pictured.map { it.value as PlannedSlide.New }, if (kept != null) 1 else 0, render.errors)
        val answer = ai.withImages(prompt, pngs)
        return answer.response?.let(DeckPrompts::parseReview)
            .also { if (it == null) logger.warn("Slide review unusable: ${answer.error ?: answer.response?.take(200)}") }
    }

    companion object {
        /** The document is only context here: a long one is cut. */
        const val MAX_DOCUMENT_LENGTH = 30_000

        private const val FAILED = "The AI could not change the presentation. Please try again."
        private const val WRITE_THINKING = 2048
        private const val WRITE_MAX_TOKENS = 32_000
        private const val MAX_REVIEWED = 3

        private val NOT_FOUND = WebPresentationGenerator.Result.NotFound("The presentation is no longer published.")
    }
}

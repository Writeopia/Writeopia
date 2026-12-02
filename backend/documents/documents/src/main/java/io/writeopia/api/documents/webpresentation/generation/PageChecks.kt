package io.writeopia.api.documents.webpresentation.generation

import io.writeopia.api.documents.webpresentation.WebPresentationsService
import io.writeopia.backend.models.render.RenderResponse
import java.net.URI

/**
 * A problem found in a page. A [hard] one makes the page unfit to publish; a soft one is worth
 * fixing but the page still works. [text] is written for the AI that repairs the page.
 */
data class PageProblem(val text: String, val hard: Boolean)

/** The checks that need no AI: what the page holds, then what the headless browser saw. */
object PageChecks {

    /** Script hosts the renderer lets through, and so the only ones a page may load scripts from. */
    val SCRIPT_HOSTS = setOf("cdn.jsdelivr.net", "unpkg.com", "cdnjs.cloudflare.com")

    private val STYLE_HOSTS = SCRIPT_HOSTS + setOf("fonts.googleapis.com", "fonts.gstatic.com")

    private val OPTIONS = setOf(RegexOption.IGNORE_CASE)

    private val SENDS_DATA = Regex("\\bfetch\\s*\\(|XMLHttpRequest|sendBeacon|new\\s+WebSocket|new\\s+EventSource", OPTIONS)

    private val SCRIPT_SRC = Regex("<script\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", OPTIONS)

    /** The code of a page: what is inside its script elements and its event attributes. */
    private val SCRIPT_BODY = Regex("<script\\b[^>]*>(.*?)</script\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private val EVENT_ATTRIBUTE = Regex("\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*')", OPTIONS)

    private val STYLESHEET = Regex("<link\\b[^>]*\\bhref\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>", OPTIONS)

    /** What can be told from the HTML itself. */
    fun static(html: String): List<PageProblem> {
        val problems = mutableListOf<PageProblem>()
        val size = html.toByteArray(Charsets.UTF_8).size
        if (size > WebPresentationsService.MAX_HTML_BYTES) {
            problems += PageProblem("The page has $size bytes; it must stay under ${WebPresentationsService.MAX_HTML_BYTES}.", hard = true)
        }
        if (!html.contains("<html", ignoreCase = true) || !html.contains("</html>", ignoreCase = true)) {
            problems += PageProblem("The answer is not a complete HTML page.", hard = true)
        }
        if (!html.contains("writeopiaDeck")) {
            problems += PageProblem("window.writeopiaDeck is missing: expose { count, current, go } as the rules say.", hard = true)
        }
        // Only in code: a slide may well talk about fetch() or WebSockets. The content block is a
        // script element too, but it holds the texts of the slides (JSON, never run).
        val withoutTexts = PresentationContent.withoutFirstBlock(html)
        val code = SCRIPT_BODY.findAll(withoutTexts).joinToString("\n") { it.groupValues[1] } + "\n" +
            EVENT_ATTRIBUTE.findAll(withoutTexts).joinToString("\n") { it.groupValues[1] }
        SENDS_DATA.find(code)?.let { match ->
            problems += PageProblem("The page loads or sends data (${match.value.trim()}); remove it.", hard = true)
        }
        if (Regex("<form\\b", OPTIONS).containsMatchIn(html)) {
            problems += PageProblem("The page has a form; remove it.", hard = true)
        }
        SCRIPT_SRC.findAll(html).map { it.groupValues[1] }.filterNot { allowed(it, SCRIPT_HOSTS) }.toList().takeIf { it.isNotEmpty() }?.let { sources ->
            problems += PageProblem(
                "Scripts from addresses that aren't allowed: ${sources.joinToString()}. Put the code inside the page or use cdn.jsdelivr.net, unpkg.com or cdnjs.cloudflare.com.",
                hard = true
            )
        }
        problems += contentProblems(html)
        STYLESHEET.findAll(html)
            .filter { it.value.contains("stylesheet", ignoreCase = true) }
            .map { it.groupValues[1] }
            .filterNot { allowed(it, STYLE_HOSTS) }
            .toList()
            .takeIf { it.isNotEmpty() }
            ?.let { sources ->
                problems += PageProblem("Stylesheets from addresses that aren't allowed: ${sources.joinToString()}. Put the CSS inside the page.", hard = false)
            }
        return problems
    }

    /**
     * The texts must live only in the content block ([PresentationContent]), so they can be edited
     * without touching the page: the block is there and valid, every key is drawn by an element,
     * every marked element has a key, and no longer text is written in the page itself.
     */
    private fun contentProblems(html: String): List<PageProblem> {
        if (!PresentationContent.hasBlock(html)) {
            return listOf(PageProblem("The content block (script id=\"${PresentationContent.BLOCK_ID}\") is missing: every text must live in it.", hard = true))
        }
        val content = PresentationContent.extract(html)
            ?: return listOf(PageProblem("The content block is not valid JSON of the form {\"slides\":[{\"id\",\"fields\":[{\"key\",\"text\"}]}]}.", hard = true))

        val problems = PresentationContent.problems(content).map { PageProblem("Content block: $it", hard = true) }.toMutableList()
        val keys = PresentationContent.keys(content)
        val bound = PresentationContent.boundKeys(html)
        (keys - bound).takeIf { it.isNotEmpty() }?.let { unused ->
            problems += PageProblem("These texts are in the content block but no element shows them (data-wr): ${unused.take(10).joinToString()}.", hard = true)
        }
        (bound - keys).takeIf { it.isNotEmpty() }?.let { unknown ->
            problems += PageProblem("These data-wr keys are not in the content block: ${unknown.take(10).joinToString()}.", hard = true)
        }
        if (html.indexOf("writeopiaText") < 0 || !html.contains("data-wr")) {
            problems += PageProblem("The binding script that draws the content block into the data-wr elements is missing.", hard = true)
        }
        // A text written in the page too wouldn't change when the person edits it.
        val page = PresentationContent.withoutBlock(html).replace(TITLE_ELEMENT, "")
        content.slides.flatMap { slide -> slide.fields.map { "${slide.id}.${it.key}" to it.text.trim() } }
            .filter { (_, text) -> text.length >= HARD_CODED_MIN_LENGTH && page.contains(text) }
            .takeIf { it.isNotEmpty() }
            ?.let { copies ->
                problems += PageProblem(
                    "These texts are also written in the page itself, so editing them wouldn't change what shows: " +
                        "${copies.take(5).joinToString { it.first }}. Leave the elements empty with data-wr.",
                    hard = true
                )
            }
        return problems
    }

    /** What the headless browser saw, and whether each marked element shows the text of [content]. */
    fun rendered(render: RenderResponse, content: io.writeopia.sdk.serialization.data.WebPresentationContentApi? = null): List<PageProblem> {
        val problems = mutableListOf<PageProblem>()
        if (content != null && render.boundTexts.isNotEmpty()) {
            val expected = content.slides.flatMap { slide -> slide.fields.map { "${slide.id}.${it.key}" to it.text } }.toMap()
            val wrong = expected.filter { (key, text) -> render.boundTexts[key]?.let(::normalize) != normalize(text) }.keys
            if (wrong.isNotEmpty()) {
                problems += PageProblem(
                    "After loading, these elements don't show their text from the content block: ${wrong.take(8).joinToString()}. " +
                        "The binding script must fill every data-wr element, and nothing may overwrite it.",
                    hard = true
                )
            }
        }
        if (render.timedOut) {
            problems += PageProblem("The page took too long to load or froze the browser.", hard = true)
        }
        // A file that couldn't load says so in the console; the blocked list covers it.
        val scriptErrors = render.errors.filterNot { it.startsWith("Failed to load resource", ignoreCase = true) }
        if (scriptErrors.isNotEmpty()) {
            problems += PageProblem("Script errors in the browser: ${scriptErrors.take(5).joinToString(" | ")}", hard = true)
        }
        if (render.blockedRequests.isNotEmpty()) {
            problems += PageProblem(
                "The page asked for addresses that aren't allowed (they won't load): ${render.blockedRequests.take(5).joinToString()}.",
                hard = false
            )
        }
        if (!render.contract) {
            problems += PageProblem(
                "window.writeopiaDeck wasn't found after the page loaded, or its count isn't above 0, or go isn't a function.",
                hard = true
            )
        }
        val opening = render.shots.firstOrNull { it.step < 0 }
        if (opening != null && !opening.visible) {
            problems += PageProblem("The opening view is blank.", hard = true)
        }
        val steps = render.shots.filter { it.step >= 0 }
        steps.filterNot { it.visible }.takeIf { it.isNotEmpty() }?.let { blank ->
            problems += PageProblem("go(${blank.joinToString { it.step.toString() }}) shows a blank screen.", hard = true)
        }
        // go(0) may show what the opening view already showed; every later move must change the screen.
        steps.filter { it.step > 0 && !it.changed }.takeIf { it.isNotEmpty() }?.let { still ->
            problems += PageProblem(
                "go(${still.joinToString { it.step.toString() }}) changed nothing on screen: each item must show when it is gone to.",
                hard = true
            )
        }
        return problems
    }

    private const val HARD_CODED_MIN_LENGTH = 16

    private val TITLE_ELEMENT = Regex("<title\\b[^>]*>.*?</title\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun normalize(text: String) = text.replace(Regex("\\s+"), " ").trim()

    private fun allowed(address: String, hosts: Set<String>): Boolean {
        if (address.startsWith("data:") || address.startsWith("blob:")) return true
        val uri = runCatching { URI(address) }.getOrNull() ?: return false
        // Relative addresses have nothing to point at once the page is published alone.
        if (uri.scheme == null) return false
        return uri.scheme == "https" && uri.host?.lowercase() in hosts
    }
}

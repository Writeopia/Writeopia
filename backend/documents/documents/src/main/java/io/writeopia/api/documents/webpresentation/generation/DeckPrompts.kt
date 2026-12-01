package io.writeopia.api.documents.webpresentation.generation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the planner decides before any HTML is written: whether the document is a brief (it says
 * what presentation it wants) or content to present, and the shape of the page.
 */
@Serializable
data class DeckPlan(
    val kind: String = KIND_CONTENT,
    val title: String = "",
    val language: String = "en",
    val concept: String = "",
    val layout: String = "",
    val navigation: String = "",
    val style: String = "",
    val items: List<DeckItem> = emptyList(),
) {
    val isBrief: Boolean get() = kind == KIND_BRIEF

    companion object {
        const val KIND_BRIEF = "brief"
        const val KIND_CONTENT = "content"
    }
}

@Serializable
data class DeckItem(
    val heading: String = "",
    val body: List<String> = emptyList(),
)

/** The reviewer's verdict on the screenshots of a page. */
@Serializable
data class DeckReview(
    val ok: Boolean = false,
    val score: Int = 0,
    val problems: List<String> = emptyList(),
)

/**
 * The prompts of the pipeline (planner, writer, repair, reviewer) and the reading of their answers.
 * Each AI call has one job and a fixed answer format; [WebPresentationGenerator] decides what
 * happens next.
 */
object DeckPrompts {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val prettyJson = Json { prettyPrint = true }

    const val MIN_ITEMS = 2
    const val MAX_ITEMS = 20

    fun planner(title: String, markdown: String): String =
        """
        |You plan a presentation that will be built as ONE interactive web page, from the Writeopia document below (titled "${title.quoted()}").
        |
        |First decide what the document is:
        |- "brief": the document describes the presentation it wants: its format, look, layout, behaviour or interactions (for example cards, a camera moving between them, animations, buttons, a theme). The page must then do what it asks. Where it says the content doesn't matter or leaves it open, write short, plausible content on its subject.
        |- "content": the document is notes, an article, a plan, a report… to present. Present it: a title item, one idea per item, a closing item (summary or next steps). Use only what the document says: no invented figures, quotes or claims; only the https images it already has.
        |Most documents are "content". Choose "brief" only when the document asks for a kind of presentation.
        |
        |Answer with JSON only, in this form:
        |{"kind": "brief" or "content", "title": "the presentation title", "language": "the language of the document, as a code like en or pt", "concept": "one or two sentences: what the page is and how it feels", "layout": "how the items are arranged on screen, and what the opening view shows", "navigation": "how the person moves between items, and what animates", "style": "colours, type and mood", "items": [{"heading": "…", "body": ["a short line", "…"]}]}
        |
        |Between 4 and 15 items, in order: they are the steps the person moves through (slides, cards, scenes…). Keep each body to at most 5 short lines. Write all text in the language of the document.
        |
        |The document:
        |```
        |$markdown
        |```
        """.trimMargin()

    /** The rules every page must follow, whatever the plan says. */
    fun rules(plan: DeckPlan): String =
        """
        |1. One file: all CSS and JavaScript inside it. Fonts only from Google Fonts. Other external files only: scripts from cdn.jsdelivr.net, unpkg.com or cdnjs.cloudflare.com, and the https images of the document. No fetch, XMLHttpRequest, WebSocket, EventSource, sendBeacon, forms, analytics or anything else that loads or sends data.
        |2. Expose the navigation, for automatic checks, exactly like this:
        |   window.writeopiaDeck = { count: <number of items>, current: () => <index shown>, go: (i) => { /* show item i with the same animation as the buttons */ } };
        |   Items are numbered from 0 in the order of the plan. The Next/Previous buttons and the keys must go through go().
        |3. Visible Next and Previous buttons, plus the arrow keys and the space bar. It must work at any window size, from a phone to a large screen, without scrolling: scale the content to fit the window.
        |4. Readable: body text at least 20px on a 1280x720 window, strong contrast, nothing cut off, overlapping or outside the window.
        |5. Write the text in the language "${plan.language.quoted()}".
        |6. It must run without errors in a recent Chromium.
        |7. Every visible text of the presentation (titles, lines, labels of the items; not the Next/Previous buttons) lives ONLY in one JSON block, so the person can edit the texts later without touching the design. Put this block in the <head>:
        |   <script type="application/json" id="${PresentationContent.BLOCK_ID}">{"slides":[{"id":"s1","fields":[{"key":"title","text":"…"},{"key":"point1","text":"…"}]},{"id":"s2","fields":[…]}]}</script>
        |   One slide per item of the plan, in order, ids s1, s2, s3…; field keys are short names (title, subtitle, point1, point2, quote…), unique within a slide. In the JSON, write < as \u003c.
        |   Right after it, copy this script exactly:
        |${PresentationContent.BINDING_SCRIPT.prependIndent("   ")}
        |   Then every element that shows one of these texts is written EMPTY in the HTML and marked with its key, like <h2 data-wr="s1.title"></h2> or <li data-wr="s2.point1"></li>: the script fills it. Every key of the block is used by at least one element. Never write the texts anywhere else in the page (not in the HTML, not in other scripts, not in CSS content). A script that builds elements reads the texts from window.writeopiaText["s1.title"].
        """.trimMargin()

    fun writer(plan: DeckPlan, markdown: String): String =
        """
        |You write one complete, self-contained HTML page: an interactive presentation built from the plan below. Make it look designed, not like a default template.
        |
        |Follow the plan: its layout, opening view, navigation and style.${if (plan.isBrief) BRIEF_NOTE else ""}
        |
        |Technical rules (all required):
        |${rules(plan)}
        |
        |Answer with the HTML only, from <!doctype html> to </html>. No Markdown fences, no explanations.
        |
        |The plan:
        |${prettyJson.encodeToString(DeckPlan.serializer(), plan)}
        |
        |The document, for reference:
        |```
        |$markdown
        |```
        """.trimMargin()

    fun repair(plan: DeckPlan, html: String, problems: List<String>): String =
        """
        |The presentation page below was checked in a headless browser and has these problems:
        |${problems.joinToString("\n") { "- $it" }}
        |
        |Fix all of them and keep everything that already works. The rules still apply:
        |${rules(plan)}
        |
        |Answer with the whole corrected HTML only, from <!doctype html> to </html>. No Markdown fences, no explanations.
        |
        |The plan:
        |${prettyJson.encodeToString(DeckPlan.serializer(), plan)}
        |
        |The page:
        |$html
        """.trimMargin()

    /** [steps]: the items shown in the pictures after the opening view, in order. */
    fun reviewer(plan: DeckPlan, steps: List<Int>, errors: List<String>): String =
        """
        |You check a web presentation made from the plan below. The pictures are screenshots of it in a 1280x720 window: the first is the opening view${if (steps.isEmpty()) "" else ", then the views after moving to items ${steps.joinToString(", ")} (numbered from 0)"}.
        |
        |Script errors seen: ${if (errors.isEmpty()) "none" else errors.joinToString("; ")}
        |
        |Judge only what the pictures can show (they can't show motion):
        |- Does it follow the plan: the layout, the opening view, the item shown after each move?
        |- Is all text readable: size, contrast, nothing cut off, overlapping or outside the window?
        |- Does it look finished and designed?
        |
        |Answer with JSON only: {"ok": true or false, "score": 0 to 10, "problems": ["a specific problem and how to fix it", "…"]}
        |ok is false only for problems a viewer would notice. At most 6 problems.
        |
        |The plan:
        |${prettyJson.encodeToString(DeckPlan.serializer(), plan)}
        """.trimMargin()

    /** The plan in [answer], or null when it isn't one (no JSON, too few items). */
    fun parsePlan(answer: String): DeckPlan? {
        val plan = decode(answer, DeckPlan.serializer()) ?: return null
        val items = plan.items.filter { it.heading.isNotBlank() || it.body.isNotEmpty() }
        if (items.size < MIN_ITEMS) return null
        return plan.copy(
            kind = if (plan.kind == DeckPlan.KIND_BRIEF) DeckPlan.KIND_BRIEF else DeckPlan.KIND_CONTENT,
            items = items.take(MAX_ITEMS),
            language = plan.language.ifBlank { "en" },
        )
    }

    fun parseReview(answer: String): DeckReview? =
        decode(answer, DeckReview.serializer())?.let { review ->
            review.copy(score = review.score.coerceIn(0, 10), problems = review.problems.filter { it.isNotBlank() }.take(6))
        }

    /** The page in [answer]: from `<!doctype` (or `<html`) to the last `</html>`; null when there is none. */
    fun extractHtml(answer: String): String? {
        val start = answer.indexOf("<!doctype", ignoreCase = true).takeIf { it >= 0 }
            ?: answer.indexOf("<html", ignoreCase = true).takeIf { it >= 0 }
            ?: return null
        val end = answer.lastIndexOf("</html>", ignoreCase = true).takeIf { it > start } ?: return null
        return answer.substring(start, end + "</html>".length)
    }

    private fun <T> decode(answer: String, serializer: kotlinx.serialization.KSerializer<T>): T? {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            json.decodeFromString(serializer, answer.substring(start, end + 1))
        } catch (e: Exception) {
            null
        }
    }

    private fun String.quoted() = replace("\"", "'")

    private const val BRIEF_NOTE =
        " The person described in the document what they want from this presentation: their requests win over everything else here, except the technical rules."
}

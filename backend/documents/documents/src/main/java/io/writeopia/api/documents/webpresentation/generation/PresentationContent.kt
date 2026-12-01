package io.writeopia.api.documents.webpresentation.generation

import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import kotlinx.serialization.json.Json

/**
 * The texts of a presentation page, kept apart from its design so they can be edited without the
 * AI: the page holds them as JSON in `<script type="application/json" id="writeopia-content">`
 * and draws each into the elements marked `data-wr="<slide id>.<field key>"` (with [BINDING_SCRIPT]).
 * Editing replaces the block and nothing else.
 */
object PresentationContent {

    const val BLOCK_ID = "writeopia-content"

    const val MAX_FIELD_LENGTH = 2_000
    const val MAX_TOTAL_LENGTH = 200_000
    const val MAX_SLIDES = 40
    const val MAX_FIELDS_PER_SLIDE = 20

    /**
     * Draws the texts of the block into the marked elements when the page loads; the writer puts
     * it right after the block, before any other script. `window.writeopiaText` keeps the texts by
     * key, for a page that builds elements from script.
     */
    val BINDING_SCRIPT = """
        <script>
        (function () {
          var content = JSON.parse(document.getElementById('$BLOCK_ID').textContent);
          var texts = {};
          content.slides.forEach(function (slide) {
            slide.fields.forEach(function (field) { texts[slide.id + '.' + field.key] = field.text; });
          });
          window.writeopiaText = texts;
          function draw() {
            document.querySelectorAll('[data-wr]').forEach(function (element) {
              var text = texts[element.getAttribute('data-wr')];
              if (text !== undefined) element.textContent = text;
            });
          }
          draw();
          document.addEventListener('DOMContentLoaded', draw);
        })();
        </script>
    """.trimIndent()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    private val BLOCK = Regex(
        "(<script\\b[^>]*\\bid\\s*=\\s*[\"']$BLOCK_ID[\"'][^>]*>)(.*?)(</script\\s*>)",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val BOUND = Regex("\\bdata-wr\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private val NAME = Regex("[A-Za-z0-9_-]{1,40}")

    /** Whether [html] has a content block at all (pages of Claude Code don't). */
    fun hasBlock(html: String): Boolean = BLOCK.containsMatchIn(html)

    /** The content of [html]; null when it has no block or the block isn't valid JSON of it. */
    fun extract(html: String): WebPresentationContentApi? {
        val raw = BLOCK.find(html)?.groupValues?.get(2)?.trim() ?: return null
        return try {
            json.decodeFromString(WebPresentationContentApi.serializer(), raw)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * [content] as JSON that is safe inside a script element: every `<` is written `\u003c`, so
     * no text can close the element (`</script>`) or open a comment.
     */
    fun encode(content: WebPresentationContentApi): String =
        json.encodeToString(WebPresentationContentApi.serializer(), content).replace("<", "\\u003c")

    /** [html] with its block holding [content]; everything else stays byte for byte. */
    fun replace(html: String, content: WebPresentationContentApi): String {
        val match = BLOCK.find(html) ?: throw IllegalArgumentException("The page has no content block")
        val (open, _, close) = match.destructured
        return html.substring(0, match.range.first) + open + encode(content) + close + html.substring(match.range.last + 1)
    }

    /** What is wrong with [content] itself; empty when it is fine. */
    fun problems(content: WebPresentationContentApi): List<String> {
        val problems = mutableListOf<String>()
        if (content.slides.isEmpty()) problems += "The content has no slides."
        if (content.slides.size > MAX_SLIDES) problems += "The content has more than $MAX_SLIDES slides."
        val ids = content.slides.map { it.id }
        if (ids.any { !NAME.matches(it) }) problems += "Slide ids must be letters, digits, - or _ (like s1)."
        if (ids.toSet().size != ids.size) problems += "Two slides have the same id."
        content.slides.forEach { slide ->
            val keys = slide.fields.map { it.key }
            if (keys.isEmpty()) problems += "The slide ${slide.id} has no texts."
            if (keys.size > MAX_FIELDS_PER_SLIDE) problems += "The slide ${slide.id} has more than $MAX_FIELDS_PER_SLIDE texts."
            if (keys.any { !NAME.matches(it) }) problems += "The keys of ${slide.id} must be letters, digits, - or _ (like title)."
            if (keys.toSet().size != keys.size) problems += "The slide ${slide.id} has two texts with the same key."
            slide.fields.firstOrNull { it.text.length > MAX_FIELD_LENGTH }?.let { field ->
                problems += "The text ${slide.id}.${field.key} is longer than $MAX_FIELD_LENGTH characters."
            }
        }
        if (content.slides.sumOf { slide -> slide.fields.sumOf { it.text.length } } > MAX_TOTAL_LENGTH) {
            problems += "The texts are longer than $MAX_TOTAL_LENGTH characters in all."
        }
        return problems
    }

    /** Whether [edited] has the slides and keys of [original], in the same order (texts aside). */
    fun sameStructure(original: WebPresentationContentApi, edited: WebPresentationContentApi): Boolean =
        original.slides.map { slide -> slide.id to slide.fields.map { it.key } } ==
            edited.slides.map { slide -> slide.id to slide.fields.map { it.key } }

    /** Every `<slide id>.<field key>` of [content]. */
    fun keys(content: WebPresentationContentApi): Set<String> =
        content.slides.flatMap { slide -> slide.fields.map { "${slide.id}.${it.key}" } }.toSet()

    /** The keys the elements of [html] are marked with. */
    fun boundKeys(html: String): Set<String> = BOUND.findAll(html).map { it.groupValues[1].trim() }.toSet()

    /**
     * [html] without the one content block [extract] reads (the first), to look for code outside
     * the texts: a second element with the same id is kept, so it is checked like any script.
     */
    fun withoutFirstBlock(html: String): String = BLOCK.find(html)?.let { html.removeRange(it.range) } ?: html

    /** [html] without its content block, to look for texts written in the page itself. */
    fun withoutBlock(html: String): String = BLOCK.replace(html, "")
}

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.DeckPrompts
import io.writeopia.api.documents.webpresentation.generation.PageChecks
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageChecksTest {

    private val block =
        "<script type=\"application/json\" id=\"writeopia-content\">" +
            "{\"slides\":[{\"id\":\"s1\",\"fields\":[{\"key\":\"title\",\"text\":\"How to start a club today\"}]}]}</script>" +
            PresentationContent.BINDING_SCRIPT

    private fun page(body: String, head: String = "", content: String = block, bound: String = "<h2 data-wr=\"s1.title\"></h2>") =
        "<!doctype html><html><head>$content$head</head><body>$bound$body" +
            "<script>window.writeopiaDeck = {count: 2, current: () => 0, go: () => {}};</script></body></html>"

    @Test
    fun `a self-contained page with fonts and a CDN script passes`() {
        val html = page(
            body = "<script src=\"https://cdn.jsdelivr.net/npm/gsap@3/dist/gsap.min.js\"></script><img src=\"https://images.example.com/a.png\">",
            head = "<link rel=\"stylesheet\" href=\"https://fonts.googleapis.com/css2?family=Anton\">"
        )

        assertEquals(emptyList(), PageChecks.static(html))
    }

    @Test
    fun `what sends data, forms, scripts from elsewhere and a missing contract are hard problems`() {
        val problems = PageChecks.static(
            "<!doctype html><html><body><form></form><script src=\"https://evil.example/x.js\"></script>" +
                "<script>fetch('https://x.io')</script></body></html>"
        )

        // And the content block is missing.
        assertEquals(5, problems.size)
        assertTrue(problems.all { it.hard })
        assertTrue(problems.any { it.text.contains("writeopiaDeck") })
        assertTrue(problems.any { it.text.contains("evil.example") })
    }

    @Test
    fun `a slide that talks about fetch or WebSockets is fine, code that uses them isn't`() {
        val talk = page("<h2>Using fetch() and new WebSocket() in JavaScript</h2><pre>fetch('/api/items')</pre>")
        assertEquals(emptyList(), PageChecks.static(talk))

        val handler = PageChecks.static(page("<button onclick=\"navigator.sendBeacon('https://x.io')\">Go</button>"))
        assertTrue(handler.single().hard)
    }

    @Test
    fun `a text of the content block that talks about fetch or WebSockets is fine`() {
        val content = "<script type=\"application/json\" id=\"writeopia-content\">" +
            "{\"slides\":[{\"id\":\"s1\",\"fields\":[{\"key\":\"title\",\"text\":\"Call fetch() or new WebSocket()\"}]}]}</script>" +
            PresentationContent.BINDING_SCRIPT

        assertEquals(emptyList(), PageChecks.static(page("", content = content)))
    }

    @Test
    fun `hosts are compared without case`() {
        assertEquals(emptyList(), PageChecks.static(page("<script src=\"https://CDN.jsdelivr.net/npm/a.js\"></script>")))
    }

    @Test
    fun `the texts must live only in the content block, each drawn by an element`() {
        assertTrue(PageChecks.static(page("", content = "")).any { it.hard && it.text.contains("content block") })
        assertTrue(PageChecks.static(page("", bound = "")).any { it.hard && it.text.contains("no element shows them") })
        assertTrue(PageChecks.static(page("<p data-wr=\"s9.extra\"></p>")).any { it.hard && it.text.contains("s9.extra") })
        // Written in the page too: editing it wouldn't change what shows.
        assertTrue(PageChecks.static(page("<p>How to start a club today</p>")).any { it.hard && it.text.contains("s1.title") })
        // The <title> of the page may repeat it.
        assertEquals(emptyList(), PageChecks.static(page("", head = "<title>How to start a club today</title>")))
    }

    @Test
    fun `an element that doesn't show its text after loading is a hard problem`() {
        val content = PresentationContent.extract(page(""))
        val render = io.writeopia.backend.models.render.RenderResponse(
            contract = true,
            count = 2,
            boundTexts = mapOf("s1.title" to "Something else"),
        )
        assertTrue(PageChecks.rendered(render, content).any { it.hard && it.text.contains("s1.title") })
        assertTrue(PageChecks.rendered(render.copy(boundTexts = mapOf("s1.title" to "  How to start\n a club today ")), content).none { it.text.contains("s1.title") })
    }

    @Test
    fun `a stylesheet from elsewhere is only a soft problem`() {
        val problems = PageChecks.static(page("", head = "<link href=\"https://cdn.example/x.css\" rel=\"stylesheet\">"))

        assertEquals(1, problems.size)
        assertFalse(problems.single().hard)
    }

    @Test
    fun `the plan is read from JSON, inside prose or a fence too, and needs items`() {
        val plan = assertNotNull(
            DeckPrompts.parsePlan(
                "```json\n{\"kind\":\"BRIEF?\",\"title\":\"T\",\"items\":[{\"heading\":\"a\"},{\"heading\":\"\"},{\"heading\":\"b\",\"extra\":1}]}\n```"
            )
        )
        assertEquals("content", plan.kind)
        assertEquals(listOf("a", "b"), plan.items.map { it.heading })
        assertEquals("en", plan.language)

        assertNull(DeckPrompts.parsePlan("{\"items\":[{\"heading\":\"only one\"}]}"))
        assertNull(DeckPrompts.parsePlan("I can't do that."))
    }

    @Test
    fun `the page is cut out of the answer`() {
        assertEquals(
            "<!DOCTYPE html><html><body>x</body></html>",
            DeckPrompts.extractHtml("Here you go:\n```html\n<!DOCTYPE html><html><body>x</body></html>\n```\nEnjoy")
        )
        assertEquals("<html>y</html>", DeckPrompts.extractHtml("<html>y</html>"))
        assertNull(DeckPrompts.extractHtml("<!doctype html><html><body>cut"))
    }

    @Test
    fun `a review is clamped`() {
        val review = assertNotNull(DeckPrompts.parseReview("{\"ok\": false, \"score\": 42, \"problems\": [\"a\", \"\", \"b\"]}"))
        assertEquals(10, review.score)
        assertEquals(listOf("a", "b"), review.problems)
    }
}

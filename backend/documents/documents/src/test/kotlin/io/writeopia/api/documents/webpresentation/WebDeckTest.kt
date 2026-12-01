package io.writeopia.api.documents.webpresentation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebDeckTest {

    @Test
    fun `reads the theme and the slides of the answer, inside a code fence too`() {
        val answer = """
            ```html
            <style>
            :root { --bg: #fff; --fg: #111; --muted: #666; --accent: #c33; }
            </style>
            <section class="slide"><h1>Roadmap</h1><p class="muted">2027</p></section>
            <section class="slide intro"><h2>Goals</h2><ul><li>Ship</li></ul></section>
            ```
        """.trimIndent()

        val content = WebDeck.parse(answer)

        assertEquals(":root { --bg: #fff; --fg: #111; --muted: #666; --accent: #c33; }", content.style)
        assertEquals(
            listOf("<h1>Roadmap</h1><p class=\"muted\">2027</p>", "<h2>Goals</h2><ul><li>Ship</li></ul>"),
            content.slides
        )
    }

    @Test
    fun `an answer in prose has no slides`() {
        assertTrue(WebDeck.parse("Here is your presentation: Roadmap, Goals.").slides.isEmpty())
    }

    @Test
    fun `scripts, frames, forms, event attributes and javascript links are taken out`() {
        val slide = WebDeck.sanitize(
            """<h2 onclick="steal()">Hi</h2><script>alert(1)</script><iframe src="https://x.io"></iframe>""" +
                """<form action="https://x.io"><input></form><a href="javascript:alert(1)">a</a><img src="https://x.io/a.png" onerror='x()'>"""
        )

        assertEquals("""<h2>Hi</h2><a href="#">a</a><img src="https://x.io/a.png">""", slide)
    }

    @Test
    fun `a theme can't close its style element`() {
        val content = WebDeck.parse(
            """<style>body { color: red; }</style><script>x()</script><style>h2 { color: blue }</style>""" +
                """<section class="slide"><h1>A</h1></section>"""
        )

        assertFalse(content.style.contains("<"))
        assertTrue(content.style.contains("color: red") && content.style.contains("color: blue"))
    }

    @Test
    fun `the page holds the slides in the deck frame, with the title escaped`() {
        val page = WebDeck.page("Q&A <live>", WebDeck.Content(style = ":root { --bg: #fff; }", slides = listOf("<h1>One</h1>", "<h2>Two</h2>")))

        assertTrue(page.startsWith("<!doctype html>"))
        assertTrue(page.contains("<title>Q&amp;A &lt;live&gt;</title>"))
        assertEquals(2, Regex("<section class=\"slide\">").findAll(page).count())
        // The theme comes after the base, so it wins.
        assertTrue(page.indexOf(":root { --bg: #fff; }") > page.indexOf("--accent: #7c9cff"))
        assertTrue(page.contains("stage.style.transform = `translate(-50%, -50%) scale(\${scale})`"))
        assertTrue(page.trimEnd().endsWith("</html>"))
    }
}

package io.writeopia.api.renderer

import io.writeopia.backend.models.render.RenderRequest
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Drives a real Chromium (Playwright downloads it on the first run). Each test has its own
 * renderer: the watchdog kills the driver processes of the JVM.
 */
class PageRendererTest {

    private fun renderer() = PageRenderer(totalBudgetMs = 12_000, loadTimeoutMs = 4_000, settleMs = 200, stepMs = 300)

    private fun render(html: String, steps: Int = 3, renderer: PageRenderer = renderer()) =
        renderer.use { runBlocking { it.render(RenderRequest(html = html, steps = steps, width = 640, height = 360)) } }

    /** Three cards in different colors, one shown at a time, behind the contract. */
    private val deck = """
        <!doctype html><html><body style="margin:0">
        <div id="card" style="width:100vw;height:100vh;display:flex;align-items:center;justify-content:center;font:48px sans-serif">Card</div>
        <script>
          const colors = ['#c33', '#3c3', '#33c'];
          let current = -1;
          function show(i) {
            current = i;
            const card = document.getElementById('card');
            card.style.background = colors[i] || '#111';
            card.style.color = '#fff';
            card.textContent = i < 0 ? 'All cards' : 'Card ' + (i + 1);
          }
          window.writeopiaDeck = { count: colors.length, current: () => current, go: show };
          show(-1);
        </script>
        </body></html>
    """.trimIndent()

    @Test
    fun `a deck with the contract is pictured at each step`() {
        val response = render(deck, steps = 5)

        assertTrue(response.errors.isEmpty(), response.errors.toString())
        assertTrue(response.contract)
        assertEquals(3, response.count)
        // The opening view, then one per card: the steps stop at the count.
        assertEquals(listOf(-1, 0, 1, 2), response.shots.map { it.step })
        assertTrue(response.shots.all { it.changed && it.visible })
        assertFalse(response.timedOut)
        assertTrue(response.blockedRequests.isEmpty())
    }

    @Test
    fun `the steps can start further in the deck`() {
        val response = PageRenderer(totalBudgetMs = 12_000, loadTimeoutMs = 4_000, settleMs = 200, stepMs = 300).use {
            runBlocking { it.render(RenderRequest(html = deck, steps = 5, from = 1, width = 640, height = 360)) }
        }

        assertTrue(response.errors.isEmpty(), response.errors.toString())
        // The opening view, then from card 2 to the last.
        assertEquals(listOf(-1, 1, 2), response.shots.map { it.step })
    }

    @Test
    fun `an error thrown while loading is reported`() {
        val response = render("<html><body><h1>Hi</h1><script>undefinedFunction()</script></body></html>", steps = 0)

        assertTrue(response.errors.any { "undefinedFunction" in it }, response.errors.toString())
        assertFalse(response.contract)
        assertEquals(1, response.shots.size)
    }

    @Test
    fun `a blank page is not visible`() {
        val response = render("<html><body style=\"background:#fff\"></body></html>", steps = 0)

        assertFalse(response.shots.single().visible)
    }

    @Test
    fun `a page reaching an address that isn't allowed is refused and listed`() {
        val response = render(
            """<html><body><h1>Hi</h1><script>fetch('https://example.com/track?u=1').catch(() => {})</script></body></html>""",
            steps = 0
        )

        assertEquals(listOf("https://example.com/track?u=1"), response.blockedRequests)
        // The failed request is not an error of the page: it is in blockedRequests.
        assertTrue(response.errors.none { "Failed to load resource" in it }, response.errors.toString())
    }

    @Test
    fun `a WebSocket, even one built without the word, never connects and is listed`() {
        val response = render(
            """<html><body><h1>Hi</h1><script>
              const s = new window['Web' + 'Socket']('wss://example.com/live');
              s.onopen = () => { document.title = 'connected'; };
            </script></body></html>""",
            steps = 0
        )

        assertEquals(listOf("wss://example.com/live"), response.blockedRequests)
    }

    @Test
    fun `the texts the page draws into its marked elements are reported`() {
        val response = render(
            """<html><head><script type="application/json" id="writeopia-content">{"slides":[{"id":"s1","fields":[{"key":"title","text":"Start a club"}]}]}</script>
            <script>
              const c = JSON.parse(document.getElementById('writeopia-content').textContent);
              document.addEventListener('DOMContentLoaded', () => {
                document.querySelectorAll('[data-wr]').forEach((e) => { e.textContent = c.slides[0].fields[0].text; });
              });
            </script></head><body><h1 data-wr="s1.title"></h1><p data-wr="s1.title">ignored: the first wins</p></body></html>""",
            steps = 0
        )

        assertEquals(mapOf("s1.title" to "Start a club"), response.boundTexts)
    }

    @Test
    fun `fonts are allowed`() {
        assertTrue(PageRenderer.isAllowed("https://fonts.googleapis.com/css2?family=Anton"))
        assertTrue(PageRenderer.isAllowed("data:image/png;base64,AAAA"))
        assertFalse(PageRenderer.isAllowed("http://fonts.googleapis.com/css2"))
        assertFalse(PageRenderer.isAllowed("https://fonts.googleapis.com.evil.io/x"))
    }

    @Test
    fun `without the contract each step presses the right arrow`() {
        val html = """
            <html><body style="margin:0"><div id="n" style="height:100vh;font:64px sans-serif">0</div>
            <script>
              let n = 0;
              addEventListener('keydown', e => {
                if (e.key === 'ArrowRight') { n++; const d = document.getElementById('n'); d.textContent = n; d.style.background = n % 2 ? '#222' : '#eee'; d.style.color = n % 2 ? '#eee' : '#222'; }
              });
            </script></body></html>
        """.trimIndent()

        val response = render(html, steps = 2)

        assertFalse(response.contract)
        assertNull(response.count)
        assertEquals(listOf(-1, 0, 1), response.shots.map { it.step })
        assertTrue(response.shots.drop(1).all { it.changed })
    }

    @Test
    fun `a go that throws is an error of the page`() {
        val html = deck.replace("go: show", "go: (i) => { if (i === 1) throw new Error('broken step'); show(i); }")

        val response = render(html, steps = 3)

        assertTrue(response.errors.any { "broken step" in it }, response.errors.toString())
        assertEquals(4, response.shots.size)
    }

    @Test
    fun `a page stuck in an endless loop times out and the renderer keeps working`() {
        val renderer = renderer()
        renderer.use {
            val stuck = runBlocking {
                it.render(
                    RenderRequest(
                        html = deck.replace("go: show", "go: (i) => { if (i === 1) { while (true) {} } show(i); }"),
                        steps = 3,
                        width = 640,
                        height = 360,
                    )
                )
            }
            assertTrue(stuck.timedOut)
            // What was taken before is kept.
            assertTrue(stuck.shots.isNotEmpty())

            val next = runBlocking { it.render(RenderRequest(html = deck, steps = 1, width = 640, height = 360)) }
            assertFalse(next.timedOut)
            assertTrue(next.contract)
            assertEquals(2, next.shots.size)
        }
    }

    @Test
    fun `a page that never finishes loading times out`() {
        val response = render("<html><body><h1>Hi</h1><script>while (true) {}</script></body></html>", steps = 2)

        assertTrue(response.timedOut)
        assertTrue(response.errors.any { "did not finish loading" in it }, response.errors.toString())
    }

    @Test
    fun `the request is kept within bounds`() {
        val clamped = RenderRequest(html = "", steps = 99, width = 10, height = 99_999).clamped()

        assertEquals(RenderRequest.MAX_STEPS, clamped.steps)
        assertEquals(320, clamped.width)
        assertEquals(1600, clamped.height)
    }
}

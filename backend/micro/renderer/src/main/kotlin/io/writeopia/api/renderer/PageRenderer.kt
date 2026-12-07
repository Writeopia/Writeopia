package io.writeopia.api.renderer

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.options.ServiceWorkerPolicy
import com.microsoft.playwright.options.WaitUntilState
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.backend.models.render.RenderShot
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.net.URI
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads a page someone else wrote (an AI, for a presentation) in a headless Chromium and tells what
 * it does: the errors it throws, the addresses it tries to reach, and pictures of the opening view
 * and of each step of `window.writeopiaDeck`.
 *
 * One Chromium per process, launched on the first render and reused; each render gets a fresh
 * context, closed after. Playwright for Java must be called from a single thread, so every call
 * runs on [thread], one render at a time. A page can hang a call that has no timeout of its own (a
 * script in an endless loop blocks `evaluate`): past the budget a watchdog kills the Playwright
 * driver process, the call fails, and the next render starts a new Chromium.
 */
class PageRenderer(
    private val totalBudgetMs: Long = 60_000,
    private val loadTimeoutMs: Long = 15_000,
    private val settleMs: Long = 800,
    private val stepMs: Long = 1_600,
    /** Chromium's own sandbox; off by default, as in Playwright (it needs user namespaces). */
    private val chromiumSandbox: Boolean = System.getenv("RENDERER_CHROMIUM_SANDBOX")?.toBoolean() ?: false,
) : AutoCloseable {

    private val thread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "playwright").apply { isDaemon = true }
    }
    private val dispatcher = thread.asCoroutineDispatcher()
    private val watchdog = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "renderer-watchdog").apply { isDaemon = true }
    }
    private val lock = Semaphore(1)

    // Touched only on [thread].
    private var playwright: Playwright? = null
    private var browser: Browser? = null

    suspend fun render(request: RenderRequest): RenderResponse =
        lock.withPermit { withContext(dispatcher) { renderOnThread(request.clamped()) } }

    private fun renderOnThread(request: RenderRequest): RenderResponse {
        val result = Collected()
        // Started before the clock: a first launch is not the page's time.
        val browser = try {
            browser()
        } catch (e: Exception) {
            logger.error("Chromium could not start", e)
            reset()
            throw e
        }
        val deadline = System.currentTimeMillis() + totalBudgetMs
        val killed = AtomicBoolean(false)
        // A little after the deadline, so the timeouts of the calls get there first when they can.
        val alarm: ScheduledFuture<*> = watchdog.schedule(
            {
                killed.set(true)
                logger.warn("A render passed its budget: stopping the browser")
                killDriver()
            },
            totalBudgetMs + WATCHDOG_GRACE_MS,
            TimeUnit.MILLISECONDS
        )

        var context: BrowserContext? = null
        try {
            context = browser.newContext(
                Browser.NewContextOptions()
                    .setViewportSize(request.width, request.height)
                    .setAcceptDownloads(false)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                    .setPermissions(emptyList())
            )
            context.setDefaultTimeout(loadTimeoutMs.toDouble())
            context.route("**/*") { route ->
                val url = route.request().url()
                if (isAllowed(url)) {
                    route.resume()
                } else {
                    result.blocked(url)
                    route.abort("blockedbyclient")
                }
            }
            // route() doesn't see WebSockets: every one is refused here (never connected).
            context.routeWebSocket({ _: String -> true }) { socket ->
                result.blocked(socket.url())
                runCatching { socket.close() }
            }
            // Nor the later hops of a redirect: those that leave the allowed hosts are reported, so
            // the page is told to remove them.
            context.onRequest { request ->
                if (request.redirectedFrom() != null && !isAllowed(request.url())) result.blocked(request.url())
            }

            val page = context.newPage()
            // Popups and new windows are closed at once; dialogs would block the page.
            context.onPage { other -> if (other != page) runCatching { other.close() } }
            page.onDialog { dialog -> runCatching { dialog.dismiss() } }
            page.onPageError { error -> result.error(error) }
            page.onConsoleMessage { message ->
                // A refused address is in blockedRequests already.
                if (message.type() == "error" && !message.text().startsWith("Failed to load resource")) {
                    result.error(message.text())
                }
            }

            val loaded = try {
                page.setContent(
                    request.html,
                    Page.SetContentOptions()
                        .setWaitUntil(WaitUntilState.LOAD)
                        .setTimeout(remaining(deadline, loadTimeoutMs).toDouble())
                )
                true
            } catch (e: com.microsoft.playwright.TimeoutError) {
                result.error("The page did not finish loading in ${loadTimeoutMs / 1000} s.")
                false
            }

            if (!loaded) {
                // Probably stuck: one picture if the page still answers, nothing more.
                runCatching { shoot(page, -1, result, deadline) }
                result.timedOut = true
                return result.toResponse()
            }

            page.waitForTimeout(minOf(settleMs, remaining(deadline, settleMs)).toDouble())
            shoot(page, -1, result, deadline)

            val count = readContract(page)
            result.contract = count != null
            result.count = count
            // Before any step: what the texts are once the page has drawn them.
            result.boundTexts = readBoundTexts(page)

            val first = if (count != null) minOf(request.from, count) else 0
            val end = if (count != null) minOf(first + request.steps, count) else request.steps
            for (step in first until end) {
                if (System.currentTimeMillis() + stepMs >= deadline) {
                    result.timedOut = true
                    break
                }
                if (count != null) {
                    goTo(page, step, result)
                } else {
                    page.keyboard().press("ArrowRight")
                }
                page.waitForTimeout(stepMs.toDouble())
                shoot(page, step, result, deadline)
            }
        } catch (e: Exception) {
            if (killed.get()) {
                result.timedOut = true
            } else {
                logger.warn("A render failed", e)
                result.error("The page could not be rendered: ${e.message.oneLine()}")
            }
            // The browser may be gone: the next render starts a new one.
            if (killed.get() || browser?.isConnected != true) reset()
        } finally {
            // The watchdog still covers the close: a context that won't close must not hold the thread.
            if (!killed.get()) runCatching { context?.close() }
            alarm.cancel(false)
            // Killed after the last call of the render (or during the close): start anew next time.
            if (killed.get()) reset()
        }
        return result.toResponse()
    }

    /** The text of each element marked `data-wr`, by its key (the first element of a key wins). */
    @Suppress("UNCHECKED_CAST")
    private fun readBoundTexts(page: Page): Map<String, String> {
        val value = runCatching {
            page.evaluate(
                """() => {
                    const texts = {};
                    document.querySelectorAll('[data-wr]').forEach((element) => {
                        const key = element.getAttribute('data-wr');
                        if (!(key in texts) && Object.keys(texts).length < 400) texts[key] = (element.textContent || '').slice(0, 2000);
                    });
                    return texts;
                }"""
            )
        }.getOrNull()
        return (value as? Map<String, Any?>).orEmpty().mapValues { (_, text) -> text?.toString().orEmpty() }
    }

    /** The `count` of `window.writeopiaDeck` when it has a `go` function and a count above 0. */
    private fun readContract(page: Page): Int? {
        val value = page.evaluate(
            """() => {
                const deck = window.writeopiaDeck;
                if (!deck || typeof deck.go !== 'function') return 0;
                const count = typeof deck.count === 'function' ? deck.count() : deck.count;
                return typeof count === 'number' && isFinite(count) ? Math.floor(count) : 0;
            }"""
        )
        return (value as? Number)?.toInt()?.takeIf { it > 0 }
    }

    /** Calls `go(step)`; what it throws (or rejects with) is an error of the page. */
    private fun goTo(page: Page, step: Int, result: Collected) {
        try {
            page.evaluate(
                """(step) => {
                    const answer = window.writeopiaDeck.go(step);
                    if (answer && typeof answer.then === 'function') {
                        // A promise that never settles must not hold the render.
                        return Promise.race([answer.then(() => null), new Promise(done => setTimeout(() => done(null), 3000))]);
                    }
                    return null;
                }""",
                step
            )
        } catch (e: com.microsoft.playwright.PlaywrightException) {
            result.error("writeopiaDeck.go($step) failed: ${e.message.oneLine()}")
        }
    }

    private fun shoot(page: Page, step: Int, result: Collected, deadline: Long) {
        val png = page.screenshot(
            Page.ScreenshotOptions().setTimeout(remaining(deadline, SCREENSHOT_TIMEOUT_MS).toDouble())
        )
        val pixels = Pixels.of(png)
        val previous = result.lastPixels
        result.shots += RenderShot(
            step = step,
            png = Base64.getEncoder().encodeToString(png),
            changed = previous == null || pixels.differsFrom(previous),
            visible = pixels.isVisible(),
        )
        result.lastPixels = pixels
    }

    private fun browser(): Browser {
        browser?.takeIf { it.isConnected }?.let { return it }
        reset()
        // The browsers are installed with the image (or by the tests' Gradle task), never here.
        val created = Playwright.create(
            Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
        )
        playwright = created
        return created.chromium()
            .launch(
                BrowserType.LaunchOptions()
                    .setHeadless(true)
                    .setChromiumSandbox(chromiumSandbox)
                    .setArgs(
                        listOf(
                            "--disable-dev-shm-usage",
                            "--disable-gpu",
                            "--mute-audio",
                            // No direct UDP for WebRTC: a page can't reach a host through it.
                            "--force-webrtc-ip-handling-policy=disable_non_proxied_udp",
                            "--webrtc-ip-handling-policy=disable_non_proxied_udp",
                        )
                    )
            )
            .also { browser = it }
    }

    private fun reset() {
        runCatching { browser?.close() }
        runCatching { playwright?.close() }
        browser = null
        playwright = null
    }

    /**
     * Kills the Playwright driver (a child process of this JVM) with its Chromium: the call that
     * hangs on [thread] then fails. The only thing done from another thread, and not through
     * Playwright, which isn't thread safe.
     */
    private fun killDriver() {
        ProcessHandle.current().children().forEach { child ->
            child.descendants().forEach { it.destroyForcibly() }
            child.destroyForcibly()
        }
    }

    override fun close() {
        runCatching { thread.submit { reset() }.get(10, TimeUnit.SECONDS) }
        thread.shutdownNow()
        watchdog.shutdownNow()
    }

    private fun remaining(deadline: Long, cap: Long): Long =
        (deadline - System.currentTimeMillis()).coerceIn(1, cap)

    /** What a render gathered so far. */
    private class Collected {
        val errors = mutableListOf<String>()
        val blockedRequests = LinkedHashSet<String>()
        val shots = mutableListOf<RenderShot>()
        var lastPixels: Pixels? = null
        var contract = false
        var count: Int? = null
        var timedOut = false
        var boundTexts: Map<String, String> = emptyMap()

        fun error(text: String) {
            if (errors.size < MAX_ERRORS) errors += text.take(MAX_ERROR_LENGTH)
        }

        fun blocked(url: String) {
            if (blockedRequests.size < MAX_BLOCKED) blockedRequests += url.take(MAX_ERROR_LENGTH)
        }

        fun toResponse() = RenderResponse(
            errors = errors.toList(),
            blockedRequests = blockedRequests.toList(),
            contract = contract,
            count = count,
            shots = shots.toList(),
            timedOut = timedOut,
            boundTexts = boundTexts,
        )
    }

    companion object {
        private val logger = LoggerFactory.getLogger(PageRenderer::class.java)

        const val MAX_ERRORS = 20
        const val MAX_BLOCKED = 20
        const val MAX_ERROR_LENGTH = 300
        private const val SCREENSHOT_TIMEOUT_MS = 10_000L
        private const val WATCHDOG_GRACE_MS = 3_000L

        /** Fonts and a few script CDNs; the page's own `data:` and `blob:` addresses. */
        val ALLOWED_HOSTS = setOf(
            "fonts.googleapis.com",
            "fonts.gstatic.com",
            "cdn.jsdelivr.net",
            "unpkg.com",
            "cdnjs.cloudflare.com",
        )

        fun isAllowed(url: String): Boolean {
            if (url.startsWith("data:") || url.startsWith("blob:") || url.startsWith("about:")) return true
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme == "https" && uri.host?.lowercase() in ALLOWED_HOSTS
        }
    }
}

/** No deck has more slides than this. */
private const val MAX_FROM = 1_000

/** The steps within [RenderRequest.MAX_STEPS], the window within what a screen has. */
internal fun RenderRequest.clamped() = copy(
    steps = steps.coerceIn(0, RenderRequest.MAX_STEPS),
    from = from.coerceIn(0, MAX_FROM),
    width = width.coerceIn(320, 2560),
    height = height.coerceIn(240, 1600),
)

/** A Playwright message on one line: they span several, with the cause in the middle. */
private fun String?.oneLine(): String = orEmpty().replace(Regex("\\s+"), " ").trim()

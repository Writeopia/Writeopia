package io.writeopia.backend.models.render

import kotlinx.serialization.Serializable

/**
 * What the documents service asks the renderer service (`backend/micro/renderer`): load [html] in a
 * headless Chromium at [width] x [height], take a picture of the opening view, then move through up
 * to [steps] steps, starting at [from], and take a picture after each.
 *
 * The page is expected to expose `window.writeopiaDeck = { count, current(), go(i) }`; the steps
 * call `go(from)`, `go(from + 1)`, … (below `count`). Without it, each step presses ArrowRight
 * (and [from] is ignored).
 */
@Serializable
data class RenderRequest(
    val html: String,
    val steps: Int = MAX_STEPS,
    val from: Int = 0,
    val width: Int = 1280,
    val height: Int = 720,
) {
    companion object {
        const val MAX_STEPS = 8
    }
}

/**
 * What the page did. [errors]: uncaught exceptions and console errors (at most 20, each cut to 300
 * characters). [blockedRequests]: the addresses the page asked for that were refused (only fonts
 * and a few script CDNs are allowed). [contract]: whether `window.writeopiaDeck` was found with a
 * `count` above 0 and a `go` function, and [count] its value. [shots]: the opening view
 * (step -1) and then one per step. [timedOut]: the page took too long and the pictures stop early.
 */
@Serializable
data class RenderResponse(
    val errors: List<String> = emptyList(),
    val blockedRequests: List<String> = emptyList(),
    val contract: Boolean = false,
    val count: Int? = null,
    val shots: List<RenderShot> = emptyList(),
    val timedOut: Boolean = false,
    /**
     * After the page loaded: the text of each element marked `data-wr`, by its key (the first
     * element of a key wins). Empty when the page marks none.
     */
    val boundTexts: Map<String, String> = emptyMap(),
)

/**
 * One picture: [png] is base64. [changed]: it differs from the picture before it (always true for
 * the first). [visible]: the screen shows something (not one flat color).
 */
@Serializable
data class RenderShot(
    val step: Int,
    val png: String,
    val changed: Boolean,
    val visible: Boolean,
)

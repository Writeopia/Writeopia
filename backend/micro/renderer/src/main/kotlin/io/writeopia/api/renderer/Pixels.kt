package io.writeopia.api.renderer

import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * A sample of the pixels of a screenshot (every [STEP]th pixel in both directions), enough to tell
 * whether two pictures differ and whether a picture shows anything at all.
 */
class Pixels private constructor(private val samples: IntArray) {

    /** More than [CHANGED_SHARE] of the samples are not the same color as in [other]. */
    fun differsFrom(other: Pixels): Boolean {
        if (other.samples.size != samples.size) return true
        val different = samples.indices.count { i -> distance(samples[i], other.samples[i]) > COLOR_TOLERANCE }
        return different > samples.size * CHANGED_SHARE
    }

    /**
     * Not one flat color: more than [VISIBLE_SHARE] of the samples differ from the most common one
     * (a few lines of small text on a plain background are enough).
     */
    fun isVisible(): Boolean {
        if (samples.isEmpty()) return false
        val background = samples.groupBy { it }.maxBy { it.value.size }.key
        val different = samples.count { distance(it, background) > COLOR_TOLERANCE }
        return different > samples.size * VISIBLE_SHARE
    }

    companion object {
        private const val STEP = 4
        private const val COLOR_TOLERANCE = 24
        private const val CHANGED_SHARE = 0.005
        private const val VISIBLE_SHARE = 0.0005

        fun of(png: ByteArray): Pixels {
            val image = ImageIO.read(ByteArrayInputStream(png)) ?: return Pixels(IntArray(0))
            val samples = buildList {
                for (y in 0 until image.height step STEP) {
                    for (x in 0 until image.width step STEP) add(image.getRGB(x, y) and 0xFFFFFF)
                }
            }
            return Pixels(samples.toIntArray())
        }

        private fun distance(a: Int, b: Int): Int =
            abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) +
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) +
                abs((a and 0xFF) - (b and 0xFF))
    }
}

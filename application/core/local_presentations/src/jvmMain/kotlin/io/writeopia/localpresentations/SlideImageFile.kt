package io.writeopia.localpresentations

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.util.UUID
import kotlin.math.roundToInt

/**
 * An image as it is kept for a slide: no larger than a slide needs, in a format every browser
 * shows, and without what the camera wrote in it (where the picture was taken).
 */
internal class SlideImageFile private constructor(val data: ByteArray, val name: String) {

    class Unreadable : Exception("This image can't be read. Use a JPEG, PNG or WebP file.")

    companion object {
        const val MAX_PIXELS = 2560

        /** More than any camera takes: a small file can claim to be much larger. */
        private const val MAX_AREA = 150_000_000L

        /** Reads what Skia can. SVG isn't among them: it can hold scripts. */
        fun of(original: ByteArray): SlideImageFile = try {
            val size = Codec.makeFromData(Data.makeFromBytes(original)).use { it.imageInfo }
            if (size.width.toLong() * size.height > MAX_AREA) throw Unreadable()

            Image.makeFromEncoded(original).use { image ->
                val scale = minOf(1f, MAX_PIXELS.toFloat() / maxOf(image.width, image.height))
                val width = (image.width * scale).roundToInt().coerceAtLeast(1)
                val height = (image.height * scale).roundToInt().coerceAtLeast(1)
                val isOpaque = image.imageInfo.isOpaque

                Surface.makeRasterN32Premul(width, height).use { surface ->
                    surface.canvas.drawImageRect(
                        image = image,
                        src = Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                        dst = Rect.makeWH(width.toFloat(), height.toFloat()),
                        samplingMode = SamplingMode.MITCHELL,
                        paint = null,
                        strict = true,
                    )
                    val format = if (isOpaque) EncodedImageFormat.JPEG else EncodedImageFormat.PNG
                    val data = surface.makeImageSnapshot().use { it.encodeToData(format, 85)?.bytes } ?: throw Unreadable()
                    SlideImageFile(data, "${UUID.randomUUID()}.${if (isOpaque) "jpg" else "png"}")
                }
            }
        } catch (e: IllegalArgumentException) {
            throw Unreadable().initCause(e)
        }

        fun type(name: String): String = if (name.endsWith(".png")) "image/png" else "image/jpeg"
    }
}

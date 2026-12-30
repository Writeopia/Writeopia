package io.writeopia.localpresentations

import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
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
    companion object {
        const val MAX_SIDE = 2560

        /** More than any camera takes: a small file can claim to be a huge picture. */
        private const val MAX_PIXELS = 200_000_000L

        /** Reads JPEG, PNG, WebP, GIF and BMP. SVG isn't among them: it can hold scripts. */
        fun of(original: ByteArray): SlideImageFile = try {
            Codec.makeFromData(Data.makeFromBytes(original)).use { codec ->
                if (codec.width.toLong() * codec.height > MAX_PIXELS) throw UnreadableImageException()
            }
            // Turned the way the camera was held: the new file doesn't say.
            Image.makeFromEncoded(original).use(::encoded)
        } catch (e: UnreadableImageException) {
            throw e
        } catch (_: Exception) {
            throw UnreadableImageException()
        }

        private fun encoded(image: Image): SlideImageFile {
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(image.width, image.height))
            val width = (image.width * scale).roundToInt().coerceAtLeast(1)
            val height = (image.height * scale).roundToInt().coerceAtLeast(1)
            val isOpaque = image.imageInfo.colorAlphaType == ColorAlphaType.OPAQUE
            val info = ImageInfo.makeN32(width, height, if (isOpaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)
            val data = Surface.makeRaster(info).use { surface ->
                surface.canvas.drawImageRect(
                    image = image,
                    src = Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                    dst = Rect.makeWH(width.toFloat(), height.toFloat()),
                    samplingMode = SamplingMode.MITCHELL,
                    paint = null,
                    strict = true,
                )
                val format = if (isOpaque) EncodedImageFormat.JPEG else EncodedImageFormat.PNG
                surface.makeImageSnapshot().use { it.encodeToData(format, 85) }
            } ?: throw UnreadableImageException()
            return SlideImageFile(data.bytes, "${UUID.randomUUID()}.${if (isOpaque) "jpg" else "png"}")
        }

        fun typeOf(name: String): String = if (name.endsWith(".png")) "image/png" else "image/jpeg"
    }
}

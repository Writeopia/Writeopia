package io.writeopia.localpresentations

import kotlin.io.encoding.Base64

/**
 * The slide framework bundled in the app: the same files for every presentation, never generated.
 * They are a build of the WriteopiaSlides repository; `scripts/update-slides.sh` replaces them.
 */
internal object SlidesFramework {
    /** The files a page may ask for, with their types. */
    val served = mapOf(
        "index.html" to "text/html; charset=utf-8",
        "slides.js" to "text/javascript; charset=utf-8",
        "slides.css" to "text/css; charset=utf-8",
    )

    fun file(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/writeopia-slides/$name")) { "The file $name of the slides is missing." }
            .use { it.readBytes() }

    fun catalog(): SlideCatalog = SlideCatalog.parse(file("catalog.json").decodeToString())

    /** [deck] as one HTML file that opens anywhere, without the app or the internet. */
    suspend fun export(deck: Deck, image: suspend (name: String) -> ByteArray?): String {
        val whole = deck.copy(
            slides = deck.slides.map { slide ->
                val old = slide.image ?: return@map slide
                // Without its file the slide shows only its texts.
                val data = image(old.name) ?: return@map slide.copy(image = null)
                val src = "data:${SlideImageFile.typeOf(old.name)};base64,${Base64.encode(data)}"
                slide.copy(image = old.copy(src = src))
            }
        )
        val page = file("standalone.html").decodeToString()
        val index = page.indexOf(PLACE)
        check(index >= 0) { "The page of the slides has no place for the deck." }
        // No text can close the script element.
        val json = whole.toJson().replace("<", "\\u003c")
        return page.substring(0, index + PLACE.length) + json + page.substring(index + PLACE.length)
    }

    private const val PLACE = "id=\"writeopia-content\">"
}

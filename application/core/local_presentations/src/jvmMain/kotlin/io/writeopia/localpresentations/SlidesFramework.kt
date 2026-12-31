package io.writeopia.localpresentations

import java.util.Base64

/** The slide framework bundled in the app: the same files for every presentation, never generated. */
internal object SlidesFramework {
    /** The files a page may ask for, with their types. */
    val served = mapOf(
        "index.html" to "text/html; charset=utf-8",
        "slides.js" to "text/javascript; charset=utf-8",
        "slides.css" to "text/css; charset=utf-8",
    )

    val catalog: SlideCatalog by lazy { PresentationJson.decodeFromString(read("catalog.json").decodeToString()) }

    fun read(file: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/slides/$file")) { "$file is missing" }.use { it.readBytes() }

    /**
     * [deck] as one HTML file that opens anywhere, without the app or the internet. [asset] reads
     * the image with a name.
     */
    fun export(deck: Deck, asset: (String) -> ByteArray): String {
        val whole = deck.copy(
            slides = deck.slides.map { slide ->
                val image = slide.image ?: return@map slide
                val data = Base64.getEncoder().encodeToString(asset(image.name))
                slide.copy(image = image.copy(src = "data:${SlideImageFile.type(image.name)};base64,$data"))
            }
        )
        val page = read("standalone.html").decodeToString()
        val start = page.indexOf(PLACE)
        check(start >= 0) { "The page has no place for the content" }
        // No text can close the script element.
        val json = PresentationJson.encodeToString(whole).replace("<", "\\u003c")
        return page.substring(0, start + PLACE.length) + json + page.substring(start + PLACE.length)
    }

    private const val PLACE = "id=\"writeopia-content\">"
}

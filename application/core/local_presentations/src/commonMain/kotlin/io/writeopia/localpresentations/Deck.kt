package io.writeopia.localpresentations

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A presentation as the slides framework reads it (`deck.json`, format 1 of WriteopiaSlides). */
@Serializable
data class Deck(
    val id: String,
    val title: String,
    val language: String,
    val theme: Theme,
    val slides: List<Slide>,
    val format: Int = 1,
) {
    @Serializable
    data class Theme(val id: String, val accent: String? = null)

    val isFinished: Boolean get() = slides.all { it.status == Slide.Status.READY }

    fun slide(id: String): Slide? = slides.firstOrNull { it.id == id }
}

/** An image the person added to a slide. */
@Serializable
data class SlideImage(
    /** `assets/<name>`, next to the deck. */
    val src: String,
    val alt: String,
    val place: Place,
) {
    @Serializable
    enum class Place {
        @SerialName("side")
        SIDE,

        @SerialName("background")
        BACKGROUND,
    }

    val name: String get() = src.substringAfterLast('/')
}

@Serializable
data class Slide(
    val id: String,
    val layout: String,
    val status: Status,
    val fields: List<Field>,
    val transition: String? = null,
    val image: SlideImage? = null,
) {
    @Serializable
    enum class Status {
        @SerialName("pending")
        PENDING,

        @SerialName("ready")
        READY,

        @SerialName("failed")
        FAILED,
    }

    @Serializable
    data class Field(val key: String, val text: String)

    val title: String get() = text(SlideCatalog.TITLE_KEY).orEmpty()

    fun text(key: String): String? = fields.firstOrNull { it.key == key }?.text
}

package io.writeopia.localpresentations

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A presentation as the slide framework reads it (`deck.json`, format 1 of WriteopiaSlides). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Deck(
    @EncodeDefault val format: Int = 1,
    val id: String,
    val title: String,
    val language: String,
    val theme: Theme,
    val slides: List<Slide>,
) {
    @Serializable
    data class Theme(val id: String, val accent: String? = null)

    val isFinished: Boolean get() = slides.all { it.status == Slide.Status.READY }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        internal val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
data class Slide(
    val id: String,
    val layout: String,
    val status: Status,
    val transition: String? = null,
    val fields: List<Field>,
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

    /** One text of the slide: `title`, `point2`, `step1Label`. */
    @Serializable
    data class Field(val key: String, val text: String)

    val title: String get() = fields.firstOrNull { it.key == TITLE_KEY }?.text.orEmpty()

    companion object {
        const val TITLE_KEY = "title"
    }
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

package io.writeopia.localpresentations

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** A presentation kept on this computer: what was asked, and its deck once there is an outline. */
data class LocalPresentation(val info: Info, val deck: Deck? = null) {

    @Serializable
    data class Info(
        val id: String,
        val workspaceId: String,
        val folderId: String,
        val request: PresentationRequest,
        /** Epoch milliseconds, like [updatedAt]. */
        val createdAt: Long,
        val updatedAt: Long = createdAt,
        val favorite: Boolean = false,
    )

    val id: String get() = info.id
    val title: String get() = deck?.title ?: info.request.title ?: info.request.source.take(60)
    val isFinished: Boolean get() = deck?.isFinished == true
}

/** Where the presentations are kept. */
interface PresentationStore {
    /** All of them, the images no slide uses anymore left out for good. */
    suspend fun all(): List<LocalPresentation>

    suspend fun save(presentation: LocalPresentation)

    suspend fun delete(id: String)

    /** Keeps an image for a slide and returns its name; throws [UnreadableImageException]. */
    suspend fun saveImage(id: String, image: ByteArray): String

    /** Null when it isn't there. */
    suspend fun image(id: String, name: String): ByteArray?
}

class UnreadableImageException : Exception("This image can't be read.")

/** Shows the decks in a browser of this computer. */
interface DeckViewer {
    /** What it shows. Set before anything else is called. */
    fun connect(decks: Decks)

    /** Where the browser finds the deck, while the app runs. */
    suspend fun url(id: String): String

    fun openInBrowser(url: String)

    /** The deck as one HTML file that opens anywhere, without the app or the internet. */
    suspend fun export(deck: Deck, image: suspend (name: String) -> ByteArray?): String

    interface Decks {
        fun deck(id: String): Deck?

        /** The deck now and at each change. */
        fun changes(id: String): Flow<Deck>

        suspend fun image(id: String, name: String): ByteArray?

        /** A page has loaded the deck and follows it. */
        fun onShown(id: String)
    }
}

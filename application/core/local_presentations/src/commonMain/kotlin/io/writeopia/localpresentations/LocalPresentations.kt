package io.writeopia.localpresentations

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** A presentation kept on this computer: what was asked, and its deck once there is an outline. */
data class LocalPresentation(val id: String, val info: Info, val deck: Deck?) {
    @Serializable
    data class Info(
        val request: PresentationRequest,
        val createdAt: Instant,
        val updatedAt: Instant = createdAt,
        val folderId: String = LocalPresentations.ROOT_FOLDER,
        val favorite: Boolean = false,
    )

    val title: String get() = deck?.title ?: info.request.title ?: info.request.source.take(60)
    val isFinished: Boolean get() = deck?.isFinished == true
}

/** What happens with a presentation while the app runs. */
data class LocalPresentationActivity(
    /** The model is writing it, or will once the tasks before it end. */
    val isWorking: Boolean = false,
    /** Why the last work on it ended early. */
    val failure: String? = null,
    /** A browser has loaded it since its last work began. */
    val isShown: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** The slides the model is writing again. */
    val rewriting: Set<String> = emptySet(),
    /** Why the model couldn't write or rewrite a slide. */
    val editFailure: String? = null,
    /** The last change couldn't be written on this computer, so quitting the app would lose it. */
    val isUnsaved: Boolean = false,
)

/**
 * The presentations a local model makes on this computer, of one workspace: makes them as AI
 * tasks, keeps them, and shows them in the browser. Nothing here leaves the computer, unless the
 * person set up a model on another one ([LocalAiStatus]). Every change is saved, and shown in an
 * open browser, at once.
 */
interface LocalPresentations {
    val presentations: StateFlow<List<LocalPresentation>>

    /** The ids of the presentations the model is working on. */
    val working: Flow<Set<String>>

    val themes: List<SlideCatalog.Theme>

    operator fun get(id: String): LocalPresentation?

    fun activity(id: String): Flow<LocalPresentationActivity>

    fun isWorking(id: String): Boolean

    /** The local model, as it is set up now; everything but writing works without one. */
    suspend fun ai(): LocalAiStatus

    // Making

    /** Loads the model, for a presentation that is likely to come. */
    suspend fun prewarm()

    /** The next question before a presentation, or [request] with its title and brief. */
    suspend fun interview(request: PresentationRequest): LocalInterviewAnswer

    /**
     * Makes a presentation in the background and answers its id. The browser opens once there is an
     * outline: the page fills in as the slides are written.
     */
    fun create(request: PresentationRequest, folderId: String = ROOT_FOLDER): String

    /** Writes what is missing: after quitting, cancelling, or slides that failed. */
    fun resume(id: String)

    /** False when its files can't be deleted: it stays. */
    fun delete(id: String): Boolean

    // Showing

    /** Where a browser of this computer finds the presentation, while the app runs. */
    suspend fun url(id: String): String?

    /** Opens it in the browser; false when that isn't possible. */
    suspend fun open(id: String): Boolean

    /** Writes the presentation as one HTML file into [folder] and answers its path. */
    suspend fun export(id: String, folder: String): Result<String>

    // Where it is among the documents

    fun move(id: String, folderId: String)

    fun setFavorite(id: String, favorite: Boolean)

    // Editing

    fun setTitle(id: String, title: String)

    fun setTheme(id: String, theme: String)

    fun setText(id: String, slide: String, key: String, text: String)

    /** How many characters fit in a text of [slide]; null when that isn't known. */
    fun limit(slide: Slide, key: String): Int?

    fun hasRoomForText(slide: Slide): Boolean

    /** One more empty text (or step) in the slide. An empty text doesn't show. */
    fun addText(id: String, slide: String)

    fun removeSlide(id: String, slide: String)

    /** Moves the slide [offset] places, -1 being one earlier. */
    fun moveSlide(id: String, slide: String, offset: Int)

    fun undo(id: String)

    fun redo(id: String)

    // Images

    /** Puts an image file of this computer in the slide, in place of the one it had. */
    suspend fun setImage(id: String, slide: String, path: String): Result<Unit>

    /** The same with the image, or the image file, that was copied. */
    suspend fun pasteImage(id: String, slide: String): Result<Unit>

    /** What the image shows, for people who can't see it. */
    fun setImageDescription(id: String, slide: String, text: String)

    fun setImagePlace(id: String, slide: String, place: SlideImage.Place)

    fun removeImage(id: String, slide: String)

    /** The image of the slide, as the bytes of its file. */
    suspend fun image(id: String, slide: Slide): ByteArray?

    // With the model

    /** Writes the texts of the slide again, as the person asks. The old ones stay when it fails. */
    fun rewrite(id: String, slide: String, wish: String)

    /** A new slide after [previous], about what the person asks. It appears once written. */
    fun addSlide(id: String, previous: String, wish: String)

    fun dismissEditFailure(id: String)

    companion object {
        const val ROOT_FOLDER = "root"
        const val MAX_SLIDES = 40
        const val MAX_TEXT_LENGTH = 2000
    }
}

/** The local model of a workspace. */
sealed interface LocalAiStatus {
    data object NotSetUp : LocalAiStatus

    /** [otherComputer] is where the model runs, and what it reads is sent, when it isn't this one. */
    data class Ready(val otherComputer: String? = null) : LocalAiStatus

    /** The model runs on [computer], and nothing of the private space may leave this one. */
    data class Refused(val computer: String) : LocalAiStatus
}

sealed interface LocalInterviewAnswer {
    data class Question(val text: String, val options: List<String>) : LocalInterviewAnswer

    /** The model knows enough: what it will make, for the person to approve. */
    data class Understood(val request: PresentationRequest) : LocalInterviewAnswer

    data class Failed(val message: String) : LocalInterviewAnswer
}

/** The local presentations of this app; none unless the platform [install]ed them (the desktop). */
object LocalPresentationsProvider {
    private var forWorkspace: ((workspaceId: String) -> LocalPresentations)? = null

    val isInstalled: Boolean get() = forWorkspace != null

    fun install(forWorkspace: (workspaceId: String) -> LocalPresentations) {
        this.forWorkspace = forWorkspace
    }

    fun forWorkspace(workspaceId: String): LocalPresentations? = forWorkspace?.invoke(workspaceId)
}

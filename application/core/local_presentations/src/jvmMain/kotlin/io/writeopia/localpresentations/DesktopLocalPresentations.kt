package io.writeopia.localpresentations

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.structured.StructuredAi
import io.writeopia.structured.StructuredAnswerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.time.Clock

/** The presentations of every workspace of this computer, in [folder], behind one local server. */
class DesktopPresentations(
    private val folder: File,
    private val aiTasks: AiTaskManager,
    /** The model the person picked; null while there is none. */
    private val ai: suspend () -> StructuredAi?,
    private val browser: (url: String) -> Boolean = ::openInBrowser,
    port: Int = SlidesServer.PORT,
) {
    private val libraries = mutableMapOf<String, DesktopLocalPresentations>()

    private val server = SlidesServer(
        object : ShownDecks {
            override fun deck(id: String): Deck? = library(id)?.get(id)?.deck

            override fun changes(id: String): Flow<Deck> = library(id)?.presentations
                ?.map { all -> all.firstOrNull { it.id == id }?.deck }
                ?.distinctUntilChanged()
                ?.mapNotNull { it }
                ?: emptyFlow()

            override fun asset(id: String, name: String): ByteArray? = library(id)?.asset(id, name)

            override fun onShown(id: String) {
                library(id)?.onShown(id)
            }
        },
        port,
    )

    private fun library(deck: String): DesktopLocalPresentations? =
        synchronized(libraries) { libraries.values.toList() }.firstOrNull { it[deck] != null }

    fun forWorkspace(workspaceId: String): LocalPresentations = synchronized(libraries) {
        libraries.getOrPut(workspaceId) {
            // The id of a workspace never leads out of the folder.
            val name = workspaceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            DesktopLocalPresentations(
                PresentationFiles(folder.resolve(name)),
                aiTasks,
                ai,
                server::url,
                browser,
                isPrivate = workspaceId == Workspace.disconnectedWorkspace().id,
            )
        }
    }

    suspend fun stop() = server.stop()
}

internal class DesktopLocalPresentations(
    private val files: PresentationFiles,
    private val aiTasks: AiTaskManager,
    private val model: suspend () -> StructuredAi?,
    private val urlOf: suspend (String) -> String,
    private val browser: (url: String) -> Boolean,
    /** The private space: only a model on this computer may read it. */
    private val isPrivate: Boolean = false,
) : LocalPresentations {
    private val catalog = SlidesFramework.catalog
    private val lock = Any()
    private val _presentations = MutableStateFlow(files.all())
    private val activities = MutableStateFlow<Map<String, LocalPresentationActivity>>(emptyMap())
    private val histories = mutableMapOf<String, EditHistory>()

    /** The slide each rewriting task is about. Kept by task, so one that never ran frees its slide. */
    private val rewritten = MutableStateFlow<Map<String, String>>(emptyMap())

    override val presentations: StateFlow<List<LocalPresentation>> = _presentations.asStateFlow()
    override val themes: List<SlideCatalog.Theme> = catalog.themes

    init {
        _presentations.value.forEach(files::deleteUnusedAssets)
    }

    override fun get(id: String): LocalPresentation? = _presentations.value.firstOrNull { it.id == id }

    // MARK: Activity

    private fun activeTasks() = aiTasks.tasks.value.activeIds()

    private fun List<io.writeopia.ai.task.AiTask>.activeIds(): List<String> =
        filter { it.id.startsWith(TASK_PREFIX) && (it.status == AiTaskStatus.QUEUED || it.status == AiTaskStatus.RUNNING) }
            .map { it.id }

    override val working: Flow<Set<String>> = aiTasks.tasks
        .map { tasks -> tasks.activeIds().map(::presentationOf).toSet() }
        .distinctUntilChanged()

    override fun isWorking(id: String): Boolean = activeTasks().any { presentationOf(it) == id }

    override fun activity(id: String): Flow<LocalPresentationActivity> =
        combine(activities, aiTasks.tasks, rewritten) { _, tasks, _ ->
            val active = tasks.activeIds().filter { presentationOf(it) == id }
            // Read after the tasks, not as combined: a failure is kept before its task ends, but the
            // end may arrive here first, and the work would look finished without a failure.
            (activities.value[id] ?: LocalPresentationActivity()).copy(
                isWorking = active.isNotEmpty(),
                rewriting = active.mapNotNull { rewritten.value[it] }.toSet(),
            )
        }.distinctUntilChanged()

    private fun changeActivity(id: String, change: (LocalPresentationActivity) -> LocalPresentationActivity) =
        activities.update { it + (id to change(it[id] ?: LocalPresentationActivity())) }

    fun onShown(id: String) = changeActivity(id) { it.copy(isShown = true) }

    override fun dismissEditFailure(id: String) = changeActivity(id) { it.copy(editFailure = null) }

    // MARK: Making

    private fun statusOf(model: StructuredAi?): LocalAiStatus {
        val computer = model?.otherComputer
        return when {
            model == null -> LocalAiStatus.NotSetUp
            computer != null && isPrivate -> LocalAiStatus.Refused(computer)
            else -> LocalAiStatus.Ready(computer)
        }
    }

    override suspend fun ai(): LocalAiStatus = statusOf(model())

    /** The only way to the model: throws [NoAiException], which says why, when it can't be asked. */
    private suspend fun allowedModel(): StructuredAi {
        val model = model()
        return when (val status = statusOf(model)) {
            is LocalAiStatus.Ready -> checkNotNull(model)
            LocalAiStatus.NotSetUp -> throw NoAiException(NO_AI)
            is LocalAiStatus.Refused -> throw NoAiException(
                "The local AI runs on another computer (${status.computer}). In the private space, presentations " +
                    "are only made with an AI on this computer, so nothing leaves it. Change its address in Settings."
            )
        }
    }

    private class NoAiException(message: String) : Exception(message)

    override suspend fun prewarm() {
        try {
            allowedModel().prewarm()
        } catch (_: NoAiException) {
            // Only a head start: the interview says why.
        }
    }

    override suspend fun interview(request: PresentationRequest): LocalInterviewAnswer = try {
        when (val turn = LocalPresentationInterview(allowedModel()).next(request)) {
            is InterviewTurn.Question -> LocalInterviewAnswer.Question(turn.question.text, turn.question.options)
            is InterviewTurn.Conclusion -> LocalInterviewAnswer.Understood(turn.result)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: LocalAiUnreachableException) {
        LocalInterviewAnswer.Failed(UNREACHABLE)
    } catch (e: Exception) {
        LocalInterviewAnswer.Failed(e.message ?: "The local AI couldn't answer. Please try again.")
    }

    override fun create(request: PresentationRequest, folderId: String): String {
        val presentation = LocalPresentation(
            id = UUID.randomUUID().toString(),
            info = LocalPresentation.Info(request, createdAt = Clock.System.now(), folderId = folderId),
            deck = null,
        )
        synchronized(lock) {
            files.save(presentation)
            _presentations.value = listOf(presentation) + _presentations.value
        }
        work(presentation.id)
        return presentation.id
    }

    override fun resume(id: String) {
        if (isWorking(id)) return
        update(id) { deck ->
            deck.copy(slides = deck.slides.map { if (it.status == Slide.Status.FAILED) it.copy(status = Slide.Status.PENDING) else it })
        }
        work(id)
    }

    private fun work(id: String) {
        val task = newTask(id)
        changeActivity(id) { it.copy(failure = null, isShown = false) }
        run(task, "Creating a presentation", onFailure = { failure -> changeActivity(id) { it.copy(failure = failure) } }) { generator ->
            make(id, generator) { aiTasks.updateTaskDescription(task, it) }
        }
    }

    /** Runs [work] as an AI task. It answers why it isn't complete, in words for the person. */
    private fun run(
        task: String,
        description: String,
        onFailure: (String) -> Unit,
        work: suspend (PresentationGenerator) -> String?,
    ) = aiTasks.enqueueTask(task, AiTaskType.PRESENTATION, description) {
        val failure = try {
            work(PresentationGenerator(allowedModel(), catalog)) ?: return@enqueueTask Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: LocalAiUnreachableException) {
            UNREACHABLE
        } catch (_: StructuredAnswerException) {
            "The local AI couldn't plan this presentation. Try again, or with another model."
        } catch (e: Exception) {
            e.message ?: "The presentation could not be created."
        }
        onFailure(failure)
        Result.failure(Exception(failure))
    }

    private suspend fun make(id: String, generator: PresentationGenerator, progress: (String) -> Unit): String? {
        val request = get(id)?.info?.request ?: return null
        if (get(id)?.deck == null) {
            progress("Planning the presentation")
            val outline = generator.outline(request, id)
            synchronized(lock) { save(id) { it.copy(deck = outline) } }
        }
        open(id)

        // Read again each time, and after each answer: the person may be editing it.
        while (true) {
            val deck = get(id)?.deck ?: return null
            val index = deck.slides.indexOfFirst { it.status == Slide.Status.PENDING }
            if (index < 0) break
            progress("Writing slide ${index + 1} of ${deck.slides.size}: ${deck.title}")
            val written = generator.write(deck.slides[index], deck, request)
            updateSlide(id, written.id) { now ->
                // Its title and image may have changed meanwhile.
                now.copy(
                    status = written.status,
                    layout = written.layout,
                    fields = now.fields.map { field ->
                        // Added and left empty: still to be written. An empty title is the person's.
                        val isToWrite = field.text.isBlank() && field.key != SlideCatalog.TITLE_KEY
                        if (isToWrite) field.copy(text = written.text(field.key).orEmpty()) else field
                    } + written.fields.filter { now.text(it.key) == null },
                )
            }
        }
        return when (val failed = get(id)?.deck?.slides.orEmpty().count { it.status == Slide.Status.FAILED }) {
            0 -> null
            1 -> "1 slide could not be written. Continue the presentation to try it again."
            else -> "$failed slides could not be written. Continue the presentation to try them again."
        }
    }

    override fun delete(id: String): Boolean {
        activeTasks().filter { presentationOf(it) == id }.forEach(aiTasks::cancelTask)
        synchronized(lock) {
            if (!files.delete(id)) return false
            _presentations.value = _presentations.value.filter { it.id != id }
            histories.remove(id)
        }
        activities.update { it - id }
        return true
    }

    // MARK: Showing

    override suspend fun url(id: String): String? = try {
        if (get(id)?.deck == null) null else urlOf(id)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    override suspend fun open(id: String): Boolean {
        val url = url(id) ?: return false
        return withContext(Dispatchers.IO) { browser(url) }
    }

    override suspend fun export(id: String, folder: String): Result<String> = io {
        val presentation = checkNotNull(get(id))
        val deck = checkNotNull(presentation.deck) { "There is nothing to export yet." }
        val page = SlidesFramework.export(deck) { name -> files.asset(name, id).readBytes() }
        val name = deck.title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim(' ', '.').take(80).ifEmpty { "Presentation" }
        // Never over another file.
        val file = generateSequence(1) { it + 1 }
            .map { File(folder, if (it == 1) "$name.html" else "$name $it.html") }
            .first { it.createNewFile() }
        file.writeText(page)
        file.path
    }

    fun asset(id: String, name: String): ByteArray? = runCatching { files.asset(name, id).readBytes() }.getOrNull()

    // MARK: Where it is

    override fun move(id: String, folderId: String) = synchronized(lock) {
        save(id) { it.copy(info = it.info.copy(folderId = folderId)) }
    }

    override fun setFavorite(id: String, favorite: Boolean) = synchronized(lock) {
        save(id) { it.copy(info = it.info.copy(favorite = favorite)) }
    }

    // MARK: Editing

    override fun setTitle(id: String, title: String) =
        change(id, typing = "title") { it.copy(title = title.take(LocalPresentations.MAX_TEXT_LENGTH)) }

    override fun setTheme(id: String, theme: String) = change(id) { it.copy(theme = it.theme.copy(id = theme)) }

    override fun setText(id: String, slide: String, key: String, text: String) =
        changeSlide(id, slide, typing = "$slide/$key") { old ->
            old.copy(
                fields = old.fields.map {
                    if (it.key == key) it.copy(text = text.take(LocalPresentations.MAX_TEXT_LENGTH)) else it
                },
                // Written by hand after the model couldn't.
                status = if (old.status == Slide.Status.FAILED && key != SlideCatalog.TITLE_KEY && text.isNotEmpty()) {
                    Slide.Status.READY
                } else {
                    old.status
                },
            )
        }

    override fun limit(slide: Slide, key: String): Int? = catalog.layout(slide.layout)?.limit(key)

    private fun missingKeys(slide: Slide): List<String> =
        catalog.layout(slide.layout)?.missingKeys(slide.fields.map { it.key }.toSet()).orEmpty()

    override fun hasRoomForText(slide: Slide): Boolean =
        slide.status != Slide.Status.PENDING && missingKeys(slide).isNotEmpty()

    override fun addText(id: String, slide: String) =
        changeSlide(id, slide) { it.copy(fields = it.fields + missingKeys(it).map { key -> Slide.Field(key, "") }) }

    override fun removeSlide(id: String, slide: String) = change(id) { deck ->
        // A presentation keeps at least one slide.
        if (deck.slides.size > 1) deck.copy(slides = deck.slides.filter { it.id != slide }) else deck
    }

    override fun moveSlide(id: String, slide: String, offset: Int) = change(id) { deck ->
        val from = deck.slides.indexOfFirst { it.id == slide }
        if (from < 0 || from + offset !in deck.slides.indices) return@change deck
        val slides = deck.slides.toMutableList()
        slides.add(from + offset, slides.removeAt(from))
        deck.copy(slides = slides)
    }

    override fun undo(id: String) = travel(id, EditHistory::undo)

    override fun redo(id: String) = travel(id, EditHistory::redo)

    private fun travel(id: String, step: EditHistory.(Deck) -> Deck?) {
        synchronized(lock) {
            val history = histories[id] ?: return
            val deck = get(id)?.deck?.let { history.step(it) } ?: return
            saveDeck(id, deck)
            showHistory(id, history)
        }
    }

    // MARK: Images
    //
    // The file of a removed image stays, to undo it, and is deleted when the app starts again.

    override suspend fun setImage(id: String, slide: String, path: String): Result<Unit> = io {
        keepImage(id, slide, File(path).readBytes())
    }

    override suspend fun pasteImage(id: String, slide: String): Result<Unit> = io {
        keepImage(id, slide, copiedImage() ?: error("There is no image to paste."))
    }

    private fun keepImage(id: String, slide: String, data: ByteArray) {
        val file = SlideImageFile.of(data)
        synchronized(lock) {
            if (get(id)?.deck?.slide(slide) == null) return
            files.saveAsset(file.data, file.name, id)
            changeSlide(id, slide) {
                it.copy(image = SlideImage("assets/${file.name}", alt = "", place = it.image?.place ?: SlideImage.Place.SIDE))
            }
        }
    }

    override fun setImageDescription(id: String, slide: String, text: String) =
        changeSlide(id, slide, typing = "$slide/image") {
            it.copy(image = it.image?.copy(alt = text.take(LocalPresentations.MAX_TEXT_LENGTH)))
        }

    override fun setImagePlace(id: String, slide: String, place: SlideImage.Place) =
        changeSlide(id, slide) { it.copy(image = it.image?.copy(place = place)) }

    override fun removeImage(id: String, slide: String) = changeSlide(id, slide) { it.copy(image = null) }

    override suspend fun image(id: String, slide: Slide): ByteArray? =
        slide.image?.let { image -> withContext(Dispatchers.IO) { asset(id, image.name) } }

    // MARK: With the model

    override fun rewrite(id: String, slide: String, wish: String) {
        if (activeTasks().any { presentationOf(it) == id && rewritten.value[it] == slide }) return
        val task = newTask(id)
        rewritten.update { it + (task to slide) }
        edit(id, task, "Rewriting a slide") { generator, request ->
            val deck = get(id)?.deck ?: return@edit true
            val old = deck.slide(slide) ?: return@edit true
            val written = generator.write(old, deck, request, wish)
            if (written.status != Slide.Status.READY) return@edit false
            changeSlide(id, slide) { now ->
                // The title isn't written again, and the person may have changed it meanwhile.
                val title = now.fields.filter { it.key == SlideCatalog.TITLE_KEY }
                now.copy(
                    fields = title + written.fields.filter { it.key != SlideCatalog.TITLE_KEY },
                    layout = written.layout,
                    status = Slide.Status.READY,
                )
            }
            true
        }
    }

    override fun addSlide(id: String, previous: String, wish: String) =
        edit(id, newTask(id), "Writing a new slide") { generator, request ->
            val deck = get(id)?.deck ?: return@edit true
            if (deck.slides.size >= LocalPresentations.MAX_SLIDES) return@edit false
            val planned = generator.plan(wish, previous, deck, request) ?: return@edit false
            val written = generator.write(planned, deck, request, wish)
            if (written.status != Slide.Status.READY) return@edit false
            var isFull = false
            change(id) { now ->
                // Undoing may have brought a slide back meanwhile.
                isFull = now.slides.size >= LocalPresentations.MAX_SLIDES
                if (isFull) return@change now
                // At the end when the slide before it was removed meanwhile.
                val index = now.slides.indexOfFirst { it.id == previous }.let { if (it < 0) now.slides.size else it + 1 }
                now.copy(slides = now.slides.take(index) + written + now.slides.drop(index))
            }
            if (isFull) error("The presentation already has ${LocalPresentations.MAX_SLIDES} slides, so the new one wasn't added.")
            true
        }

    /** False from [work] means that the model's answer couldn't be used. */
    private fun edit(
        id: String,
        task: String,
        description: String,
        work: suspend (PresentationGenerator, PresentationRequest) -> Boolean,
    ) {
        dismissEditFailure(id)
        run(task, description, onFailure = { failure -> changeActivity(id) { it.copy(editFailure = failure) } }) { generator ->
            val request = get(id)?.info?.request ?: return@run null
            if (work(generator, request)) null else CANT_WRITE
        }
    }

    // MARK: Changing

    /** A change of the person, which can be undone. [typing] names the text being typed in. */
    private fun change(id: String, typing: String? = null, change: (Deck) -> Deck) {
        synchronized(lock) {
            val before = get(id)?.deck ?: return
            val after = change(before)
            if (after == before) return
            val history = histories.getOrPut(id) { EditHistory() }
            history.add(before, after, typing)
            saveDeck(id, after)
            showHistory(id, history)
        }
    }

    private fun changeSlide(id: String, slide: String, typing: String? = null, change: (Slide) -> Slide) =
        change(id, typing) { it.withSlide(slide, change) }

    /** A change of the model, which undoing leaves as it is. */
    private fun update(id: String, change: (Deck) -> Deck) {
        synchronized(lock) {
            val before = get(id)?.deck ?: return
            val after = change(before)
            if (after != before) saveDeck(id, after)
        }
    }

    private fun updateSlide(id: String, slide: String, change: (Slide) -> Slide) = update(id) { it.withSlide(slide, change) }

    private fun Deck.withSlide(id: String, change: (Slide) -> Slide) =
        copy(slides = slides.map { if (it.id == id) change(it) else it })

    private fun saveDeck(id: String, deck: Deck) = save(id) { it.copy(deck = deck, info = it.info.copy(updatedAt = Clock.System.now())) }

    private fun save(id: String, change: (LocalPresentation) -> LocalPresentation) {
        val changed = change(get(id) ?: return)
        _presentations.value = _presentations.value.map { if (it.id == id) changed else it }
        // Each change writes all of it again, so the next one is also another try.
        val isSaved = runCatching { files.save(changed) }.isSuccess
        changeActivity(id) { it.copy(isUnsaved = !isSaved) }
    }

    private fun showHistory(id: String, history: EditHistory) =
        changeActivity(id) { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }

    private suspend fun <T> io(work: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(work) }

    companion object {
        private const val TASK_PREFIX = "local-presentation-"
        private const val ID_LENGTH = 36
        private const val NO_AI = "Set up the local AI in Settings to create presentations on this computer."
        private const val UNREACHABLE = "The local AI can't be reached. Is Ollama running?"
        private const val CANT_WRITE = "The local AI couldn't write this slide. Try again, or ask for it in another way."

        /** A new id each time: a task that just failed stays in the list for a while. */
        private fun newTask(id: String) = "$TASK_PREFIX$id-${UUID.randomUUID()}"

        private fun presentationOf(task: String) = task.removePrefix(TASK_PREFIX).take(ID_LENGTH)
    }
}

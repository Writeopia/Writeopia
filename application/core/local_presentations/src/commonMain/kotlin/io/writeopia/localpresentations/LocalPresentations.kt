@file:OptIn(ExperimentalTime::class)

package io.writeopia.localpresentations

import io.writeopia.ai.structured.LocalAiUnreachableException
import io.writeopia.ai.structured.StructuredAi
import io.writeopia.ai.structured.StructuredAnswerException
import io.writeopia.ai.task.AiTask
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.common.utils.presentations.LocalPresentationState
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.resources.LocalPresentationTexts
import io.writeopia.sdk.models.id.GenerateId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * The presentations made on this computer: makes them as AI tasks, keeps them, changes them and
 * shows them in the browser. Nothing here uses the network beyond this computer.
 *
 * Changes are seen at once in [state] and kept in the background, so they can be made while
 * typing. Only the desktop app has one (see [LocalPresentationsConnection]).
 */
class LocalPresentations(
    private val store: PresentationStore,
    private val viewer: DeckViewer,
    internal val catalog: SlideCatalog,
    /** The local model picked in the settings; null while none is. */
    private val localAi: suspend () -> StructuredAi?,
    /** The languages of the person, the first one first. */
    val preferredLanguages: () -> List<String>,
    private val tasks: AiTaskManager = AiTaskManager.singleton(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    data class State(
        val presentations: List<LocalPresentation> = emptyList(),
        /** Why the last work on a presentation ended early. */
        val failures: Map<String, String> = emptyMap(),
        /** The presentations a browser has loaded since their last work began. */
        val shown: Set<String> = emptySet(),
        /** Why the model couldn't write or rewrite a slide, by presentation. */
        val editFailures: Map<String, String> = emptyMap(),
        /** The slides being rewritten, as `<presentation>/<slide>`. */
        internal val rewriting: Set<String> = emptySet(),
        internal val history: Map<String, EditHistory> = emptyMap(),
    ) {
        operator fun get(id: String): LocalPresentation? = presentations.firstOrNull { it.id == id }

        fun canUndo(id: String): Boolean = history[id]?.undos?.isNotEmpty() == true

        fun canRedo(id: String): Boolean = history[id]?.redos?.isNotEmpty() == true

        fun isRewriting(id: String, slide: String): Boolean = "$id/$slide" in rewriting
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val themes: List<SlideCatalog.Theme> get() = catalog.themes

    /** One write at a time, each with what is newest then. */
    private val saving = Mutex()

    init {
        viewer.connect(object : DeckViewer.Decks {
            override fun deck(id: String): Deck? = this@LocalPresentations[id]?.deck

            override fun changes(id: String): Flow<Deck> = state.mapNotNull { it[id]?.deck }.distinctUntilChanged()

            override suspend fun image(id: String, name: String): ByteArray? = store.image(id, name)

            override fun onShown(id: String) = _state.update { it.copy(shown = it.shown + id) }
        })
    }

    operator fun get(id: String): LocalPresentation? = state.value[id]

    operator fun contains(id: String): Boolean = get(id) != null

    /** The model picked in the settings now; null while none is. */
    suspend fun ai(): StructuredAi? = localAi()

    /** Reads what was kept, once, when the app starts. */
    suspend fun load() {
        val kept = store.all()
        _state.update { state ->
            val known = state.presentations.map { it.id }.toSet()
            state.copy(presentations = (state.presentations + kept.filter { it.id !in known }))
        }
    }

    // Making

    fun isWorking(id: String): Boolean = tasks.tasks.value.any { it.isWorkOn(id) }

    /**
     * Makes a presentation in the background. The browser opens once there is an outline: the page
     * fills in as the slides are written.
     */
    suspend fun create(request: PresentationRequest, folderId: String, workspaceId: String, ai: StructuredAi): String {
        val presentation = LocalPresentation(
            LocalPresentation.Info(GenerateId.generate(), workspaceId, folderId, request, createdAt = now())
        )
        store.save(presentation)
        _state.update { it.copy(presentations = listOf(presentation) + it.presentations) }
        work(presentation.id, ai)
        return presentation.id
    }

    /** Writes what is missing: after quitting, cancelling, or slides that failed. */
    suspend fun resume(id: String, ai: StructuredAi) {
        if (isWorking(id)) return
        update(id) { deck ->
            deck.copy(
                slides = deck.slides.map {
                    if (it.status == Slide.Status.FAILED) it.copy(status = Slide.Status.PENDING) else it
                }
            )
        }
        work(id, ai)
    }

    private suspend fun work(id: String, ai: StructuredAi) {
        _state.update { it.copy(failures = it.failures - id, shown = it.shown - id) }
        enqueue(id, LocalPresentationTexts.creating()) { say ->
            val failure = failureOf { make(id, ai, say) }
            if (failure != null) _state.update { it.copy(failures = it.failures + (id to failure)) }
            failure
        }
    }

    /**
     * Runs [work] as an AI task about [id]; it answers why it failed, null when it didn't. [onEnd]
     * is called whatever happens, also when the task is cancelled before it starts.
     */
    internal fun enqueue(
        id: String,
        description: String,
        onEnd: () -> Unit = {},
        work: suspend (say: (String) -> Unit) -> String?,
    ) {
        // A new id each time: a task that just ended stays in the list for a while.
        val task = "$TASK_PREFIX$id-${GenerateId.generate()}"
        tasks.enqueueTask(task, AiTaskType.PRESENTATION, description) {
            when (val failure = work { tasks.updateTaskDescription(task, it) }) {
                null -> Result.success(Unit)
                else -> Result.failure(Exception(failure))
            }
        }
        scope.launch {
            tasks.tasks.first { all -> all.none { it.id == task && it.isActive() } }
            onEnd()
        }
    }

    /** Why [work] isn't complete, in words for the person; null when it is. */
    internal suspend fun failureOf(work: suspend () -> String?): String? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (_: LocalAiUnreachableException) {
        LocalPresentationTexts.unreachable()
    } catch (_: StructuredAnswerException) {
        LocalPresentationTexts.notPlanned()
    } catch (e: Exception) {
        e.message ?: LocalPresentationTexts.notCreated()
    }

    /** Why it isn't complete, null when it is. */
    private suspend fun make(id: String, ai: StructuredAi, say: (String) -> Unit): String? {
        val request = get(id)?.info?.request ?: return LocalPresentationTexts.notCreated()
        val generator = PresentationGenerator(ai, catalog)
        if (get(id)?.deck == null) {
            say(LocalPresentationTexts.planning())
            setOutline(id, generator.outline(request, id))
        }
        openInBrowser(id)

        // Read again each time, and after each answer: the person may be editing it.
        while (true) {
            val deck = get(id)?.deck ?: return null
            val index = deck.slides.indexOfFirst { it.status == Slide.Status.PENDING }
            if (index < 0) break
            say(LocalPresentationTexts.writing(index + 1, deck.slides.size, deck.title))
            val written = generator.write(deck.slides[index], deck, request)
            updateSlide(id, written.id) { slide ->
                // Its title and image may have changed meanwhile.
                val known = slide.fields.map { it.key }.toSet()
                slide.copy(
                    status = written.status,
                    layout = written.layout,
                    fields = slide.fields + written.fields.filter { it.key !in known },
                )
            }
        }
        val failed = get(id)?.deck?.slides.orEmpty().count { it.status == Slide.Status.FAILED }
        return if (failed == 0) null else LocalPresentationTexts.slidesFailed(failed)
    }

    /** The presentation stays whole when no browser can be opened: its card opens it later. */
    private suspend fun openInBrowser(id: String) {
        try {
            viewer.openInBrowser(viewer.url(id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("The browser could not be opened: ${e.message}")
        }
    }

    // Reading

    /** The presentations of a workspace, as items of the documents menu. */
    fun listen(workspaceId: String): Flow<List<PresentationMenuItem>> = combine(
        state.map { it.presentations }.distinctUntilChanged(),
        tasks.tasks.map { tasks -> tasks.filter { it.isActive() }.map { it.id } }.distinctUntilChanged(),
    ) { presentations, _ ->
        presentations.filter { it.info.workspaceId == workspaceId }.map { it.toMenuItem() }
    }.distinctUntilChanged()

    fun menuItems(ids: Collection<String>, workspaceId: String): List<PresentationMenuItem> =
        state.value.presentations.filter { it.id in ids && it.info.workspaceId == workspaceId }.map { it.toMenuItem() }

    private fun LocalPresentation.toMenuItem(): PresentationMenuItem {
        val isWorking = isWorking(id)
        return PresentationMenuItem(
            id = id,
            title = title,
            createdAt = Instant.fromEpochMilliseconds(info.createdAt),
            lastUpdatedAt = Instant.fromEpochMilliseconds(info.updatedAt),
            workspaceId = info.workspaceId,
            favorite = info.favorite,
            parentId = info.folderId,
            url = "",
            documentId = "",
            local = when {
                isFinished -> LocalPresentationState.READY
                deck == null -> if (isWorking) LocalPresentationState.PLANNING else LocalPresentationState.STOPPED
                else -> if (isWorking) LocalPresentationState.WRITING else LocalPresentationState.UNFINISHED
            },
        )
    }

    suspend fun url(id: String): String = viewer.url(id)

    /** The presentation as one HTML file; null when it has no slides yet. */
    suspend fun export(id: String): String? = get(id)?.deck?.let { deck -> viewer.export(deck) { store.image(id, it) } }

    suspend fun image(id: String, name: String): ByteArray? = store.image(id, name)

    // Changing

    fun move(ids: Collection<String>, folderId: String) = place(ids) { it.copy(folderId = folderId) }

    fun setFavorite(ids: Collection<String>, favorite: Boolean) = place(ids) { it.copy(favorite = favorite) }

    /** Changes where the presentations are, not what they say. */
    private fun place(ids: Collection<String>, change: (LocalPresentation.Info) -> LocalPresentation.Info) {
        val here = ids.filter { it in this }
        if (here.isEmpty()) return
        _state.update { state ->
            state.copy(presentations = state.presentations.map { if (it.id in here) it.copy(info = change(it.info)) else it })
        }
        here.forEach(::keep)
    }

    suspend fun delete(id: String) {
        tasks.cancelTasksByPrefix(TASK_PREFIX + id)
        _state.update { state ->
            state.copy(
                presentations = state.presentations.filter { it.id != id },
                failures = state.failures - id,
                editFailures = state.editFailures - id,
                history = state.history - id,
            )
        }
        saving.withLock { store.delete(id) }
    }

    private fun setOutline(id: String, deck: Deck) {
        val time = now()
        _state.update { it.with(id) { presentation -> presentation.copy(deck = deck).updated(time) } }
        keep(id)
    }

    /** Changes the deck without a step to undo. */
    internal fun update(id: String, change: (Deck) -> Deck) {
        val time = now()
        _state.update { state ->
            state.with(id) { presentation ->
                val deck = presentation.deck?.let(change)
                if (deck == presentation.deck) presentation else presentation.copy(deck = deck).updated(time)
            }
        }
        keep(id)
    }

    private fun updateSlide(id: String, slide: String, change: (Slide) -> Slide) =
        update(id) { deck -> deck.copy(slides = deck.slides.map { if (it.id == slide) change(it) else it }) }

    /** Changes the deck together with its history; null leaves both as they are. */
    internal fun edit(id: String, change: (Deck, EditHistory) -> Pair<Deck, EditHistory>?) {
        val time = now()
        _state.update { state ->
            val deck = state[id]?.deck ?: return@update state
            val (changed, history) = change(deck, state.history[id] ?: EditHistory()) ?: return@update state
            state.with(id) { it.copy(deck = changed).updated(time) }.copy(history = state.history + (id to history))
        }
        keep(id)
    }

    internal fun setRewriting(id: String, slide: String, isRewriting: Boolean) = _state.update { state ->
        val key = "$id/$slide"
        state.copy(rewriting = if (isRewriting) state.rewriting + key else state.rewriting - key)
    }

    internal fun setEditFailure(id: String, failure: String?) = _state.update { state ->
        state.copy(editFailures = if (failure == null) state.editFailures - id else state.editFailures + (id to failure))
    }

    /** The person has read it. */
    fun forgetEditFailure(id: String) = setEditFailure(id, null)

    internal suspend fun saveImage(id: String, image: ByteArray): String = store.saveImage(id, image)

    private fun keep(id: String) {
        scope.launch {
            saving.withLock {
                val presentation = get(id) ?: return@withLock
                try {
                    store.save(presentation)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Costs only what is made again after quitting.
                    println("A presentation could not be saved: ${e.message}")
                }
            }
        }
    }

    private fun State.with(id: String, change: (LocalPresentation) -> LocalPresentation): State =
        copy(presentations = presentations.map { if (it.id == id) change(it) else it })

    private fun LocalPresentation.updated(time: Long) = copy(info = info.copy(updatedAt = time))

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun AiTask.isActive() = status == AiTaskStatus.QUEUED || status == AiTaskStatus.RUNNING

    private fun AiTask.isWorkOn(id: String) = isActive() && this.id.startsWith(TASK_PREFIX + id)

    companion object {
        const val MAX_SLIDES = 40
        const val MAX_TEXT_LENGTH = 2000
        internal const val TASK_PREFIX = "local-presentation-"
    }
}

/** The presentations of this app; null where there are none (phones, the web). */
object LocalPresentationsConnection {
    var presentations: LocalPresentations? = null

    /** The AI picked last time in the wizard. */
    var choice: AiChoice? = null

    interface AiChoice {
        var ai: String?
    }
}

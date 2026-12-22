package io.writeopia.presentationassistant

import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.sdk.models.utils.ResultData
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PresentationAssistantViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val first = InterviewQuestion("How would you like your presentation? Explain it to me.", emptyList())

    private val sentAnswers = mutableListOf<List<InterviewAnswer>>()
    private val responses = ArrayDeque<ResultData<PresentationInterviewResponse>>()
    private val generated = mutableListOf<Pair<String, String>>()
    private var startResult: ResultData<StartedJob> = ResultData.Complete(StartedJob("w1", "j1"))
    private val follower = FakeFollower()
    private var workspace: String? = "w1"
    private val startedIn = mutableListOf<String>()

    /** Follows nothing: the test says how the job goes through [updates]. */
    private class FakeFollower : PresentationJobFollower {
        val updates = MutableStateFlow<PresentationJobUpdate>(PresentationJobUpdate.Working("planning"))
        val followed = mutableListOf<String>()
        val cancelled = mutableListOf<String>()

        override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> {
            followed += jobId
            return updates.transformWhile { update ->
                emit(update)
                update is PresentationJobUpdate.Working
            }
        }

        override fun cancel(workspaceId: String, jobId: String) {
            cancelled += jobId
        }
    }

    private fun presentation(url: String) = WebPresentation(id = "p", documentId = "", title = "Q3", url = url, updatedAt = 0)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = PresentationAssistantViewModel(
        api = { answers, _ ->
            sentAnswers += answers
            responses.removeFirstOrNull() ?: ResultData.Error()
        },
        currentWorkspace = { workspace },
        startJob = { workspaceId, title, brief ->
            startedIn += workspaceId
            generated += title to brief
            startResult
        },
        follower = follower,
        languageTags = { listOf("en") },
        handOffScope = CoroutineScope(testDispatcher),
    )

    private val brief = ResultData.Complete(PresentationInterviewResponse(title = "Q3", brief = "Eight slides for the board."))

    @Test
    fun `the explanation goes first, the AI asks, then the brief is created`() = runTest(testDispatcher) {
        responses += ResultData.Complete(PresentationInterviewResponse(question = "Who is it for?", options = listOf("Team", "Board")))
        responses += brief
        val viewModel = viewModel()

        viewModel.start(first)
        val asking = assertIs<PresentationAssistantUiState.Asking>(viewModel.state.value)
        assertTrue(asking.question.options.isEmpty())

        viewModel.answer("Our Q3 results")
        advanceUntilIdle()
        assertEquals("Who is it for?", assertIs<PresentationAssistantUiState.Asking>(viewModel.state.value).question.text)

        viewModel.answer("Board")
        advanceUntilIdle()
        val ready = assertIs<PresentationAssistantUiState.Ready>(viewModel.state.value)
        assertEquals(PresentationBrief("Q3", "Eight slides for the board."), ready.brief)
        assertEquals(listOf(first.text, "Who is it for?"), sentAnswers.last().map { it.question })

        viewModel.create(" Q3 results ", " Eight slides, dark. ")
        advanceUntilIdle()
        val generating = assertIs<PresentationAssistantUiState.Generating>(viewModel.state.value)
        assertEquals("planning", generating.stage)
        assertEquals("Q3 results" to "Eight slides, dark.", generated.single())
        assertEquals(listOf("j1"), follower.followed)

        follower.updates.value = PresentationJobUpdate.Done(presentation("https://slides.test/p1"))
        advanceUntilIdle()
        assertEquals("https://slides.test/p1", assertIs<PresentationAssistantUiState.Done>(viewModel.state.value).presentation.url)
    }

    @Test
    fun `the backend's reason is shown when the interview fails`() = runTest(testDispatcher) {
        responses += ResultData.Error(PresentationInterviewException("This feature needs a premium account"))
        val viewModel = viewModel()
        viewModel.start(first)

        viewModel.answer("A talk")
        advanceUntilIdle()

        assertEquals(
            "This feature needs a premium account",
            assertIs<PresentationAssistantUiState.Failed>(viewModel.state.value).message
        )
    }

    @Test
    fun `a failed generation can be tried again, and start over goes back to the first question`() = runTest(testDispatcher) {
        responses += brief
        startResult = ResultData.Error(Exception("You reached today's limit of presentations. Try again tomorrow."))
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()
        val failed = assertIs<PresentationAssistantUiState.GenerationFailed>(viewModel.state.value)
        assertTrue(failed.message!!.contains("limit"))

        startResult = ResultData.Complete(StartedJob("w1", "j2"))
        follower.updates.value = PresentationJobUpdate.Done(presentation("https://slides.test/p2"))
        viewModel.create(failed.brief.title, failed.brief.brief)
        advanceUntilIdle()
        assertIs<PresentationAssistantUiState.Done>(viewModel.state.value)

        viewModel.startOver(first)
        assertEquals(PresentationAssistantUiState.Asking(first, 1), viewModel.state.value)
    }

    @Test
    fun `the job is followed apart from the screen, which only listens, and start over stops it`() = runTest(testDispatcher) {
        responses += brief
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()
        assertEquals(listOf("j1"), follower.followed)
        assertIs<PresentationAssistantUiState.Generating>(viewModel.state.value)

        viewModel.startOver(first)
        advanceUntilIdle()
        assertEquals(listOf("j1"), follower.cancelled)
        assertEquals(PresentationAssistantUiState.Asking(first, 1), viewModel.state.value)
    }

    @Test
    fun `a job that failed while followed shows its reason`() = runTest(testDispatcher) {
        responses += brief
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create("Q3", "Eight slides for the board.")
        follower.updates.value = PresentationJobUpdate.Failed("The AI could not make the presentation.")
        advanceUntilIdle()

        assertEquals(
            "The AI could not make the presentation.",
            assertIs<PresentationAssistantUiState.GenerationFailed>(viewModel.state.value).message
        )
    }

    @Test
    fun `the job is handed to the follower even when the assistant closes right after Create`() = runTest(testDispatcher) {
        responses += brief
        val store = ViewModelStore()
        val viewModel = viewModel().also { store.put("assistant", it) }
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create("Q3", "Eight slides for the board.")
        // "Do in background" (or back) before the request was even sent.
        store.clear()
        advanceUntilIdle()

        assertEquals("Q3" to "Eight slides for the board.", generated.single())
        assertEquals(listOf("j1"), follower.followed)
        assertTrue(follower.cancelled.isEmpty(), "closing the assistant doesn't stop the job")
    }

    @Test
    fun `the presentation goes to the workspace the assistant was opened in, or nowhere`() = runTest(testDispatcher) {
        responses += brief
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        // Another workspace selected meanwhile: its folder isn't the one given to the assistant.
        workspace = "w2"
        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()

        assertEquals(
            PresentationAssistantViewModel.WORKSPACE_CHANGED,
            assertIs<PresentationAssistantUiState.GenerationFailed>(viewModel.state.value).message
        )
        assertTrue(generated.isEmpty())

        workspace = "w1"
        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()
        assertEquals(listOf("w1"), startedIn)
    }

    @Test
    fun `a field keeps a text whose trimmed length fits`() {
        val title = " " + "a".repeat(PresentationAssistantViewModel.MAX_TITLE_LENGTH)
        assertEquals(title, PresentationAssistantViewModel.limited(title, PresentationAssistantViewModel.MAX_TITLE_LENGTH))
        assertEquals("abc", PresentationAssistantViewModel.limited("  abcd", 3))
    }

    @Test
    fun `an empty title or brief is not created`() = runTest(testDispatcher) {
        responses += brief
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create(" ", "Eight slides")
        viewModel.create("Q3", "")
        advanceUntilIdle()

        assertIs<PresentationAssistantUiState.Ready>(viewModel.state.value)
        assertTrue(generated.isEmpty())
    }
}

package io.writeopia.presentationassistant

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private var generateResult: ResultData<MadePresentation> = ResultData.Complete(MadePresentation("Q3", "https://slides.test/p1"))
    private var hold: CompletableDeferred<Unit>? = null
    private val tasks = AiTaskManager(
        dispatcher = testDispatcher,
        scope = CoroutineScope(testDispatcher),
        autoRemoveDelayMs = 60_000,
    )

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
        generate = { title, brief, onStage ->
            generated += title to brief
            onStage("planning")
            hold?.await()
            generateResult
        },
        languageTags = { listOf("en") },
        aiTaskManager = tasks,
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

        hold = CompletableDeferred()
        viewModel.create(" Q3 results ", " Eight slides, dark. ")
        advanceUntilIdle()
        val generating = assertIs<PresentationAssistantUiState.Generating>(viewModel.state.value)
        assertEquals("planning", generating.stage)
        assertEquals("Q3 results" to "Eight slides, dark.", generated.single())

        hold!!.complete(Unit)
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
        generateResult = ResultData.Error(Exception("You reached today's limit of presentations. Try again tomorrow."))
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()
        val failed = assertIs<PresentationAssistantUiState.GenerationFailed>(viewModel.state.value)
        assertTrue(failed.message!!.contains("limit"))

        generateResult = ResultData.Complete(MadePresentation("Q3", "https://slides.test/p2"))
        viewModel.create(failed.brief.title, failed.brief.brief)
        advanceUntilIdle()
        assertIs<PresentationAssistantUiState.Done>(viewModel.state.value)

        viewModel.startOver(first)
        assertEquals(PresentationAssistantUiState.Asking(first, 1), viewModel.state.value)
    }

    @Test
    fun `the generation is an AI task that outlives the assistant, and can be cancelled from it`() = runTest(testDispatcher) {
        responses += brief
        val viewModel = viewModel()
        viewModel.start(first)
        viewModel.answer("A talk")
        advanceUntilIdle()

        hold = CompletableDeferred()
        viewModel.create("Q3", "Eight slides for the board.")
        advanceUntilIdle()
        val task = tasks.tasks.value.single()
        assertEquals(AiTaskType.PRESENTATION, task.type)
        assertEquals(AiTaskStatus.RUNNING, task.status)
        assertEquals("Creating a presentation: Planning the presentation…", task.description)

        tasks.cancelTask(task.id)
        advanceUntilIdle()
        assertIs<PresentationAssistantUiState.GenerationFailed>(viewModel.state.value)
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

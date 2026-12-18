package io.writeopia.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceAssistantViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val dao = InMemoryWorkspaceInterviewDao()
    private val repository = WorkspaceInterviewRepository(dao)
    private val firstQuestion = InterviewQuestion("What are you using Writeopia for?", listOf("Work", "Personal", "Diary"))

    private val sentAnswers = mutableListOf<List<InterviewAnswer>>()
    private var responses = ArrayDeque<ResultData<WorkspaceInterviewResponse>>()
    private val created = mutableListOf<String>()
    private var createResult: ResultData<Unit> = ResultData.Complete(Unit)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = WorkspaceAssistantViewModel(
        repository = repository,
        api = { answers, _ ->
            sentAnswers += answers
            responses.removeFirstOrNull() ?: ResultData.Error()
        },
        userId = { USER },
        createWorkspace = { name ->
            created += name
            createResult
        },
        languageTags = { listOf("en") },
        now = { 1L },
    )

    private fun question(text: String) =
        ResultData.Complete(WorkspaceInterviewResponse(question = text, options = listOf("A", "B")))

    private val summary = ResultData.Complete(
        WorkspaceInterviewResponse(summary = "You run a company.", learned = listOf("Work"), workspaceName = "Acme")
    )

    private suspend fun TestScope.started(): WorkspaceAssistantViewModel {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.start(firstQuestion)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun `the interview asks until the AI sums up, then creates the workspace`() = runTest(testDispatcher) {
        responses += question("Who uses it?")
        responses += summary
        val viewModel = started()

        assertEquals(WorkspaceAssistantUiState.Asking(firstQuestion, 1), viewModel.state.value)

        viewModel.answer("Work")
        advanceUntilIdle()
        val asking = assertIs<WorkspaceAssistantUiState.Asking>(viewModel.state.value)
        assertEquals("Who uses it?", asking.question.text)
        assertEquals(2, asking.number)

        viewModel.answer("  My whole team  ")
        advanceUntilIdle()
        val result = assertIs<WorkspaceAssistantUiState.Summary>(viewModel.state.value)
        assertEquals("Acme", result.suggestedName)
        assertEquals(
            listOf(InterviewAnswer(firstQuestion.text, "Work"), InterviewAnswer("Who uses it?", "My whole team")),
            sentAnswers.last()
        )

        viewModel.create(" Acme Inc ")
        advanceUntilIdle()
        assertEquals(listOf("Acme Inc"), created)
        assertEquals(WorkspaceAssistantExit.CREATED, viewModel.exit.value)
        assertEquals(InterviewStatus.COMPLETED, repository.load(USER)?.status)
    }

    @Test
    fun `an interview left half way resumes at its question`() = runTest(testDispatcher) {
        responses += question("Who uses it?")
        started().answer("Diary")
        advanceUntilIdle()

        val again = viewModel()
        advanceUntilIdle()

        val asking = assertIs<WorkspaceAssistantUiState.Asking>(again.state.value)
        assertEquals("Who uses it?", asking.question.text)
        assertEquals(listOf(InterviewAnswer(firstQuestion.text, "Diary")), repository.load(USER)?.answers)
    }

    @Test
    fun `an interview closed while the AI thought asks it again`() = runTest(testDispatcher) {
        repository.save(USER, WorkspaceInterviewState(answers = listOf(InterviewAnswer("Q", "A"))))
        responses += summary

        val viewModel = viewModel()
        advanceUntilIdle()

        assertIs<WorkspaceAssistantUiState.Summary>(viewModel.state.value)
        assertEquals(listOf(InterviewAnswer("Q", "A")), sentAnswers.single())
    }

    @Test
    fun `a failure can be tried again`() = runTest(testDispatcher) {
        val viewModel = started()
        viewModel.answer("Work")
        advanceUntilIdle()
        assertEquals(WorkspaceAssistantUiState.Failed, viewModel.state.value)

        responses += summary
        viewModel.retry()
        advanceUntilIdle()
        assertIs<WorkspaceAssistantUiState.Summary>(viewModel.state.value)
        assertEquals(2, sentAnswers.size)
    }

    @Test
    fun `skipping is saved, and the next time starts from the welcome`() = runTest(testDispatcher) {
        val viewModel = started()
        viewModel.skip()
        advanceUntilIdle()

        assertEquals(WorkspaceAssistantExit.SKIPPED, viewModel.exit.value)
        assertEquals(InterviewStatus.SKIPPED, repository.load(USER)?.status)

        val again = viewModel()
        advanceUntilIdle()
        assertEquals(WorkspaceAssistantUiState.Welcome, again.state.value)
    }

    @Test
    fun `a workspace that can't be created leaves the summary with the error`() = runTest(testDispatcher) {
        responses += summary
        createResult = ResultData.Error()
        val viewModel = started()
        viewModel.answer("Work")
        advanceUntilIdle()

        viewModel.create("Acme")
        advanceUntilIdle()

        val result = assertIs<WorkspaceAssistantUiState.Summary>(viewModel.state.value)
        assertEquals(true, result.createFailed)
        assertNull(viewModel.exit.value)
    }

    @Test
    fun `starting over clears the interview`() = runTest(testDispatcher) {
        responses += summary
        val viewModel = started()
        viewModel.answer("Work")
        advanceUntilIdle()

        viewModel.startOver()
        advanceUntilIdle()

        assertEquals(WorkspaceAssistantUiState.Welcome, viewModel.state.value)
        assertEquals(emptyList(), repository.load(USER)?.answers)
    }

    @Test
    fun `names of 3 to 30 characters`() {
        assertEquals(false, WorkspaceAssistantViewModel.isValidName(" ab "))
        assertEquals(true, WorkspaceAssistantViewModel.isValidName("abc"))
        assertEquals(false, WorkspaceAssistantViewModel.isValidName("a".repeat(31)))
    }

    private companion object {
        const val USER = "user-1"
    }
}

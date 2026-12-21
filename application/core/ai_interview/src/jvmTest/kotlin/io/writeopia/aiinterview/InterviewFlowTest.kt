package io.writeopia.aiinterview

import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InterviewFlowTest {

    private val first = InterviewQuestion("What do you want?", emptyList())
    private val turns = ArrayDeque<ResultData<InterviewTurn<String>>>()
    private val sent = mutableListOf<List<InterviewAnswer>>()
    private val steps = mutableListOf<InterviewStep<String>>()
    private val saved = mutableListOf<InterviewProgress<String>>()

    private fun TestScope.flow() = InterviewFlow(
        scope = this,
        next = { answers ->
            sent += answers
            turns.removeFirstOrNull() ?: ResultData.Error()
        },
        onStep = { steps += it },
        onProgress = { saved += it },
    )

    private fun question(text: String): ResultData<InterviewTurn<String>> =
        ResultData.Complete(InterviewTurn.Question(InterviewQuestion(text, listOf("A", "B"))))

    @Test
    fun theFirstQuestionIsTheAppsOwnThenTheAiAsksUntilItConcludes() = runTest {
        turns.add(question("Who for?"))
        turns.add(ResultData.Complete(InterviewTurn.Conclusion("the brief")))
        val flow = flow()

        flow.start(first)
        assertEquals(InterviewStep.Asking(first, 1), flow.step)

        flow.answer("  A talk  ")
        assertEquals(InterviewStep.Thinking, flow.step)
        advanceUntilIdle()
        assertEquals("Who for?", assertIs<InterviewStep.Asking>(flow.step).question.text)
        assertEquals(2, (flow.step as InterviewStep.Asking).number)

        flow.answer("A")
        advanceUntilIdle()

        assertEquals(InterviewStep.Concluded("the brief"), flow.step)
        assertEquals(listOf(InterviewAnswer("What do you want?", "A talk")), sent.first())
        assertEquals(listOf("A talk", "A"), sent.last().map { it.answer })
        assertEquals("the brief", saved.last().result)
    }

    @Test
    fun emptyAndTooLongAnswersAreIgnored() = runTest {
        val flow = flow()
        flow.start(first)

        flow.answer("   ")
        flow.answer("x".repeat(InterviewFlow.MAX_ANSWER_LENGTH + 1))

        assertEquals(InterviewStep.Asking(first, 1), flow.step)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aFailureCanBeRetriedWithTheSameAnswers() = runTest {
        val flow = flow()
        flow.start(first)
        flow.answer("A talk")
        advanceUntilIdle()
        assertEquals(InterviewStep.Failed, flow.step)

        turns.add(question("Who for?"))
        flow.retry()
        advanceUntilIdle()

        assertIs<InterviewStep.Asking>(flow.step)
        assertEquals(sent[0], sent[1])
    }

    @Test
    fun aSavedInterviewResumesWhereItWas() = runTest {
        turns.add(question("Who for?"))
        val flow = flow()

        // Stopped after an answer, before the AI answered: it asks again.
        flow.resume(InterviewProgress(answers = listOf(InterviewAnswer("What do you want?", "A talk"))))
        advanceUntilIdle()
        assertEquals("Who for?", assertIs<InterviewStep.Asking>(flow.step).question.text)

        flow.resume(InterviewProgress(result = "done"))
        assertEquals(InterviewStep.Concluded("done"), flow.step)
    }

    @Test
    fun theConclusionCanBeChangedAndResetForgetsEverything() = runTest {
        turns.add(ResultData.Complete(InterviewTurn.Conclusion("draft")))
        val flow = flow()
        flow.start(first)
        flow.answer("A talk")
        advanceUntilIdle()

        flow.updateResult("edited")
        assertEquals(InterviewStep.Concluded("edited"), flow.step)
        assertEquals("edited", saved.last().result)

        flow.reset()
        assertEquals(InterviewStep.Idle, flow.step)
        assertNull(flow.progress.result)
        assertTrue(flow.progress.answers.isEmpty())
    }
}

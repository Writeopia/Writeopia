package io.writeopia.aiinterview

import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** A question of an interview and its options, the free-text option aside (the screen adds it). */
@Serializable
data class InterviewQuestion(
    val text: String,
    val options: List<String>,
)

/** What the AI answered to the interview so far: one more question, or what it concluded. */
sealed interface InterviewTurn<out R> {
    data class Question(val question: InterviewQuestion) : InterviewTurn<Nothing>

    data class Conclusion<R>(val result: R) : InterviewTurn<R>
}

/** Where an interview is, for its screen. */
sealed interface InterviewStep<out R> {
    /** Not started, or started over. */
    data object Idle : InterviewStep<Nothing>

    /** A question waiting for an answer; [number] counts from 1. */
    data class Asking(val question: InterviewQuestion, val number: Int) : InterviewStep<Nothing>

    /** The AI is deciding what comes next. */
    data object Thinking : InterviewStep<Nothing>

    /** The AI could not answer: [InterviewFlow.retry] asks again. */
    data object Failed : InterviewStep<Nothing>

    /** The AI concluded with [result]. */
    data class Concluded<R>(val result: R) : InterviewStep<R>
}

/** What an interview knows: the answers so far, the question waiting, and its conclusion once there. */
data class InterviewProgress<R>(
    val answers: List<InterviewAnswer> = emptyList(),
    val pendingQuestion: InterviewQuestion? = null,
    val result: R? = null,
)

/**
 * The question logic of the AI interviews (the workspace assistant, the presentation assistant).
 * The first question is the app's own ([start]); each answer goes with the ones before it to
 * [next], which asks the AI for another question or its conclusion. A failure can be retried.
 *
 * Every change of the interview goes to [onProgress] (to save it) and every step to [onStep], at
 * once, on the caller's thread, so a screen's state follows without waiting. [scope] runs the
 * calls to the AI.
 */
class InterviewFlow<R>(
    private val scope: CoroutineScope,
    private val next: suspend (answers: List<InterviewAnswer>) -> ResultData<InterviewTurn<R>>,
    private val onStep: (InterviewStep<R>) -> Unit,
    private val onProgress: (InterviewProgress<R>) -> Unit = {},
    private val maxAnswerLength: Int = MAX_ANSWER_LENGTH,
) {
    var progress: InterviewProgress<R> = InterviewProgress()
        private set

    var step: InterviewStep<R> = InterviewStep.Idle
        private set

    private var askJob: Job? = null

    /** The interview begins with the app's own [firstQuestion]. */
    fun start(firstQuestion: InterviewQuestion) {
        askJob?.cancel()
        change(InterviewProgress(pendingQuestion = firstQuestion))
        resume(progress)
    }

    /**
     * Goes on from a saved interview: at its question, at its conclusion, or by asking the AI when
     * it stopped after an answer. An empty one stays [InterviewStep.Idle].
     */
    fun resume(saved: InterviewProgress<R>) {
        askJob?.cancel()
        progress = saved
        val pending = saved.pendingQuestion
        val result = saved.result
        when {
            pending != null -> show(InterviewStep.Asking(pending, saved.answers.size + 1))
            result != null -> show(InterviewStep.Concluded(result))
            saved.answers.isNotEmpty() -> askNext()
            else -> show(InterviewStep.Idle)
        }
    }

    /**
     * An option, or the text the person wrote. Ignored unless a question is waiting, and when
     * empty or longer than [maxAnswerLength] (the backend refuses it, which would block the
     * interview).
     */
    fun answer(text: String) {
        val question = progress.pendingQuestion ?: return
        if (step !is InterviewStep.Asking) return
        val answer = text.trim()
        if (answer.isEmpty() || answer.length > maxAnswerLength) return

        change(progress.copy(answers = progress.answers + InterviewAnswer(question.text, answer), pendingQuestion = null))
        askNext()
    }

    fun retry() {
        if (step == InterviewStep.Failed) askNext()
    }

    /** Changes the conclusion (the person edited it); ignored before there is one. */
    fun updateResult(result: R) {
        if (step !is InterviewStep.Concluded) return
        change(progress.copy(result = result))
        show(InterviewStep.Concluded(result))
    }

    /** Forgets everything and stops any call to the AI; the interview is [InterviewStep.Idle]. */
    fun reset() {
        askJob?.cancel()
        change(InterviewProgress())
        show(InterviewStep.Idle)
    }

    /** Stops any call to the AI without changing the interview. */
    fun cancel() {
        askJob?.cancel()
    }

    private fun askNext() {
        askJob?.cancel()
        show(InterviewStep.Thinking)
        askJob = scope.launch {
            when (val result = next(progress.answers)) {
                is ResultData.Complete -> when (val turn = result.data) {
                    is InterviewTurn.Question -> {
                        change(progress.copy(pendingQuestion = turn.question))
                        show(InterviewStep.Asking(turn.question, progress.answers.size + 1))
                    }

                    is InterviewTurn.Conclusion -> {
                        change(progress.copy(result = turn.result))
                        show(InterviewStep.Concluded(turn.result))
                    }
                }

                else -> show(InterviewStep.Failed)
            }
        }
    }

    private fun change(value: InterviewProgress<R>) {
        progress = value
        onProgress(value)
    }

    private fun show(value: InterviewStep<R>) {
        step = value
        onStep(value)
    }

    companion object {
        /** What the backend takes for one answer (the MAX_TEXT_LENGTH of the interview prompts). */
        const val MAX_ANSWER_LENGTH = 2_000
    }
}

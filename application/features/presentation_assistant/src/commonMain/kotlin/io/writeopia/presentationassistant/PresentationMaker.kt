package io.writeopia.presentationassistant

import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.Flow

/** Which AI makes a presentation. */
enum class PresentationAi {
    /** The AI of the workspace, online. */
    CLOUD,

    /** The model running on this computer. */
    LOCAL,
}

/** The presentation the interview concluded with: its title and what it covers. */
data class PresentationBrief(val title: String, val brief: String)

/** A presentation made: its title and its public link. */
data class MadePresentation(
    val id: String,
    val title: String,
    /** Its public link; empty while private or on this computer only. */
    val url: String,
    val ai: PresentationAi = PresentationAi.CLOUD,
    /** The browser shows it already. */
    val isOpen: Boolean = false,
)

/**
 * An AI that can make a presentation. The wizard is the same for all of them: the first question,
 * the AI's own, the title and description to approve, then the making.
 */
interface PresentationMaker {
    val ai: PresentationAi

    /** The person must set it up before it can be used. */
    suspend fun needsSetup(): Boolean = false

    /** Called when the person picks it. */
    suspend fun prepare() = Unit

    /** Whether it can't take an answer this long; the first one may be a whole text to present. */
    fun isTooLong(answer: String, isFirst: Boolean): Boolean

    /** Another question, or the presentation the AI understood. The error's message is for the person. */
    suspend fun next(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>>

    /**
     * Makes what the person approved. The work starts at once and goes on when nobody follows the
     * [Making] anymore (the assistant was closed).
     */
    fun make(brief: PresentationBrief, answers: List<InterviewAnswer>): Making

    /** Where to open a presentation it made; null when it can't be opened now. */
    suspend fun linkOf(presentation: MadePresentation): String?

    interface Making {
        val updates: Flow<Update>

        /** The person started over: what is being made isn't wanted anymore. */
        fun stop()
    }

    sealed interface Update {
        /** What it is doing, in words for the person. */
        data class Working(val stage: String?) : Update

        data class Done(val presentation: MadePresentation) : Update

        data class Failed(val message: String?) : Update
    }
}

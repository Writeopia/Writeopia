package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceInterviewPromptTest {

    @Test
    fun thePromptHoldsTheInterviewAndTheLanguage() {
        val prompt = WorkspaceInterviewPrompt.build(
            listOf(InterviewAnswer("What are you using Writeopia for?", "Diary")),
            languages = listOf("pt-BR", "en")
        )

        assertTrue(prompt.contains("1. Question: What are you using Writeopia for?"))
        assertTrue(prompt.contains("Answer: Diary"))
        assertTrue(prompt.contains("\"pt-BR\""))
        assertTrue(prompt.contains("\"type\": \"question\""))
        assertFalse(prompt.contains("propose the workspace now"))
    }

    @Test
    fun sixAnswersMustConclude() {
        val five = List(5) { InterviewAnswer("Q$it", "A$it") }
        val six = List(6) { InterviewAnswer("Q$it", "A$it") }

        assertFalse(WorkspaceInterviewPrompt.mustConclude(five))
        assertTrue(WorkspaceInterviewPrompt.mustConclude(six))
        val prompt = WorkspaceInterviewPrompt.build(six, emptyList())
        assertTrue(prompt.contains("propose the workspace now"))
        assertFalse(prompt.contains("\"type\": \"question\""))
    }
}

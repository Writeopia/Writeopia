package io.writeopia.api.workspaceassistant

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceInterviewServiceTest {

    private val firstAnswer = InterviewAnswer("What are you using Writeopia for?", "Work. For my company")

    private fun serviceAnswering(vararg answers: String, prompts: MutableList<String> = mutableListOf()) =
        WorkspaceInterviewService { prompt, _ ->
            prompts += prompt
            AiGenerateResponse(response = answers[prompts.size - 1]) to TokenUsage(10, 5, 15)
        }

    @Test
    fun aQuestionComesBack() = runTest {
        val service = serviceAnswering("""{"type":"question","question":"What team?","options":["Sales","Engineering"]}""")

        val (response, usage) = service.next(WorkspaceInterviewRequest(listOf(firstAnswer), listOf("en")))

        assertEquals("What team?", response.question)
        assertEquals(15, usage.totalTokens)
    }

    @Test
    fun anUnreadableAnswerIsAskedOnceMore() = runTest {
        val prompts = mutableListOf<String>()
        val service = serviceAnswering(
            "not json",
            """{"type":"workspace","workspaceName":"Sales","folders":[{"name":"Clients"}]}""",
            prompts = prompts
        )

        val (response, usage) = service.next(WorkspaceInterviewRequest(listOf(firstAnswer)))

        assertEquals("Clients", response.structure?.folders?.single()?.name)
        assertEquals(2, prompts.size)
        assertTrue(prompts[1].contains("could not be read"))
        assertEquals(30, usage.totalTokens)
    }

    @Test
    fun twoUnreadableAnswersAreAnError() = runTest {
        val service = serviceAnswering("nope", "still nope")

        val (response, _) = service.next(WorkspaceInterviewRequest(listOf(firstAnswer)))

        assertNotNull(response.error)
        assertNull(response.question)
    }

    @Test
    fun afterSixAnswersOnlyTheWorkspaceIsAccepted() = runTest {
        val prompts = mutableListOf<String>()
        val service = serviceAnswering(
            """{"type":"question","question":"More?","options":["A","B"]}""",
            """{"type":"workspace","workspaceName":"Mine","folders":[{"name":"Notes"}]}""",
            prompts = prompts
        )
        val answers = List(6) { InterviewAnswer("Q$it", "A$it") }

        val (response, _) = service.next(WorkspaceInterviewRequest(answers))

        assertEquals("Mine", response.workspaceName)
        assertTrue(prompts[0].contains("propose the workspace now"))
        assertFalse(prompts[0].contains("\"type\": \"question\""))
    }

    @Test
    fun theModelErrorIsPassedOn() = runTest {
        val service = WorkspaceInterviewService { _, _ -> AiGenerateResponse(error = "down") to TokenUsage(0, 0, 0) }

        assertEquals("down", service.next(WorkspaceInterviewRequest(listOf(firstAnswer))).first.error)
    }

    @Test
    fun badRequestsAreRefused() {
        val service = serviceAnswering()

        assertNotNull(service.invalidReason(WorkspaceInterviewRequest(emptyList())))
        assertNotNull(service.invalidReason(WorkspaceInterviewRequest(List(11) { firstAnswer })))
        assertNotNull(service.invalidReason(WorkspaceInterviewRequest(listOf(InterviewAnswer("Q", " ")))))
        assertNotNull(service.invalidReason(WorkspaceInterviewRequest(listOf(InterviewAnswer("Q", "a".repeat(2_001))))))
        assertNull(service.invalidReason(WorkspaceInterviewRequest(listOf(firstAnswer))))
    }
}

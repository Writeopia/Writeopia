package io.writeopia.api.presentationassistant

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewRequest
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PresentationInterviewServiceTest {

    private val explanation = InterviewAnswer(
        "How would you like your presentation? Explain it to me.",
        "A talk about our new product for the sales team"
    )

    private fun serviceAnswering(vararg answers: String, prompts: MutableList<String> = mutableListOf()) =
        PresentationInterviewService { prompt, _ ->
            prompts += prompt
            AiGenerateResponse(response = answers[prompts.size - 1]) to TokenUsage(10, 5, 15)
        }

    @Test
    fun theExplanationLeadsToAQuestion() = runTest {
        val prompts = mutableListOf<String>()
        val service = serviceAnswering(
            """{"type":"question","question":"How long?","options":["5 slides","10 slides"]}""",
            prompts = prompts
        )

        val (response, usage) = service.next(PresentationInterviewRequest(listOf(explanation), listOf("pt-BR")))

        assertEquals("How long?", response.question)
        assertEquals(15, usage.totalTokens)
        assertTrue(prompts.single().contains("A talk about our new product"))
        assertTrue(prompts.single().contains("\"pt-BR\""))
    }

    @Test
    fun anUnreadableAnswerIsAskedOnceMore() = runTest {
        val prompts = mutableListOf<String>()
        val service = serviceAnswering(
            "nope",
            """{"type":"brief","title":"New product","brief":"Six slides for sales."}""",
            prompts = prompts
        )

        val (response, usage) = service.next(PresentationInterviewRequest(listOf(explanation)))

        assertEquals("Six slides for sales.", response.brief)
        assertTrue(prompts[1].contains("could not be read"))
        assertEquals(30, usage.totalTokens)
    }

    @Test
    fun afterFiveAnswersOnlyTheBriefIsAsked() = runTest {
        val prompts = mutableListOf<String>()
        val service = serviceAnswering(
            """{"type":"question","question":"More?","options":["Yes","No"]}""",
            """{"type":"question","question":"More?","options":["Yes","No"]}""",
            prompts = prompts
        )
        val answers = List(PresentationInterviewPrompt.MAX_ANSWERS) { explanation }

        val (response, _) = service.next(PresentationInterviewRequest(answers))

        assertNotNull(response.error)
        assertTrue(prompts.first().contains("write the brief now"))
        assertFalse(prompts.first().contains("\"type\": \"question\""))
    }

    @Test
    fun badRequestsAreRefusedBeforeTheModel() {
        val service = serviceAnswering()

        assertNotNull(service.invalidReason(PresentationInterviewRequest(emptyList())))
        assertNotNull(service.invalidReason(PresentationInterviewRequest(listOf(InterviewAnswer("Q", " ")))))
        assertNotNull(service.invalidReason(PresentationInterviewRequest(listOf(InterviewAnswer("Q", "a".repeat(2_001))))))
        assertNotNull(service.invalidReason(PresentationInterviewRequest(List(11) { explanation })))
        assertEquals(null, service.invalidReason(PresentationInterviewRequest(listOf(explanation))))
    }
}

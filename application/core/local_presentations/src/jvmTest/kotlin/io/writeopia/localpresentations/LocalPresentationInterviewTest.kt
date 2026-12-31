package io.writeopia.localpresentations

import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.structured.LocalAiUnreachableException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalPresentationInterviewTest {
    private val understood = """{"title":"A horta","brief":"Para os pais."}"""
    private val approved = garden.copy(title = "A horta", brief = "Para os pais.")

    private fun turn(next: String, question: String = "Para quem é?", known: String = "no") =
        """{"audienceKnown":"$known","goalKnown":"yes","pointsKnown":"yes","next":"$next",""" +
            """"question":"$question","options":["Pais","Alunos"]}"""

    private suspend fun next(model: FakeModel, answers: List<InterviewAnswer> = emptyList()) =
        LocalPresentationInterview(model).next(garden.copy(answers = answers))

    @Test
    fun asksThenGivesTheRequestWithTheAnswers() = runTest {
        assertEquals(
            InterviewTurn.Question(InterviewQuestion("Para quem é?", listOf("Pais", "Alunos"))),
            next(FakeModel(turn("ask")))
        )
        val answers = listOf(InterviewAnswer("Para quem é?", "Pais"))
        val model = FakeModel(turn("create", ""), understood)
        assertEquals(InterviewTurn.Conclusion(approved.copy(answers = answers)), next(model, answers))
        assertTrue("Para quem é?\n→ Pais" in model.requests[0].prompt)
    }

    @Test
    fun theModelDecidesHowManyQuestionsUpToEight() = runTest {
        val answers = List(LocalPresentationInterview.MAX_QUESTIONS) { InterviewAnswer("Pergunta $it?", "sim") }
        assertTrue(next(FakeModel(turn("ask")), answers.dropLast(1)) is InterviewTurn.Question)
        val model = FakeModel(understood)
        assertTrue(next(model, answers) is InterviewTurn.Conclusion)
        assertEquals(1, model.requests.size, "only the summary")
    }

    @Test
    fun stopsWhenItKnowsEnoughOrRepeatsItself() = runTest {
        assertEquals(InterviewTurn.Conclusion(approved), next(FakeModel(turn("ask", known = "yes"), understood)))
        val asked = listOf(InterviewAnswer("Para quem é?", "Pais"))
        assertTrue(next(FakeModel(turn("ask"), understood), asked) is InterviewTurn.Conclusion)
    }

    @Test
    fun unreadableAnswersDontStopThePerson() = runTest {
        val expected = garden.copy(title = garden.source, brief = garden.source)
        assertEquals(InterviewTurn.Conclusion(expected), next(FakeModel("{", "{", "{", "{")), "the person can still write it")
    }

    @Test
    fun saysWhenTheModelIsAway() = runTest {
        assertFailsWith<LocalAiUnreachableException> { next(FakeModel()) }
    }

    @Test
    fun thePresentationIsTheOneThePersonApproved() = runTest {
        val mine = garden.copy(title = "Título meu", brief = "Fala de 12 canteiros.")
        assertTrue("Título meu\nFala de 12 canteiros." in mine.context)
        assertFalse("Fala de 12 canteiros." in mine.texts, "the figures of the model aren't the person's")
        assertTrue("Fala de 12 canteiros." in mine.copy(isBriefChanged = true).texts)
        val deck = PresentationGenerator(FakeModel(NO_COUNT, OUTLINE), catalog).outline(mine, "d")
        assertEquals("Título meu", deck.title)
        assertEquals("Título meu", deck.slides[0].title)
    }
}

package io.writeopia.api.aiinterview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InterviewQuestionsTest {

    private fun parse(json: String, max: Int = 2_000) = InterviewJson.parseObject(json)?.let { InterviewQuestions.parse(it, max) }

    @Test
    fun theModelsOwnFreeTextOptionsAndDuplicatesAreDropped() {
        val question = assertNotNull(
            parse("""{"question":" Who? ","options":["Me","me","Other: describe","Outro","My team","Clients","Friends"]}""")
        )

        assertEquals("Who?", question.question)
        assertEquals(listOf("Me", "My team", "Clients", "Friends"), question.options)
    }

    @Test
    fun tooFewOptionsOrTooLongTextsAreRefused() {
        assertNull(parse("""{"question":"Who?","options":["Me","Something else"]}"""))
        assertNull(parse("""{"question":"${"q".repeat(30)}","options":["A","B"]}""", max = 20))
        assertNull(parse("""{"options":["A","B"]}"""))
    }

    @Test
    fun theTranscriptNumbersEachAnswer() {
        val transcript = InterviewRunner.transcript(
            listOf(
                io.writeopia.app.dto.ai.InterviewAnswer("First?", "One"),
                io.writeopia.app.dto.ai.InterviewAnswer("Second?", "Two"),
            )
        )

        assertTrue(transcript.startsWith("1. Question: First?"))
        assertTrue(transcript.contains("2. Question: Second?\n   Answer: Two"))
        assertEquals("(nothing yet)", InterviewRunner.transcript(emptyList()))
    }
}

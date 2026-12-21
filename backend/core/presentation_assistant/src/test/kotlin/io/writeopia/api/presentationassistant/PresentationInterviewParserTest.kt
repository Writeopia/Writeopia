package io.writeopia.api.presentationassistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PresentationInterviewParserTest {

    @Test
    fun aQuestionWithItsOptionsIsRead() {
        val response = assertNotNull(
            PresentationInterviewParser.parse(
                """{"type":"question","question":"Who is it for?","options":["My team","Investors","Other"]}""",
                mustConclude = false
            )
        )

        assertEquals("Who is it for?", response.question)
        // The app adds its own free-text option.
        assertEquals(listOf("My team", "Investors"), response.options)
    }

    @Test
    fun theBriefIsReadInsideCodeFences() {
        val response = assertNotNull(
            PresentationInterviewParser.parse(
                "```json\n{\"type\":\"brief\",\"title\":\"  Q3 results  \",\"brief\":\" Eight slides for the board. \"}\n```",
                mustConclude = false
            )
        )

        assertEquals("Q3 results", response.title)
        assertEquals("Eight slides for the board.", response.brief)
        assertNull(response.question)
    }

    @Test
    fun aLongBriefIsCut() {
        val response = assertNotNull(
            PresentationInterviewParser.parse(
                """{"type":"brief","title":"Deck","brief":"${"a".repeat(5_000)}"}""",
                mustConclude = true
            )
        )

        assertEquals(PresentationInterviewPrompt.MAX_BRIEF_LENGTH, response.brief?.length)
    }

    @Test
    fun aShortTitleIsKept() {
        val response = PresentationInterviewParser.parse("""{"type":"brief","title":" Q3 ","brief":"A deck"}""", false)

        assertEquals("Q3", response?.title)
    }

    @Test
    fun unusableAnswersAreRefused() {
        assertNull(PresentationInterviewParser.parse("not json", mustConclude = false))
        assertNull(PresentationInterviewParser.parse("""{"type":"question","question":"Who?","options":["A"]}""", false))
        assertNull(PresentationInterviewParser.parse("""{"type":"brief","title":"Deck","brief":" "}""", false))
        assertNull(PresentationInterviewParser.parse("""{"type":"brief","title":"  ","brief":"A deck"}""", false))
        // A question when the interview must end is not an answer.
        assertNull(
            PresentationInterviewParser.parse("""{"type":"question","question":"Who?","options":["A","B"]}""", true)
        )
    }
}

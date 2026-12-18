package io.writeopia.api.workspaceassistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkspaceInterviewParserTest {

    @Test
    fun aQuestionKeepsItsOptions() {
        val response = WorkspaceInterviewParser.parse(
            """{"type":"question","question":"Who will use it?","options":["Just me","My team"]}""",
            mustConclude = false
        )

        assertEquals("Who will use it?", response?.question)
        assertEquals(listOf("Just me", "My team"), response?.options)
        assertNull(response?.summary)
    }

    @Test
    fun theFreeTextOptionTheModelAddsIsDropped() {
        val response = WorkspaceInterviewParser.parse(
            """{"type":"question","question":"Q?","options":["A","B","Other","I would like to describe it"]}""",
            mustConclude = false
        )

        assertEquals(listOf("A", "B"), response?.options)
    }

    @Test
    fun atMostFourOptionsAndNoRepeats() {
        val response = WorkspaceInterviewParser.parse(
            """{"type":"question","question":"Q?","options":["A","a","B","C","D","E"]}""",
            mustConclude = false
        )

        assertEquals(listOf("A", "B", "C", "D"), response?.options)
    }

    @Test
    fun aQuestionWithOneOptionIsRefused() {
        assertNull(
            WorkspaceInterviewParser.parse(
                """{"type":"question","question":"Q?","options":["A","Other"]}""",
                mustConclude = false
            )
        )
    }

    @Test
    fun aQuestionWhenTheInterviewMustConcludeIsRefused() {
        assertNull(
            WorkspaceInterviewParser.parse(
                """{"type":"question","question":"Q?","options":["A","B"]}""",
                mustConclude = true
            )
        )
    }

    @Test
    fun aSummaryInCodeFences() {
        val response = WorkspaceInterviewParser.parse(
            "```json\n" +
                """{"type":"summary","summary":"You will plan trips.","learned":["Trips"," ",""],"workspaceName":"Travel plans and journeys of the family"}""" +
                "\n```",
            mustConclude = true
        )

        assertEquals("You will plan trips.", response?.summary)
        assertEquals(listOf("Trips"), response?.learned)
        assertEquals("Travel plans and journeys of t", response?.workspaceName)
        assertNull(response?.question)
    }

    @Test
    fun notJsonIsRefused() {
        assertNull(WorkspaceInterviewParser.parse("Sure! What do you use it for?", mustConclude = false))
        assertNull(WorkspaceInterviewParser.parse("""{"type":"summary"}""", mustConclude = false))
        assertNull(WorkspaceInterviewParser.parse(null, mustConclude = false))
    }
}

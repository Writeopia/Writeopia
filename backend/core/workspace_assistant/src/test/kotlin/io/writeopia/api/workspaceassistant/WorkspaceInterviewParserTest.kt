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
        assertNull(response?.structure)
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
    fun aWorkspaceInCodeFences() {
        val response = WorkspaceInterviewParser.parse(
            "```json\n" +
                """{"type":"workspace","workspaceName":"Travel plans and journeys of the family",""" +
                """"folders":[{"name":"Trips","folders":[{"name":"2027"}],"documents":[{"title":"Packing list",""" +
                """"blocks":[{"type":"check","text":"Passport"},{"type":"weird","text":"Notes"}]}]},""" +
                """{"name":"Tutorials"}],"documents":[]}""" +
                "\n```",
            mustConclude = true
        )

        val structure = response?.structure
        assertEquals("Travel plans and journeys of t", response?.workspaceName)
        assertEquals(listOf("Trips"), structure?.folders?.map { it.name })
        assertEquals("2027", structure?.folders?.single()?.folders?.single()?.name)
        val blocks = structure?.folders?.single()?.documents?.single()?.blocks
        assertEquals(listOf("check", "text"), blocks?.map { it.type })
        assertNull(response?.question)
    }

    @Test
    fun anEmptyWorkspaceIsRefused() {
        assertNull(
            WorkspaceInterviewParser.parse("""{"type":"workspace","folders":[{"name":" "}]}""", mustConclude = true)
        )
    }

    @Test
    fun notJsonIsRefused() {
        assertNull(WorkspaceInterviewParser.parse("Sure! What do you use it for?", mustConclude = false))
        assertNull(WorkspaceInterviewParser.parse("""{"type":"workspace","folders":"none"}""", mustConclude = false))
        assertNull(WorkspaceInterviewParser.parse(null, mustConclude = false))
    }

    @Test
    fun tooLongAQuestionOrOptionIsRefused() {
        val long = "a".repeat(WorkspaceInterviewPrompt.MAX_TEXT_LENGTH + 1)

        assertNull(WorkspaceInterviewParser.parse("""{"type":"question","question":"$long","options":["A","B"]}""", false))
        // An option too long is dropped, and two are still needed.
        assertNull(WorkspaceInterviewParser.parse("""{"type":"question","question":"Q?","options":["A","$long"]}""", false))
        assertEquals(
            listOf("A", "B"),
            WorkspaceInterviewParser.parse("""{"type":"question","question":"Q?","options":["A","$long","B"]}""", false)?.options
        )
    }
}

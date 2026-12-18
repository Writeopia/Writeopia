package io.writeopia.workspaceassistant

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KtorWorkspaceInterviewApiTest {

    private var sentBody = ""

    private fun api(status: HttpStatusCode, body: String) = KtorWorkspaceInterviewApi(
        clientProvider = {
            HttpClient(
                MockEngine { request ->
                    sentBody = (request.body as TextContent).text
                    respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            ) { install(ContentNegotiation) { json() } }
        },
        baseUrl = "https://api.test"
    )

    @Test
    fun aQuestionComesBack() = runTest {
        val result = api(HttpStatusCode.OK, """{"question":"Who?","options":["Me","Team"]}""")
            .next(listOf(InterviewAnswer("Q", "A")), listOf("pt-BR"))

        assertEquals("Who?", assertIs<ResultData.Complete<WorkspaceInterviewResponse>>(result).data.question)
        assertTrue(sentBody.contains("\"languages\":[\"pt-BR\"]"))
    }

    @Test
    fun anErrorStatusIsAnErrorWithTheMessage() = runTest {
        val result = api(HttpStatusCode.TooManyRequests, """{"error":"Monthly quota exceeded"}""")
            .next(listOf(InterviewAnswer("Q", "A")), emptyList())

        assertEquals("Monthly quota exceeded", assertIs<ResultData.Error<*>>(result).exception?.message)
    }

    @Test
    fun theWorkspaceIsCreatedWithItsStructure() = runTest {
        val result = api(HttpStatusCode.Created, """{"workspaceId":"ws-1"}""")
            .create("Acme", WorkspaceStructure(folders = listOf(FolderTemplate("Clients"))))

        assertEquals("ws-1", assertIs<ResultData.Complete<String>>(result).data)
        assertTrue(sentBody.contains("\"name\":\"Acme\""))
        assertTrue(sentBody.contains("\"Clients\""))
    }

    @Test
    fun aRefusedWorkspaceIsAnError() = runTest {
        val result = api(HttpStatusCode.BadRequest, """{"error":"The name must have 3 to 30 characters"}""")
            .create("ab", WorkspaceStructure())

        assertEquals("The name must have 3 to 30 characters", assertIs<ResultData.Error<*>>(result).exception?.message)
    }
}

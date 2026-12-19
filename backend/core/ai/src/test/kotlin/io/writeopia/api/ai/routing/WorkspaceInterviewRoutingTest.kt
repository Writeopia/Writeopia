package io.writeopia.api.ai.routing

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.ai.configureTestPersistence
import io.writeopia.api.ai.repository.getAiUsageSummary
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.workspaceassistant.WorkspaceInterviewService
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewRequest
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewResponse
import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.TemplateBlock
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.tutorials.Tutorials
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import io.writeopia.api.workspaceassistant.WorkspaceFromInterviewService
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class WorkspaceInterviewRoutingTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val secret = "interview-test-secret"

    private lateinit var db: WriteopiaDbBackend
    private val userId = "interview-user-${UUID.randomUUID()}"
    private val freeUserId = "interview-free-user-${UUID.randomUUID()}"

    private var answer: AiGenerateResponse =
        AiGenerateResponse(response = """{"type":"question","question":"Who uses it?","options":["Me","My team"]}""")

    private val service = WorkspaceInterviewService { _, _ -> answer to TokenUsage(100, 20, 150) }

    private val request = WorkspaceInterviewRequest(
        answers = listOf(InterviewAnswer("What are you using Writeopia for?", "Work. For my company")),
        languages = listOf("en")
    )

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        listOf(userId to "PREMIUM", freeUserId to "FREE").forEach { (id, accountType) ->
            db.userEntityQueries.insertUser(
                id = id,
                name = "Interview User",
                username = "interview-user-$id",
                created_at = System.currentTimeMillis(),
                email = "$id@example.com",
                password = "hashedpassword",
                salt = "salt",
                confirmation_code = null,
                confirmation_code_expiry = null,
                account_type = accountType,
                status = "ACTIVE"
            )
        }
    }

    @AfterTest
    fun tearDown() {
        db.userEntityQueries.deleteUser(userId)
        db.userEntityQueries.deleteUser(freeUserId)
        db.aiUsageEntityQueries.deleteOldRecords(Long.MAX_VALUE)
    }

    private fun ApplicationTestBuilder.setUpApp() {
        application {
            install(ContentNegotiation) { json() }
            install(Authentication) {
                jwt("auth-jwt") {
                    verifier(JWT.require(Algorithm.HMAC256(secret)).build())
                    validate { credential -> JWTPrincipal(credential.payload) }
                }
            }
            routing {
                workspaceInterviewRoute(service, debugMode = false, writeopiaDb = db)
            }
        }
    }

    private fun token(id: String = userId): String =
        JWT.create().withClaim("userId", id).sign(Algorithm.HMAC256(secret))

    private suspend fun ApplicationTestBuilder.send(body: String, id: String? = userId) =
        client.post("/${EndPoints.aiWorkspaceInterview()}") {
            if (id != null) header(HttpHeaders.Authorization, "Bearer ${token(id)}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    @Test
    fun `the next question comes back and the tokens are charged`() = testApplication {
        setUpApp()

        val response = send(json.encodeToString(request))

        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        val body = json.decodeFromString<WorkspaceInterviewResponse>(response.bodyAsText())
        assertEquals("Who uses it?", body.question)
        assertEquals(listOf("Me", "My team"), body.options)
        // The provider's total, thinking tokens included, not input + output.
        assertEquals(150, db.getAiUsageSummary(userId, 0, Long.MAX_VALUE).totalTokens)
    }

    @Test
    fun `the proposed workspace comes back`() = testApplication {
        setUpApp()
        answer = AiGenerateResponse(
            response = """{"type":"workspace","workspaceName":"Company","folders":[{"name":"Clients"},{"name":"Meetings"}]}"""
        )

        val body = json.decodeFromString<WorkspaceInterviewResponse>(send(json.encodeToString(request)).bodyAsText())

        assertEquals(listOf("Clients", "Meetings"), body.structure?.folders?.map { it.name })
        assertEquals("Company", body.workspaceName)
    }

    @Test
    fun `the workspace is created with its folders, templates and the tutorials folder`() = testApplication {
        setUpApp()
        val structure = WorkspaceStructure(
            folders = listOf(
                FolderTemplate(
                    "Clients",
                    folders = listOf(FolderTemplate("Archive")),
                    documents = listOf(DocumentTemplate("Client brief", listOf(TemplateBlock("heading", "Goals"))))
                ),
                FolderTemplate("Tutorials"),
            ),
        )

        val response = client.post("/${EndPoints.aiWorkspaceInterviewCreate()}") {
            header(HttpHeaders.Authorization, "Bearer ${token(freeUserId)}")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateWorkspaceFromInterviewRequest(" Company ", structure)))
        }

        assertEquals(HttpStatusCode.Created, response.status, response.bodyAsText())
        val workspaceId = assertNotNull(
            json.decodeFromString<CreateWorkspaceFromInterviewResponse>(response.bodyAsText()).workspaceId
        )

        val workspace = db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOne()
        assertEquals("Company", workspace.name)

        val folders = db.folderEntityQueries.selectByWorkspace(workspaceId).executeAsList()
        assertEquals(setOf("Tutorials", "Clients", "Archive"), folders.map { it.title }.toSet())
        val clients = folders.single { it.title == "Clients" }
        assertEquals("root", clients.parent_id)
        assertEquals(clients.id, folders.single { it.title == "Archive" }.parent_id)

        val tutorialsFolder = folders.single { it.title == "Tutorials" }
        val tutorials = db.documentEntityQueries.selectByParentIdAndWorkspace(tutorialsFolder.id, workspaceId).executeAsList()
        assertEquals(Tutorials.allTutorialsDocuments().count(), tutorials.size)

        val brief = db.documentEntityQueries.selectByParentIdAndWorkspace(clients.id, workspaceId).executeAsList()
        assertEquals(listOf("Client brief"), brief.map { it.title })
        // Nothing lands at the top of the workspace but the folders.
        assertEquals(emptyList(), db.documentEntityQueries.selectByParentIdAndWorkspace("root", workspaceId).executeAsList())
    }

    @Test
    fun `a creation that fails leaves nothing behind`() {
        var failedId: String? = null
        val creator = WorkspaceFromInterviewService(db, beforeCommit = { id ->
            failedId = id
            error("The database went away")
        })
        val structure = WorkspaceStructure(
            folders = listOf(FolderTemplate("Clients", documents = listOf(DocumentTemplate("Brief")))),
        )

        assertFailsWith<IllegalStateException> { creator.create(freeUserId, "Company", structure) }

        val workspaceId = assertNotNull(failedId)
        assertNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
        assertEquals(emptyList(), db.workspaceEntityQueries.getWorkspacesByUserId(freeUserId).executeAsList())
        assertEquals(emptyList(), db.folderEntityQueries.selectByWorkspace(workspaceId).executeAsList())
        assertNull(db.workspaceTutorialStatusQueries.getTutorialStatus(workspaceId, freeUserId).executeAsOneOrNull())
    }

    @Test
    fun `a workspace needs a name of 3 to 30 characters and a session`() = testApplication {
        setUpApp()
        val body = { name: String -> json.encodeToString(CreateWorkspaceFromInterviewRequest(name, WorkspaceStructure())) }

        val short = client.post("/${EndPoints.aiWorkspaceInterviewCreate()}") {
            header(HttpHeaders.Authorization, "Bearer ${token()}")
            contentType(ContentType.Application.Json)
            setBody(body(" ab "))
        }
        assertEquals(HttpStatusCode.BadRequest, short.status)

        val anonymous = client.post("/${EndPoints.aiWorkspaceInterviewCreate()}") {
            contentType(ContentType.Application.Json)
            setBody(body("Company"))
        }
        assertEquals(HttpStatusCode.Unauthorized, anonymous.status)
    }

    @Test
    fun `a free account, no session and bad bodies are refused`() = testApplication {
        setUpApp()

        assertEquals(HttpStatusCode.Forbidden, send(json.encodeToString(request), freeUserId).status)
        assertEquals(HttpStatusCode.Unauthorized, send(json.encodeToString(request), null).status)
        assertEquals(HttpStatusCode.BadRequest, send("""{"nope": 1}""").status)
        assertEquals(
            HttpStatusCode.BadRequest,
            send(json.encodeToString(WorkspaceInterviewRequest(answers = emptyList()))).status
        )
    }

    @Test
    fun `a model failure answers 503 with the error`() = testApplication {
        setUpApp()
        answer = AiGenerateResponse(error = "GenAI is down")

        val response = send(json.encodeToString(request))

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertNotNull(json.decodeFromString<WorkspaceInterviewResponse>(response.bodyAsText()).error)
    }
}

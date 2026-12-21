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
import io.writeopia.api.presentationassistant.PresentationInterviewService
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewRequest
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PresentationInterviewRoutingTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val secret = "presentation-interview-test-secret"

    private lateinit var db: WriteopiaDbBackend
    private val userId = "presentation-user-${UUID.randomUUID()}"
    private val freeUserId = "presentation-free-user-${UUID.randomUUID()}"

    private var answer: AiGenerateResponse =
        AiGenerateResponse(response = """{"type":"question","question":"Who is it for?","options":["Team","Clients"]}""")

    private val service = PresentationInterviewService { _, _ -> answer to TokenUsage(100, 20, 150) }

    private val request = PresentationInterviewRequest(
        answers = listOf(InterviewAnswer("How would you like your presentation? Explain it to me.", "Our Q3 results")),
        languages = listOf("en")
    )

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        listOf(userId to "PREMIUM", freeUserId to "FREE").forEach { (id, accountType) ->
            db.userEntityQueries.insertUser(
                id = id,
                name = "Presentation User",
                username = "presentation-user-$id",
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
                presentationInterviewRoute(service, debugMode = false, writeopiaDb = db)
            }
        }
    }

    private fun token(id: String): String = JWT.create().withClaim("userId", id).sign(Algorithm.HMAC256(secret))

    private suspend fun ApplicationTestBuilder.send(body: String, id: String? = userId) =
        client.post("/${EndPoints.aiPresentationInterview()}") {
            if (id != null) header(HttpHeaders.Authorization, "Bearer ${token(id)}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private fun body(text: String) = json.decodeFromString<PresentationInterviewResponse>(text)

    @Test
    fun `the next question comes back and the tokens are charged`() = testApplication {
        setUpApp()

        val response = send(json.encodeToString(request))

        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        val body = body(response.bodyAsText())
        assertEquals("Who is it for?", body.question)
        assertEquals(listOf("Team", "Clients"), body.options)
        assertEquals(150, db.getAiUsageSummary(userId, 0, Long.MAX_VALUE).totalTokens)
    }

    @Test
    fun `the brief comes back`() = testApplication {
        setUpApp()
        answer = AiGenerateResponse(response = """{"type":"brief","title":"Q3 results","brief":"Eight slides for the board."}""")

        val body = body(send(json.encodeToString(request)).bodyAsText())

        assertEquals("Q3 results", body.title)
        assertEquals("Eight slides for the board.", body.brief)
        assertNull(body.question)
    }

    @Test
    fun `a free account, no session, a bad request and an AI failure are refused`() = testApplication {
        setUpApp()

        assertEquals(HttpStatusCode.Forbidden, send(json.encodeToString(request), id = freeUserId).status)
        assertEquals(HttpStatusCode.Unauthorized, send(json.encodeToString(request), id = null).status)
        assertEquals(
            HttpStatusCode.BadRequest,
            send(json.encodeToString(PresentationInterviewRequest(answers = emptyList()))).status
        )
        assertEquals(HttpStatusCode.BadRequest, send("{not json").status)

        answer = AiGenerateResponse(response = null, error = "Gemini is down")
        val failed = send(json.encodeToString(request))
        assertEquals(HttpStatusCode.ServiceUnavailable, failed.status)
        assertNotNull(body(failed.bodyAsText()).error)
    }
}

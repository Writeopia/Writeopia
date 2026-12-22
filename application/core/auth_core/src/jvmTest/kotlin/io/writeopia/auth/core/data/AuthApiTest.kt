package io.writeopia.auth.core.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sdk.serialization.data.auth.GoogleLoginRequest
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AuthApiTest {

    private val testJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun `enableUser should call correct endpoint with admin key header`() = runTest {
        var capturedRequest: io.ktor.client.request.HttpRequestData? = null

        val mockEngine = MockEngine { request ->
            capturedRequest = request
            respond(
                content = "User enabled",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.enableUser("test@example.com", "my-admin-key")

        assertIs<ResultData.Complete<Unit>>(result)

        // Verify the request
        val request = capturedRequest!!
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://api.example.com/api/auth/admin/enable-user", request.url.toString())
        assertEquals("my-admin-key", request.headers["X-Admin-Key"])

        // Verify the body contains the email
        val bodyBytes = request.body.toByteArray()
        val bodyString = bodyBytes.decodeToString()
        assertTrue(bodyString.contains("test@example.com"))
    }

    @Test
    fun `enableUser should return Complete on success`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "User enabled",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.enableUser("test@example.com", "admin-key")

        assertIs<ResultData.Complete<Unit>>(result)
    }

    @Test
    fun `enableUser should return Error on non-success status`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "Unauthorized",
                status = HttpStatusCode.Unauthorized,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.enableUser("test@example.com", "wrong-key")

        assertIs<ResultData.Error<Unit>>(result)
    }

    @Test
    fun `enableUser should return Error on network exception`() = runTest {
        val mockEngine = MockEngine {
            throw java.io.IOException("Network error")
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.enableUser("test@example.com", "admin-key")

        assertIs<ResultData.Error<Unit>>(result)
    }

    @Test
    fun `enableUser should send correct JSON body`() = runTest {
        var capturedBody: String? = null

        val mockEngine = MockEngine { request ->
            capturedBody = request.body.toByteArray().decodeToString()
            respond(
                content = "User enabled",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        authApi.enableUser("user@test.com", "key123")

        // Verify the JSON body
        val expectedBody = """{"email":"user@test.com"}"""
        assertEquals(expectedBody, capturedBody)
    }

    @Test
    fun `register should return Complete on success`() = runTest {
        var capturedRequest: io.ktor.client.request.HttpRequestData? = null
        val jsonContent = """
            {
                "writeopiaUser": {
                    "id": "user-1",
                    "name": "Alice",
                    "username": "alice",
                    "email": "alice@test.com",
                    "enabled": true
                },
                "emailConfirmationRequired": false,
                "accessToken": "access",
                "refreshToken": "refresh"
            }
        """.trimIndent()

        val mockEngine = MockEngine { request ->
            capturedRequest = request
            respond(
                content = jsonContent,
                status = HttpStatusCode.Created,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.register("Alice", "alice@test.com", "MyWorkspace", "password123", "alice", "123456", "v1")

        assertIs<ResultData.Complete<*>>(result)

        val request = capturedRequest!!
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://api.example.com/api/auth/register", request.url.toString())

        val bodyString = request.body.toByteArray().decodeToString()
        assertTrue(bodyString.contains(""""username":"alice""""))
        assertTrue(bodyString.contains(""""email":"alice@test.com""""))
        assertTrue(bodyString.contains(""""name":"Alice""""))
        assertTrue(bodyString.contains(""""workspaceName":"MyWorkspace""""))
        assertTrue(bodyString.contains(""""verificationCode":"123456""""))
        assertTrue(bodyString.contains(""""acceptedLegalVersion":"v1""""))
    }

    @Test
    fun `register should return Error with validation message on plain-text 400 failure`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "Workspace name must be 3-30 characters",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val authApi = AuthApi(client, "https://api.example.com")
        val result = authApi.register("Alice", "alice@test.com", "W", "password123", "alice", "123456", "v1")

        assertIs<ResultData.Error<*>>(result)
        assertEquals("Workspace name must be 3-30 characters", (result as ResultData.Error).exception?.message)
    }

    @Test
    fun `isUsernameAvailable should read the availability`() = runTest {
        var capturedUrl: String? = null
        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            respond(
                content = """{"available": false}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val client = HttpClient(mockEngine) {
            install(ContentNegotiation) {
                json(testJson)
            }
        }

        val result = AuthApi(client, "https://api.example.com").isUsernameAvailable("ana")

        assertEquals(ResultData.Complete(false), result)
        assertEquals("https://api.example.com/api/auth/username/available?username=ana", capturedUrl)
    }

    private val authResponseJson = """
        {
            "accessToken": "access-1",
            "refreshToken": "refresh-1",
            "writeopiaUser": {"id": "user-1", "name": "Alice", "email": "alice@test.com"},
            "enabled": true
        }
    """.trimIndent()

    private fun clientWith(engine: MockEngine) = HttpClient(engine) {
        install(ContentNegotiation) { json(testJson) }
    }

    @Test
    fun `loginWithGoogle should post the id token to the google endpoint`() = runTest {
        var capturedRequest: io.ktor.client.request.HttpRequestData? = null
        val mockEngine = MockEngine { request ->
            capturedRequest = request
            respond(
                content = authResponseJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogle(GoogleLoginRequest(idToken = "google-id-token"))

        val complete = assertIs<ResultData.Complete<AuthResponse>>(result)
        assertEquals("access-1", complete.data.accessToken)
        assertEquals("user-1", complete.data.writeopiaUser.id)

        val request = capturedRequest!!
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://api.example.com/api/auth/login/google", request.url.toString())
        val body = request.body.toByteArray().decodeToString()
        assertTrue(body.contains(""""idToken":"google-id-token""""))
    }

    @Test
    fun `loginWithGoogle should send the auth code fields`() = runTest {
        var capturedBody: String? = null
        val mockEngine = MockEngine { request ->
            capturedBody = request.body.toByteArray().decodeToString()
            respond(
                content = authResponseJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        authApi.loginWithGoogle(
            GoogleLoginRequest(
                code = "code-1",
                codeVerifier = "verifier-1",
                redirectUri = "http://127.0.0.1:4242/callback",
                clientId = "desktop-client"
            )
        )

        val body = capturedBody!!
        assertTrue(body.contains(""""code":"code-1""""))
        assertTrue(body.contains(""""codeVerifier":"verifier-1""""))
        assertTrue(body.contains(""""redirectUri":"http://127.0.0.1:4242/callback""""))
        assertTrue(body.contains(""""clientId":"desktop-client""""))
    }

    @Test
    fun `loginWithGoogleWeb should post to the web endpoint`() = runTest {
        var capturedUrl: String? = null
        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            respond(
                content = authResponseJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogleWeb(GoogleLoginRequest(code = "c", redirectUri = "o", clientId = "w"))

        assertIs<ResultData.Complete<*>>(result)
        assertEquals("https://api.example.com/api/auth/login/google/web", capturedUrl)
    }

    @Test
    fun `loginWithGoogle should map 403 to AccountDeletionPendingException`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "Account is being deleted",
                status = HttpStatusCode.Forbidden,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogle(GoogleLoginRequest(idToken = "t"))

        val error = assertIs<ResultData.Error<AuthResponse>>(result)
        assertIs<AccountDeletionPendingException>(error.exception)
    }

    @Test
    fun `loginWithGoogle should return Error with server message on 401`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "Invalid Google token",
                status = HttpStatusCode.Unauthorized,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogle(GoogleLoginRequest(idToken = "bad"))

        val error = assertIs<ResultData.Error<AuthResponse>>(result)
        assertEquals("Invalid Google token", error.exception?.message)
    }

    @Test
    fun `loginWithGoogle should map 422 to GoogleSignUpRequiredException`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"idToken":"verified","email":"ana@example.com","name":"Ana","suggestedUsername":"ana"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogle(GoogleLoginRequest(idToken = "t"))

        val error = assertIs<ResultData.Error<AuthResponse>>(result)
        val signUp = assertIs<GoogleSignUpRequiredException>(error.exception)
        assertEquals("verified", signUp.details.idToken)
        assertEquals("ana", signUp.details.suggestedUsername)
    }

    @Test
    fun `loginWithGoogle with a username should map 409 to UsernameTakenException`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = "Username taken",
                status = HttpStatusCode.Conflict,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithGoogle(GoogleLoginRequest(idToken = "t", username = "ana"))

        val error = assertIs<ResultData.Error<AuthResponse>>(result)
        assertIs<UsernameTakenException>(error.exception)
    }

    @Test
    fun `loginWithApple should post the relayed answer to the native route`() = runTest {
        var capturedUrl = ""
        var capturedBody = ""
        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedBody = request.body.toByteArray().decodeToString()
            respond(
                content = """
                    {"accessToken":"a","refreshToken":"r","enabled":true,
                     "writeopiaUser":{"id":"u1","name":"Ana","email":"ana@example.com"}}
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithApple(
            AppleLoginRequest(identityToken = "id-token", authorizationCode = "code", nonce = "raw", name = "Ana Silva")
        )

        assertIs<ResultData.Complete<AuthResponse>>(result)
        assertEquals("https://api.example.com/api/auth/login/apple", capturedUrl)
        val body = Json.parseToJsonElement(capturedBody).jsonObject
        assertEquals("id-token", body["identityToken"]?.jsonPrimitive?.content)
        assertEquals("code", body["authorizationCode"]?.jsonPrimitive?.content)
        assertEquals("raw", body["nonce"]?.jsonPrimitive?.content)
        assertEquals("Ana Silva", body["name"]?.jsonPrimitive?.content)
    }

    @Test
    fun `loginWithApple should map 422 to AppleSignUpRequiredException`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"signUpToken":"sign-up","email":"x@privaterelay.appleid.com","name":"Ana","suggestedUsername":"ana"}""",
                status = HttpStatusCode.UnprocessableEntity,
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        }

        val authApi = AuthApi(clientWith(mockEngine), "https://api.example.com")
        val result = authApi.loginWithApple(AppleLoginRequest(identityToken = "t", nonce = "n"))

        val error = assertIs<ResultData.Error<AuthResponse>>(result)
        val signUp = assertIs<AppleSignUpRequiredException>(error.exception)
        assertEquals("sign-up", signUp.details.signUpToken)
        assertEquals("ana", signUp.details.suggestedUsername)
    }

    @Test
    fun `loginWithApple should map 403 and 409 like the Google sign-in`() = runTest {
        fun api(status: HttpStatusCode) = AuthApi(
            clientWith(MockEngine { respond(content = "", status = status) }),
            "https://api.example.com"
        )

        val deleting = api(HttpStatusCode.Forbidden).loginWithApple(AppleLoginRequest(identityToken = "t", nonce = "n"))
        assertIs<AccountDeletionPendingException>(assertIs<ResultData.Error<AuthResponse>>(deleting).exception)

        val taken = api(HttpStatusCode.Conflict).loginWithApple(
            AppleLoginRequest(signUpToken = "s", username = "ana", acceptedLegalVersion = "1")
        )
        assertIs<UsernameTakenException>(assertIs<ResultData.Error<AuthResponse>>(taken).exception)

        val refused = api(HttpStatusCode.Unauthorized).loginWithApple(AppleLoginRequest(identityToken = "t", nonce = "n"))
        assertEquals("Apple login failed", assertIs<ResultData.Error<AuthResponse>>(refused).exception?.message)
    }
}

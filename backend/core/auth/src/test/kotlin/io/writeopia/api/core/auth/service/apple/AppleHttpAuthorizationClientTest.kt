package io.writeopia.api.core.auth.service.apple

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import io.writeopia.api.core.auth.models.AppleTokenException
import kotlinx.coroutines.runBlocking
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppleHttpAuthorizationClientTest {

    private val keyPair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()
    private val issuedAt = Instant.parse("2026-12-19T10:00:00Z")

    private fun client(
        redirectUris: Map<String, String> = emptyMap(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) =
        AppleHttpAuthorizationClient(
            teamId = "TEAM123456",
            keyId = "KEY1234567",
            privateKey = keyPair.private as ECPrivateKey,
            redirectUris = redirectUris,
            client = HttpClient(MockEngine(handler)),
            baseUrl = "https://apple.example",
            now = { issuedAt },
        )

    private suspend fun HttpRequestData.form() =
        (body as OutgoingContent.ByteArrayContent).bytes().decodeToString().parseUrlEncodedParameters()

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test
    fun `the client secret is an ES256 JWT of our team and key for the client`() {
        val secret = client { json("{}") }.clientSecret("io.writeopia.WriteopiaNative")

        val jwt = JWT.require(Algorithm.ECDSA256(keyPair.public as ECPublicKey, null))
            .withIssuer("TEAM123456")
            .withAudience("https://appleid.apple.com")
            .withSubject("io.writeopia.WriteopiaNative")
            .acceptExpiresAt(Long.MAX_VALUE / 1000) // Fixed clock in the past.
            .build()
            .verify(secret)
        assertEquals("KEY1234567", jwt.keyId)
        assertEquals("ES256", jwt.algorithm)
        assertEquals(issuedAt, jwt.issuedAtAsInstant)
        assertEquals(issuedAt.plusSeconds(300), jwt.expiresAtAsInstant)
    }

    /** An ID token as Apple sends it with the refresh token; the client reads it, not verifies it. */
    private fun idToken(
        subject: String? = "001234.sub",
        audience: String = "io.writeopia.WriteopiaNative",
        issuer: String = "https://appleid.apple.com",
    ) = JWT.create().withIssuer(issuer).withAudience(audience).apply { if (subject != null) withSubject(subject) }
        .sign(Algorithm.HMAC256("unchecked"))

    private fun tokenResponse(idToken: String? = idToken()) =
        """{"access_token":"a","refresh_token":"r-123",${idToken?.let { "\"id_token\":\"$it\"," } ?: ""}"token_type":"Bearer"}"""

    @Test
    fun `exchange posts the code and returns the refresh token with its subject`() = runBlocking {
        var captured: HttpRequestData? = null
        val client = client { request ->
            captured = request
            json(tokenResponse())
        }

        assertEquals(AppleGrant("r-123", "001234.sub"), client.exchange("code-1", "io.writeopia.WriteopiaNative"))

        val request = captured!!
        assertEquals("https://apple.example/auth/token", request.url.toString())
        val form = request.form()
        assertEquals("io.writeopia.WriteopiaNative", form["client_id"])
        assertEquals("code-1", form["code"])
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("KEY1234567", JWT.decode(form["client_secret"]).keyId)
        assertNull(form["redirect_uri"])
    }

    @Test
    fun `the code of a web client is exchanged with its redirect uri`() = runBlocking {
        val forms = mutableListOf<Parameters>()
        val client = client(mapOf("io.writeopia.web" to "https://app.example/auth/login")) { request ->
            forms += request.form()
            val audience = forms.last()["client_id"]!!
            json(tokenResponse(idToken(audience = audience)))
        }

        client.exchange("code-web", "io.writeopia.web")
        client.exchange("code-app", "io.writeopia.WriteopiaNative")

        assertEquals("io.writeopia.web", forms[0]["client_id"])
        assertEquals("https://app.example/auth/login", forms[0]["redirect_uri"])
        assertEquals("io.writeopia.web", JWT.decode(forms[0]["client_secret"]).subject)
        assertNull(forms[1]["redirect_uri"])
    }

    @Test
    fun `revoke posts the refresh token`() = runBlocking {
        var captured: HttpRequestData? = null
        val client = client { request ->
            captured = request
            respond("", HttpStatusCode.OK)
        }

        client.revoke("r-123", "io.writeopia.WriteopiaNative")

        val request = captured!!
        assertEquals("https://apple.example/auth/revoke", request.url.toString())
        val form = request.form()
        assertEquals("r-123", form["token"])
        assertEquals("refresh_token", form["token_type_hint"])
        assertEquals("io.writeopia.WriteopiaNative", form["client_id"])
    }

    @Test
    fun `an error answer fails with Apple's error code`() {
        val client = client { json("""{"error":"invalid_grant"}""", HttpStatusCode.BadRequest) }

        val error = assertFailsWith<AppleTokenException> { runBlocking { client.exchange("used", "client") } }
        assertEquals("Apple code exchange failed: invalid_grant", error.message)
        assertFailsWith<AppleTokenException> { runBlocking { client.revoke("r", "client") } }
    }

    @Test
    fun `a token answer without a refresh token fails`() {
        val client = client { json("""{"access_token":"a"}""") }

        assertFailsWith<AppleTokenException> { runBlocking { client.exchange("code", "client") } }
    }

    @Test
    fun `a token answer without a usable id token fails`() {
        listOf(
            tokenResponse(idToken = null),
            tokenResponse(idToken = "not-a-jwt"),
            tokenResponse(idToken(subject = null)),
            tokenResponse(idToken(audience = "com.other.app")),
            tokenResponse(idToken(issuer = "https://accounts.google.com")),
        ).forEach { body ->
            val client = client { json(body) }
            assertFailsWith<AppleTokenException>(body) {
                runBlocking { client.exchange("code", "io.writeopia.WriteopiaNative") }
            }
        }
    }

    @Test
    fun `refuses a key on another curve than P-256`() {
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getEncoder().encodeToString(p384.private.encoded) + "\n-----END PRIVATE KEY-----"

        assertFailsWith<IllegalArgumentException> { AppleHttpAuthorizationClient.parsePrivateKey(pem) }
    }

    @Test
    fun `a failure to sign is an Apple failure, not a crash`() {
        val p384 = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        val client = AppleHttpAuthorizationClient(
            teamId = "TEAM123456",
            keyId = "KEY1234567",
            privateKey = p384.private as ECPrivateKey,
            client = HttpClient(MockEngine { respond("", HttpStatusCode.OK) }),
        )

        assertFailsWith<AppleTokenException> { runBlocking { client.exchange("code", "client") } }
        assertFailsWith<AppleTokenException> { runBlocking { client.revoke("r", "client") } }
    }

    @Test
    fun `parses the PEM of a p8 key, with escaped newlines too`() {
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.private.encoded)
        val pem = "-----BEGIN PRIVATE KEY-----\n$encoded\n-----END PRIVATE KEY-----\n"

        assertEquals(keyPair.private, AppleHttpAuthorizationClient.parsePrivateKey(pem))
        assertEquals(keyPair.private, AppleHttpAuthorizationClient.parsePrivateKey(pem.replace("\n", "\\n")))
    }
}

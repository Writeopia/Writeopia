package io.writeopia.api.auth

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.models.AppleIdentity
import io.writeopia.api.core.auth.models.AppleTokenException
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.PROVIDER_APPLE
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.core.auth.repository.getExternalIdentityRefreshTokens
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.getUserIdByExternalIdentity
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.auth.repository.legalAcceptancesOf
import io.writeopia.api.core.auth.repository.setExternalIdentityRefreshToken
import io.writeopia.api.core.auth.repository.setUserStatusPendingDeletion
import io.writeopia.api.core.auth.service.apple.AppleAuthService
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleGrant
import io.writeopia.api.core.auth.service.apple.AppleTokenRevocation
import io.writeopia.api.core.auth.service.apple.AppleTokenVerifier
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest
import io.writeopia.sdk.serialization.data.auth.AppleSignUpRequiredResponse
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleLoginIntegrationTest {

    private val db = configureTestPersistence()
    private val testEmail = "apple.login@example.com"
    private val relayEmail = "x7k2m9qp4d@privaterelay.appleid.com"
    private val subject = "001234.apple-sub.0987"
    private val nonce = "raw-nonce-123"

    private val identity = AppleIdentity(
        subject = subject,
        email = testEmail.uppercase(),
        emailVerified = true,
        isPrivateEmail = false,
        audience = "io.writeopia.WriteopiaNative",
        nonce = AppleAuthService.sha256Hex(nonce),
    )

    private class FakeVerifier(var identity: AppleIdentity?) : AppleTokenVerifier {
        override suspend fun verify(identityToken: String): AppleIdentity =
            identity ?: throw AppleTokenException("invalid for test")
    }

    private inner class FakeAuthorization(
        override val isConfigured: Boolean = true,
        var failExchange: Boolean = false,
        var failRevoke: Boolean = false,
        /** Whose grant Apple answers with: the identity token's, unless a test changes it. */
        var grantSubject: String = subject,
        /** Runs while the exchange is in flight. */
        var duringExchange: suspend () -> Unit = {},
    ) : AppleAuthorizationClient {
        val exchanged = mutableListOf<Pair<String, String>>()
        val revoked = mutableListOf<Pair<String, String>>()

        override suspend fun exchange(code: String, clientId: String): AppleGrant {
            if (failExchange) throw AppleTokenException("invalid_grant")
            duringExchange()
            exchanged += code to clientId
            return AppleGrant("apple-refresh-$code", grantSubject)
        }

        override suspend fun revoke(refreshToken: String, clientId: String) {
            if (failRevoke) throw AppleTokenException("unreachable")
            revoked += refreshToken to clientId
        }
    }

    private val verifier = FakeVerifier(identity)
    private var authorization = FakeAuthorization()

    private val firstRequest = AppleLoginRequest(
        identityToken = "identity-token",
        authorizationCode = "code-1",
        nonce = nonce,
        name = "Ana Silva",
    )

    @BeforeTest
    fun setUp() {
        listOf(testEmail, relayEmail).forEach(db::deleteUserByEmail)
    }

    @AfterTest
    fun tearDown() {
        listOf(testEmail, relayEmail).forEach(db::deleteUserByEmail)
    }

    private fun ApplicationTestBuilder.installApp() {
        application {
            module(db, debugMode = true, appleTokenVerifier = verifier, appleAuthorization = authorization)
        }
    }

    private suspend fun HttpClient.appleLogin(
        request: AppleLoginRequest = firstRequest,
        path: String = "/api/auth/login/apple",
    ): HttpResponse =
        post(path) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

    /** The first request, then the sign-up token back with a username and the Terms. */
    private suspend fun HttpClient.signUp(username: String = "ana_silva"): HttpResponse {
        val required = appleLogin().body<AppleSignUpRequiredResponse>()
        return appleLogin(
            AppleLoginRequest(
                signUpToken = required.signUpToken,
                username = username,
                acceptedLegalVersion = LegalDocuments.VERSION,
            )
        )
    }

    @Test
    fun `first sign-in asks for a username, exchanges the code and creates nothing`() = testApplication {
        installApp()

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        val required = response.body<AppleSignUpRequiredResponse>()
        assertEquals(testEmail, required.email)
        assertEquals("Ana Silva", required.name)
        assertEquals("applelogin", required.suggestedUsername)
        assertTrue(required.signUpToken.isNotBlank())
        assertEquals(listOf("code-1" to "io.writeopia.WriteopiaNative"), authorization.exchanged)
        assertNull(db.getUserByEmail(testEmail))
    }

    @Test
    fun `sign up creates an active account with the refresh token stored`() = testApplication {
        installApp()

        val response = defaultClient().signUp()

        assertEquals(HttpStatusCode.OK, response.status)
        val auth = response.body<AuthResponse>()
        assertNotNull(auth.accessToken)
        assertNotNull(auth.refreshToken)
        assertTrue(auth.enabled)
        assertEquals("Ana Silva", auth.writeopiaUser.name)

        val user = assertNotNull(db.getUserByEmail(testEmail))
        assertEquals(UserStatus.ACTIVE, user.status)
        assertEquals("ana_silva", user.username)
        assertEquals(user.id, db.getUserIdByExternalIdentity(PROVIDER_APPLE, subject))
        assertEquals(2, db.legalAcceptancesOf(user.id).size)
        val stored = db.getExternalIdentityRefreshTokens(user.id, PROVIDER_APPLE).single()
        assertEquals("apple-refresh-code-1", stored.refreshToken)
        assertEquals("io.writeopia.WriteopiaNative", stored.clientId)
    }

    @Test
    fun `Compose app sign-in is exchanged as the apps' Services ID`() = testApplication {
        installApp()
        verifier.identity = identity.copy(audience = "io.writeopia.apps")

        val required = defaultClient().appleLogin()
        assertEquals(HttpStatusCode.UnprocessableEntity, required.status)
        assertEquals(listOf("code-1" to "io.writeopia.apps"), authorization.exchanged)
    }

    @Test
    fun `the auth service mounts the relay of the Compose apps, past its CORS`() = testApplication {
        installApp()
        val client = createClient { followRedirects = false }

        // Apple's page posts the form from its own origin, which the CORS plugin doesn't allow:
        // it answered 403 before the relay was reached.
        val response = client.submitForm(
            url = "/api/auth/login/apple/callback",
            formParameters = parameters {
                append("state", "d51234.AbCdEfGhIjKlMnOp")
                append("code", "c")
                append("id_token", "t")
            }
        ) {
            header(HttpHeaders.Origin, "https://appleid.apple.com")
        }

        assertEquals(HttpStatusCode.SeeOther, response.status)
        assertTrue(response.headers[HttpHeaders.Location]!!.startsWith("http://127.0.0.1:51234/callback?"))
    }

    @Test
    fun `web variant sets cookies and keeps tokens out of the body`() = testApplication {
        installApp()
        val client = cookieClient()
        val web = "/api/auth/login/apple/web"
        verifier.identity = identity.copy(audience = "io.writeopia.web")

        val required = client.appleLogin(path = web)
        assertEquals(HttpStatusCode.UnprocessableEntity, required.status)
        val response = client.appleLogin(
            AppleLoginRequest(
                signUpToken = required.body<AppleSignUpRequiredResponse>().signUpToken,
                username = "ana_silva",
                acceptedLegalVersion = LegalDocuments.VERSION,
            ),
            path = web,
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val auth = response.body<AuthResponse>()
        assertNull(auth.accessToken)
        assertNull(auth.refreshToken)
        assertEquals(testEmail, auth.writeopiaUser.email)
        val cookieNames = response.headers.getAll("Set-Cookie")!!.map { it.substringBefore("=") }
        assertTrue("writeopia_access" in cookieNames)
        assertTrue("writeopia_refresh" in cookieNames)
        assertTrue("writeopia_session" in cookieNames)
        // The web code is exchanged, and later revoked, as the Services ID's.
        assertEquals(listOf("code-1" to "io.writeopia.web"), authorization.exchanged)
        val user = assertNotNull(db.getUserByEmail(testEmail))
        assertEquals("io.writeopia.web", db.getExternalIdentityRefreshTokens(user.id, PROVIDER_APPLE).single().clientId)
    }

    @Test
    fun `a sign-up sent twice signs in to the account the first one made`() = testApplication {
        installApp()
        val client = defaultClient()
        val required = client.appleLogin().body<AppleSignUpRequiredResponse>()
        val request = AppleLoginRequest(
            signUpToken = required.signUpToken,
            username = "ana_silva",
            acceptedLegalVersion = LegalDocuments.VERSION,
        )

        val first = client.appleLogin(request).body<AuthResponse>()
        val second = client.appleLogin(request)

        assertEquals(HttpStatusCode.OK, second.status)
        assertEquals(first.writeopiaUser.id, second.body<AuthResponse>().writeopiaUser.id)
    }

    @Test
    fun `a later sign-in finds the account by its subject without a new exchange`() = testApplication {
        installApp()
        val client = defaultClient()
        val created = client.signUp().body<AuthResponse>()

        // Apple sends no name after the first time, and the email may change: the subject decides.
        verifier.identity = identity.copy(email = "other@example.com")
        val response = client.appleLogin(firstRequest.copy(authorizationCode = "code-2", name = null))

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(created.writeopiaUser.id, response.body<AuthResponse>().writeopiaUser.id)
        assertEquals(listOf("code-1"), authorization.exchanged.map { it.first })
    }

    @Test
    fun `matching email links the Apple ID to the account and activates it`() = testApplication {
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.EMAIL_CONFIRMATION_PENDING,
        )
        val existing = assertNotNull(db.getUserByEmail(testEmail))

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(existing.id, response.body<AuthResponse>().writeopiaUser.id)
        assertEquals(UserStatus.ACTIVE, db.getUserByEmail(testEmail)?.status)
        assertEquals(existing.id, db.getUserIdByExternalIdentity(PROVIDER_APPLE, subject))
        assertEquals("apple-refresh-code-1", db.getExternalIdentityRefreshTokens(existing.id, PROVIDER_APPLE).single().refreshToken)
    }

    @Test
    fun `a private relay address suggests a username from the name`() = testApplication {
        verifier.identity = identity.copy(email = relayEmail, isPrivateEmail = true)
        installApp()

        val required = defaultClient().appleLogin().body<AppleSignUpRequiredResponse>()

        assertEquals(relayEmail, required.email)
        assertEquals("ana_silva", required.suggestedUsername)
    }

    @Test
    fun `a private relay address with no name takes the username as name`() = testApplication {
        verifier.identity = identity.copy(email = relayEmail, isPrivateEmail = true)
        installApp()
        val client = defaultClient()

        val required = client.appleLogin(firstRequest.copy(name = null)).body<AppleSignUpRequiredResponse>()
        assertEquals("", required.name)
        val auth = client.appleLogin(
            AppleLoginRequest(signUpToken = required.signUpToken, username = "quiet_one", acceptedLegalVersion = LegalDocuments.VERSION)
        ).body<AuthResponse>()

        assertEquals("quiet_one", auth.writeopiaUser.name)
    }

    @Test
    fun `a nonce that does not match is refused`() = testApplication {
        installApp()
        val client = defaultClient()

        assertEquals(HttpStatusCode.Unauthorized, client.appleLogin(firstRequest.copy(nonce = "other")).status)
        assertEquals(HttpStatusCode.Unauthorized, client.appleLogin(firstRequest.copy(nonce = null)).status)
        assertTrue(authorization.exchanged.isEmpty())
    }

    @Test
    fun `an invalid identity token or sign-up token is refused`() = testApplication {
        installApp()
        val client = defaultClient()

        assertEquals(HttpStatusCode.Unauthorized, client.appleLogin(AppleLoginRequest(signUpToken = "forged")).status)
        verifier.identity = null
        assertEquals(HttpStatusCode.Unauthorized, client.appleLogin().status)
        assertEquals(HttpStatusCode.BadRequest, client.appleLogin(AppleLoginRequest()).status)
    }

    @Test
    fun `a failed code exchange makes no account`() = testApplication {
        authorization = FakeAuthorization(failExchange = true)
        installApp()

        assertEquals(HttpStatusCode.Unauthorized, defaultClient().appleLogin().status)
    }

    @Test
    fun `without a key the account is made with nothing to revoke`() = testApplication {
        authorization = FakeAuthorization(isConfigured = false)
        installApp()

        assertEquals(HttpStatusCode.OK, defaultClient().signUp().status)
        val user = assertNotNull(db.getUserByEmail(testEmail))
        assertTrue(db.getExternalIdentityRefreshTokens(user.id, PROVIDER_APPLE).isEmpty())
    }

    @Test
    fun `sign up needs the Terms and a free username`() = testApplication {
        installApp()
        val client = defaultClient()
        db.insertUser(
            name = "Other",
            username = "taken_name",
            email = "apple.other@example.com",
            password = "h",
            salt = "s",
            status = UserStatus.ACTIVE,
        )
        try {
            val token = client.appleLogin().body<AppleSignUpRequiredResponse>().signUpToken

            assertEquals(
                HttpStatusCode.BadRequest,
                client.appleLogin(AppleLoginRequest(signUpToken = token, username = "ana_silva")).status
            )
            assertEquals(
                HttpStatusCode.Conflict,
                client.appleLogin(
                    AppleLoginRequest(signUpToken = token, username = "taken_name", acceptedLegalVersion = LegalDocuments.VERSION)
                ).status
            )
            assertNull(db.getUserByEmail(testEmail))
        } finally {
            db.deleteUserByEmail("apple.other@example.com")
        }
    }

    @Test
    fun `an account being deleted answers 403`() = testApplication {
        installApp()
        val client = defaultClient()
        val auth = client.signUp().body<AuthResponse>()
        db.setUserStatusPendingDeletion(auth.writeopiaUser.id)

        assertEquals(HttpStatusCode.Forbidden, client.appleLogin().status)
    }

    @Test
    fun `deleting the account revokes the Apple token`() = testApplication {
        installApp()
        val client = defaultClient()
        val auth = client.signUp().body<AuthResponse>()

        val response = client.delete("/api/auth/account") {
            header("X-Forwarded-Authorization", "Bearer ${auth.accessToken}")
        }

        assertEquals(HttpStatusCode.Accepted, response.status)
        assertEquals(listOf("apple-refresh-code-1" to "io.writeopia.WriteopiaNative"), authorization.revoked)
        assertTrue(db.getExternalIdentityRefreshTokens(auth.writeopiaUser.id, PROVIDER_APPLE).isEmpty())
    }

    @Test
    fun `a failed revocation keeps the token for the next try and still deletes`() = testApplication {
        installApp()
        val client = defaultClient()
        val auth = client.signUp().body<AuthResponse>()
        authorization.failRevoke = true

        val response = client.delete("/api/auth/account") {
            header("X-Forwarded-Authorization", "Bearer ${auth.accessToken}")
        }

        assertEquals(HttpStatusCode.Accepted, response.status)
        assertEquals(UserStatus.DELETION_PENDING, db.getUserByEmail(testEmail)?.status)
        assertEquals(1, db.getExternalIdentityRefreshTokens(auth.writeopiaUser.id, PROVIDER_APPLE).size)
    }

    @Test
    fun `an email Apple did not verify is refused`() = testApplication {
        verifier.identity = identity.copy(emailVerified = false)
        installApp()

        assertEquals(HttpStatusCode.Unauthorized, defaultClient().appleLogin().status)
        assertTrue(authorization.exchanged.isEmpty())
    }

    @Test
    fun `a code of another Apple ID makes no account`() = testApplication {
        authorization = FakeAuthorization(grantSubject = "someone-else")
        installApp()

        assertEquals(HttpStatusCode.Unauthorized, defaultClient().appleLogin().status)
        assertNull(db.getUserByEmail(testEmail))
    }

    @Test
    fun `a code of another Apple ID signs in an existing account but stores nothing`() = testApplication {
        authorization = FakeAuthorization(isConfigured = true)
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
        val existing = assertNotNull(db.getUserByEmail(testEmail))
        authorization.grantSubject = "someone-else"

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(db.getExternalIdentityRefreshTokens(existing.id, PROVIDER_APPLE).isEmpty())
    }

    @Test
    fun `a deletion requested during the exchange answers 403 and revokes the new token`() = testApplication {
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
        val existing = assertNotNull(db.getUserByEmail(testEmail))
        authorization.duringExchange = { db.setUserStatusPendingDeletion(existing.id) }

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(listOf("apple-refresh-code-1" to "io.writeopia.WriteopiaNative"), authorization.revoked)
        assertTrue(db.getExternalIdentityRefreshTokens(existing.id, PROVIDER_APPLE).isEmpty())
    }

    @Test
    fun `of two racing sign-ins the second token is revoked, never left unstored`() = testApplication {
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
        val existing = assertNotNull(db.getUserByEmail(testEmail))
        // Another sign-in (another device, another client) stores its token while this exchange runs.
        authorization.duringExchange = {
            db.setExternalIdentityRefreshToken(PROVIDER_APPLE, subject, "racing-token", "io.writeopia.apps")
        }

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.OK, response.status)
        val stored = db.getExternalIdentityRefreshTokens(existing.id, PROVIDER_APPLE).single()
        assertEquals("racing-token", stored.refreshToken)
        assertEquals("io.writeopia.apps", stored.clientId)
        assertEquals(listOf("apple-refresh-code-1" to "io.writeopia.WriteopiaNative"), authorization.revoked)
    }

    @Test
    fun `revoking an old token keeps a newer one stored since`() = testApplication {
        installApp()
        val auth = defaultClient().signUp().body<AuthResponse>()
        db.setExternalIdentityRefreshToken(PROVIDER_APPLE, subject, "newer-token", "io.writeopia.WriteopiaNative")

        AppleTokenRevocation.revoke(
            db,
            auth.writeopiaUser.id,
            subject,
            "apple-refresh-code-1",
            "io.writeopia.WriteopiaNative",
            authorization,
        )

        assertEquals("newer-token", db.getExternalIdentityRefreshTokens(auth.writeopiaUser.id, PROVIDER_APPLE).single().refreshToken)
    }

    @Test
    fun `an account deleted during the exchange answers 403 and revokes the new token`() = testApplication {
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
        authorization.duringExchange = { db.deleteUserByEmail(testEmail) }

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(listOf("apple-refresh-code-1" to "io.writeopia.WriteopiaNative"), authorization.revoked)
        assertNull(db.getUserIdByExternalIdentity(PROVIDER_APPLE, subject))
        assertNull(db.getUserByEmail(testEmail))
    }

    @Test
    fun `a failed revocation during the deletion race keeps the token for the next deletion request`() = testApplication {
        installApp()
        db.insertUser(
            name = "Existing User",
            username = "existing_user",
            email = testEmail,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
        val existing = assertNotNull(db.getUserByEmail(testEmail))
        authorization.failRevoke = true
        authorization.duringExchange = { db.setUserStatusPendingDeletion(existing.id) }

        val response = defaultClient().appleLogin()

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("apple-refresh-code-1", db.getExternalIdentityRefreshTokens(existing.id, PROVIDER_APPLE).single().refreshToken)
    }
}

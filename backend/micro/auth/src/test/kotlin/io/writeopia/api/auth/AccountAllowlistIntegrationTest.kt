package io.writeopia.api.auth

import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.models.GoogleIdentity
import io.writeopia.api.core.auth.repository.deleteEmailVerification
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.core.auth.repository.PROVIDER_GOOGLE
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.insertExternalIdentity
import io.writeopia.api.core.auth.service.google.GoogleCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleTokenVerifier
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.sdk.serialization.data.auth.EmailResendRequest
import io.writeopia.sdk.serialization.data.auth.GoogleLoginRequest
import io.writeopia.sdk.serialization.data.auth.LoginRequest
import io.writeopia.sdk.serialization.data.auth.RefreshTokenRequest
import io.writeopia.sdk.serialization.data.auth.RegisterResponse
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The staging allowlist: who is not on it gets no account and no token, on any path. */
class AccountAllowlistIntegrationTest {

    private val db = configureTestPersistence()
    private val allowedEmail = "allowed.user@allowlist.test"
    private val strangerEmail = "stranger@example.com"
    private val password = "testPassword123!"
    private val allowlist = AccountAllowlist.of(listOf("@allowlist.test"))

    private class FakeVerifier(private val email: String) : GoogleTokenVerifier {
        override suspend fun verify(idToken: String) = GoogleIdentity(
            subject = "sub-$email",
            email = email,
            emailVerified = true,
            name = "Test",
            audience = "web-client",
        )
    }

    private object NoExchanger : GoogleCodeExchanger {
        override suspend fun exchange(code: String, codeVerifier: String?, redirectUri: String, clientId: String) =
            error("not used")
    }

    @BeforeTest
    fun setUp() {
        for (email in listOf(allowedEmail, strangerEmail)) {
            db.deleteUserByEmail(email)
            // The sign-up helper seeds a code, which a refused sign-up leaves behind.
            db.deleteEmailVerification(email)
        }
    }

    @AfterTest
    fun tearDown() = setUp()

    private fun io.ktor.server.testing.ApplicationTestBuilder.installApp(
        allowlist: AccountAllowlist = this@AccountAllowlistIntegrationTest.allowlist,
        googleEmail: String = strangerEmail,
    ) {
        application {
            module(
                db,
                debugMode = true,
                googleTokenVerifier = FakeVerifier(googleEmail),
                googleCodeExchanger = NoExchanger,
                allowlist = allowlist,
            )
        }
    }

    private suspend fun io.ktor.client.HttpClient.register(email: String) = post("/api/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(
            db.verifiedRegisterRequest(
                name = "Test",
                email = email,
                username = email.substringBefore('@').replace('.', '_'),
                workspaceName = "Workspace",
                password = password,
            )
        )
    }

    private suspend fun io.ktor.client.HttpClient.login(email: String, path: String = "/api/auth/login") =
        post(path) {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(email, password))
        }

    @Test
    fun `an allowed email signs up and signs in`() = testApplication {
        installApp()
        val client = defaultClient()

        assertEquals(HttpStatusCode.Created, client.register(allowedEmail).status)
        assertEquals(HttpStatusCode.OK, client.login(allowedEmail).status)
    }

    @Test
    fun `sign-up refuses an email off the allowlist and creates nothing`() = testApplication {
        installApp()

        assertEquals(HttpStatusCode.Forbidden, defaultClient().register(strangerEmail).status)
        assertNull(db.getUserByEmail(strangerEmail))
    }

    @Test
    fun `no registration code is sent to an email off the allowlist`() = testApplication {
        installApp()

        val response = defaultClient().post("/api/auth/register/email/send") {
            contentType(ContentType.Application.Json)
            setBody(EmailResendRequest(strangerEmail))
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `an account made before the allowlist can neither sign in nor refresh`() {
        var refreshToken: String? = null
        testApplication {
            installApp(allowlist = AccountAllowlist.OPEN)
            val response = defaultClient().register(strangerEmail)
            assertEquals(HttpStatusCode.Created, response.status)
            refreshToken = response.body<RegisterResponse>().refreshToken
        }
        assertNotNull(refreshToken)

        testApplication {
            installApp()
            val client = defaultClient()

            // 401, not 403: the apps read a 403 on login as account deletion.
            assertEquals(HttpStatusCode.Unauthorized, client.login(strangerEmail).status)
            assertEquals(HttpStatusCode.Unauthorized, client.login(strangerEmail, "/api/auth/login/web").status)

            val refresh = client.post("/api/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(RefreshTokenRequest(refreshToken!!))
            }
            assertEquals(HttpStatusCode.Unauthorized, refresh.status)
        }
    }

    @Test
    fun `Google sign-in refuses an email off the allowlist and creates nothing`() = testApplication {
        installApp(googleEmail = strangerEmail)

        val response = defaultClient().post("/api/auth/login/google") {
            contentType(ContentType.Application.Json)
            setBody(GoogleLoginRequest(idToken = "id-token", username = "stranger", acceptedLegalVersion = LegalDocuments.VERSION))
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertNull(db.getUserByEmail(strangerEmail))
    }

    @Test
    fun `Google sign-in goes by the stored email of the linked account, not by Google's`() {
        testApplication {
            installApp(allowlist = AccountAllowlist.OPEN)
            assertEquals(HttpStatusCode.Created, defaultClient().register(strangerEmail).status)
        }
        // A Google identity whose email is allowed, linked to the account whose email is not.
        val stranger = assertNotNull(db.getUserByEmail(strangerEmail))
        db.insertExternalIdentity(PROVIDER_GOOGLE, "sub-$allowedEmail", stranger.id)

        testApplication {
            installApp(googleEmail = allowedEmail)

            val response = defaultClient().post("/api/auth/login/google") {
                contentType(ContentType.Application.Json)
                setBody(GoogleLoginRequest(idToken = "id-token"))
            }

            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
    }

    @Test
    fun `Google sign-in goes on as usual for an allowed email`() = testApplication {
        installApp(googleEmail = allowedEmail)

        val response = defaultClient().post("/api/auth/login/google") {
            contentType(ContentType.Application.Json)
            setBody(GoogleLoginRequest(idToken = "id-token"))
        }

        // No account yet: the usual request for a username.
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
    }
}

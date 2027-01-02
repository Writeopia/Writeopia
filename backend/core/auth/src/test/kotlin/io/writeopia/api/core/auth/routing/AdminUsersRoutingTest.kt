package io.writeopia.api.core.auth.routing

import app.cash.sqldelight.db.QueryResult
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.auth.configureTestPersistence
import io.writeopia.api.core.auth.hash.HashUtils
import io.writeopia.api.core.auth.hash.toBase64
import io.writeopia.api.core.auth.models.AdminUserDetailsApi
import io.writeopia.api.core.auth.models.AdminUsersPageApi
import io.writeopia.api.core.auth.models.GoogleIdentity
import io.writeopia.api.core.auth.models.GoogleLoginResult
import io.writeopia.api.core.auth.models.LoginResult
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.confirmEmailIfNotPendingDeletion
import io.writeopia.api.core.auth.repository.getConfirmationCode
import io.writeopia.api.core.auth.repository.getUserStatus
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.auth.service.AdminActionResult
import io.writeopia.api.core.auth.service.AdminUserService
import io.writeopia.api.core.auth.service.AuthService
import io.writeopia.api.core.auth.service.RefreshTokenService.generateAndStoreTokens
import io.writeopia.api.core.auth.service.RefreshTokenService.validateAndRotate
import io.writeopia.api.core.auth.service.google.GoogleAuthService
import io.writeopia.api.core.auth.service.google.GoogleCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleTokenVerifier
import io.writeopia.api.core.auth.utils.JwtConfig
import io.writeopia.databse.HikariCp
import io.writeopia.sdk.serialization.data.auth.GoogleLoginRequest
import io.writeopia.sdk.serialization.data.auth.LoginRequest
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdminUsersRoutingTest {

    private lateinit var db: WriteopiaDbBackend
    private val run = UUID.randomUUID().toString().take(8)
    private val adminId = "admin-$run"
    private val userId = "user-$run"
    private val pendingId = "pending-$run"
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        val salt = HashUtils.generateSalt()
        val hash = HashUtils.hashPassword(PASSWORD, salt).toBase64()

        listOf(adminId to UserStatus.ACTIVE, userId to UserStatus.ACTIVE, pendingId to UserStatus.EMAIL_CONFIRMATION_PENDING)
            .forEach { (id, status) ->
                db.insertUser(
                    id = id,
                    name = "Name of $id",
                    username = id.replace('-', '_'),
                    email = "$id@example.com",
                    password = hash,
                    salt = salt.toBase64(),
                    status = status,
                )
            }
        db.userPermissionQueries.insert(adminId, "system_admin", 1)
    }

    @AfterTest
    fun tearDown() {
        listOf(adminId, userId, pendingId).forEach {
            db.accountDeletionQueries.deleteByUserId(it)
            db.outboxEventQueries.deleteByAggregateId(it)
            db.userEntityQueries.deleteUser(it)
        }
    }

    @Test
    fun `every route refuses a caller who is not a system admin`() = testApplication {
        adminModule()

        for ((method, path) in ROUTES) {
            assertEquals(HttpStatusCode.Unauthorized, call(method, path, token = null).status, "$method $path")
            assertEquals(HttpStatusCode.Unauthorized, call(method, path, forged(adminId)).status, "$method $path")
            assertEquals(HttpStatusCode.Forbidden, call(method, path, token(userId)).status, "$method $path")
        }
        assertEquals(UserStatus.ACTIVE, db.getUserStatus(userId))
    }

    @Test
    fun `debug mode does not open the admin routes`() = testApplication {
        adminModule(debugMode = true)

        assertEquals(HttpStatusCode.Unauthorized, call("GET", "users", token = null).status)
        assertEquals(HttpStatusCode.Forbidden, call("GET", "users", token(userId)).status)
    }

    @Test
    fun `a suspended admin and a refresh token are refused`() = testApplication {
        adminModule()

        val refreshToken = db.generateAndStoreTokens(adminId).refreshToken
        assertEquals(HttpStatusCode.Unauthorized, call("GET", "session", refreshToken).status)

        db.userEntityQueries.suspendUser(adminId)
        assertEquals(HttpStatusCode.Forbidden, call("GET", "session", token(adminId)).status)
    }

    @Test
    fun `the session answers who the admin is`() = testApplication {
        adminModule()

        val response = call("GET", "session", token(adminId))
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().contains("$adminId@example.com"))
    }

    @Test
    fun `users are listed in pages and never with their password`() = testApplication {
        adminModule()

        val response = users("query" to run, "limit" to "2")
        val first = page(response)
        val second = page(users("query" to run, "limit" to "2", "offset" to "2"))

        assertEquals(3, first.total)
        assertEquals(2, first.users.size)
        assertEquals(1, second.users.size)
        assertEquals(setOf(adminId, userId, pendingId), (first.users + second.users).map { it.id }.toSet())
        assertEquals(listOf(adminId), (first.users + second.users).filter { it.systemAdmin }.map { it.id })
        assertFalse(response.bodyAsText().contains("password"))
        assertFalse(response.bodyAsText().contains("salt"))
    }

    @Test
    fun `users are searched by name, username, email and id`() = testApplication {
        adminModule()

        for (query in listOf("name OF $userId", "user_$run", "$userId@EXAMPLE", userId)) {
            assertEquals(listOf(userId), page(users("query" to query)).users.map { it.id }, query)
        }
        // The wildcards of LIKE are plain characters here.
        assertEquals(0, page(users("query" to "$run%")).total)
    }

    @Test
    fun `users are filtered by status and tier`() = testApplication {
        adminModule()
        db.userEntityQueries.updateAccountType("PREMIUM", userId)

        val pending = page(users("query" to run, "status" to "EMAIL_CONFIRMATION_PENDING"))
        assertEquals(listOf(pendingId), pending.users.map { it.id })
        assertEquals(1, pending.total)
        assertEquals(listOf(userId), page(users("query" to run, "tier" to "PREMIUM")).users.map { it.id })
        assertEquals(HttpStatusCode.BadRequest, users("status" to "NOPE").status)
        assertEquals(HttpStatusCode.BadRequest, users("tier" to "NOPE").status)
    }

    @Test
    fun `the details have the workspaces, sessions and providers`() = testApplication {
        adminModule()
        val workspaceId = "workspace-$run"
        db.workspaceEntityQueries.insert(workspaceId, "Notes", null, null)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, userId, "ADMIN")
        db.externalIdentityQueries.insertExternalIdentity("GOOGLE", "subject-$run", userId, 1)
        db.generateAndStoreTokens(userId)

        val details = json.decodeFromString<AdminUserDetailsApi>(
            call("GET", "users/$userId", token(adminId)).bodyAsText()
        )
        db.workspaceToUserQueries.deleteByWorkspaceId(workspaceId)
        db.workspaceEntityQueries.delete(workspaceId)

        assertEquals(userId, details.user.id)
        assertEquals(listOf("Notes" to "ADMIN"), details.workspaces.map { it.name to it.role })
        assertEquals(listOf("GOOGLE"), details.signInProviders)
        assertEquals(1, details.activeSessions)
        assertNull(details.deletionRequestedAt)
        assertEquals(HttpStatusCode.NotFound, call("GET", "users/nobody", token(adminId)).status)
    }

    @Test
    fun `a suspended user has no way in until activated`() = testApplication {
        adminModule()
        val refreshToken = db.generateAndStoreTokens(userId).refreshToken

        assertEquals(HttpStatusCode.NoContent, call("POST", "users/$userId/suspend", token(adminId)).status)

        assertEquals(UserStatus.SUSPENDED, db.getUserStatus(userId))
        assertNull(db.validateAndRotate(refreshToken))
        assertEquals(LoginResult.Suspended, login(userId))
        assertEquals(GoogleLoginResult.Suspended, googleLogin(userId))
        assertFalse(db.confirmEmailIfNotPendingDeletion("$userId@example.com"))
        // A token made by a request that ran while the user was being suspended.
        val racedToken = db.generateAndStoreTokens(userId).refreshToken
        assertNull(db.validateAndRotate(racedToken))

        assertEquals(HttpStatusCode.NoContent, call("POST", "users/$userId/activate", token(adminId)).status)
        assertNull(db.validateAndRotate(racedToken))
        assertIs<LoginResult.Success>(login(userId))
    }

    @Test
    fun `a Google sign-in does not undo a suspension that commits while it activates the account`() {
        val suspending = CountDownLatch(1)
        val admin = thread {
            db.transaction {
                db.userEntityQueries.suspendUser(pendingId)
                suspending.countDown()
                // Commits once the sign-in, which still read the account as pending, waits to activate it.
                val deadline = System.currentTimeMillis() + 10_000
                while (!isSomeoneWaitingForALock() && System.currentTimeMillis() < deadline) Thread.sleep(10)
            }
        }
        assertTrue(suspending.await(10, TimeUnit.SECONDS))

        val result = runBlocking { googleLogin(pendingId) }
        admin.join()

        assertEquals(GoogleLoginResult.Suspended, result)
        assertEquals(UserStatus.SUSPENDED, db.getUserStatus(pendingId))
    }

    @Test
    fun `activating an active user keeps their sessions`() = testApplication {
        adminModule()
        val refreshToken = db.generateAndStoreTokens(userId).refreshToken

        assertEquals(HttpStatusCode.NoContent, call("POST", "users/$userId/activate", token(adminId)).status)
        assertNotNull(db.validateAndRotate(refreshToken))
    }

    @Test
    fun `activating confirms an account whose email never was`() = testApplication {
        adminModule()

        assertIs<LoginResult.NotConfirmed>(login(pendingId))
        assertEquals(HttpStatusCode.NoContent, call("POST", "users/$pendingId/activate", token(adminId)).status)
        assertIs<LoginResult.Success>(login(pendingId))
    }

    @Test
    fun `signing out ends every session`() = testApplication {
        adminModule()
        val refreshToken = db.generateAndStoreTokens(userId).refreshToken

        assertEquals(HttpStatusCode.NoContent, call("POST", "users/$userId/sign-out", token(adminId)).status)
        assertNull(db.validateAndRotate(refreshToken))
    }

    @Test
    fun `deleting starts the account deletion and nothing brings the account back`() = testApplication {
        adminModule()
        val refreshToken = db.generateAndStoreTokens(userId).refreshToken

        assertEquals(HttpStatusCode.Accepted, call("DELETE", "users/$userId", token(adminId)).status)

        assertEquals(UserStatus.DELETION_PENDING, db.getUserStatus(userId))
        assertNotNull(db.accountDeletionQueries.selectByUserId(userId).executeAsOneOrNull())
        assertNull(db.validateAndRotate(refreshToken))
        assertEquals(HttpStatusCode.Conflict, call("POST", "users/$userId/activate", token(adminId)).status)
        assertEquals(HttpStatusCode.Conflict, call("POST", "users/$userId/suspend", token(adminId)).status)
        assertEquals(UserStatus.DELETION_PENDING, db.getUserStatus(userId))
    }

    @Test
    fun `a system admin can't be suspended or deleted`() = testApplication {
        adminModule()

        assertEquals(HttpStatusCode.Conflict, call("POST", "users/$adminId/suspend", token(adminId)).status)
        assertEquals(HttpStatusCode.Conflict, call("DELETE", "users/$adminId", token(adminId)).status)
        assertEquals(UserStatus.ACTIVE, db.getUserStatus(adminId))
    }

    @Test
    fun `a password reset emails the user a code that works`() = runTest {
        val sent = mutableListOf<String?>()
        val result = AdminUserService.sendPasswordReset(db, userId) { email, code, _ ->
            sent.addAll(listOf(email, code))
        }

        assertEquals(AdminActionResult.Done, result)
        assertEquals(listOf("$userId@example.com", db.getConfirmationCode("$userId@example.com")?.code), sent)
        assertEquals(AdminActionResult.EmailNotSent, AdminUserService.sendPasswordReset(db, userId) { _, _, _ -> false })
        assertEquals(AdminActionResult.WrongStatus, AdminUserService.sendPasswordReset(db, pendingId) { _, _, _ -> true })
        assertEquals(AdminActionResult.NotFound, AdminUserService.sendPasswordReset(db, "nobody") { _, _, _ -> true })
    }

    private fun login(id: String): LoginResult =
        AuthService.authenticate(db, LoginRequest("$id@example.com", PASSWORD))

    private fun isSomeoneWaitingForALock(): Boolean = HikariCp.driver(debugMode = true).executeQuery(
        null,
        "SELECT COUNT(*) FROM pg_locks WHERE NOT granted",
        { cursor -> QueryResult.Value(cursor.next().value && cursor.getLong(0)!! > 0) },
        0,
    ).value

    private suspend fun googleLogin(id: String): GoogleLoginResult = GoogleAuthService.login(
        db,
        GoogleLoginRequest(idToken = "token"),
        verifier = object : GoogleTokenVerifier {
            override suspend fun verify(idToken: String) =
                GoogleIdentity("google-$id", "$id@example.com", true, "Name", "client")
        },
        exchanger = object : GoogleCodeExchanger {
            override suspend fun exchange(code: String, codeVerifier: String?, redirectUri: String, clientId: String): String =
                error("not used")
        },
        provisionWorkspaceForNewUser = { _, _, _, _ -> },
        onWorkspaceProvisioned = { _, _ -> },
    )

    private fun ApplicationTestBuilder.adminModule(debugMode: Boolean = false) {
        application {
            install(ContentNegotiation) { json() }
            routing { adminUsersRoute(db, debugMode) }
        }
    }

    private suspend fun ApplicationTestBuilder.call(method: String, path: String, token: String?): HttpResponse {
        val url = "/api/auth/admin/" + path.replace("{id}", userId)
        return when (method) {
            "GET" -> client.get(url) { token?.let { header(FORWARDED, "Bearer $it") } }
            "POST" -> client.post(url) { token?.let { header(FORWARDED, "Bearer $it") } }
            else -> client.delete(url) { token?.let { header(FORWARDED, "Bearer $it") } }
        }
    }

    private suspend fun ApplicationTestBuilder.users(vararg parameters: Pair<String, String>): HttpResponse =
        client.get("/api/auth/admin/users") {
            header(FORWARDED, "Bearer ${token(adminId)}")
            parameters.forEach { (name, value) -> parameter(name, value) }
        }

    private suspend fun page(response: HttpResponse): AdminUsersPageApi {
        assertEquals(HttpStatusCode.OK, response.status)
        return json.decodeFromString<AdminUsersPageApi>(response.bodyAsText())
    }

    private fun token(id: String): String = JwtConfig.generateAccessToken(id)

    /** What a caller past the API Gateway could send: the right claims, no signature of ours. */
    private fun forged(id: String): String = JWT.create()
        .withIssuer("writeopia")
        .withAudience("writeopia-app")
        .withClaim("userId", id)
        .withClaim("type", "access")
        .sign(Algorithm.none())

    private companion object {
        const val PASSWORD = "a password for tests"
        const val FORWARDED = "X-Forwarded-Authorization"

        val ROUTES = listOf(
            "GET" to "session",
            "GET" to "users",
            "GET" to "users/{id}",
            "POST" to "users/{id}/suspend",
            "POST" to "users/{id}/activate",
            "POST" to "users/{id}/sign-out",
            "POST" to "users/{id}/password-reset",
            "DELETE" to "users/{id}",
        )
    }
}

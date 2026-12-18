package io.writeopia.auth.core.token

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.SqlDelightAuthRepository
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.network.oauth.TokenRefreshResult
import io.writeopia.sqldelight.database.DatabaseFactory
import io.writeopia.sqldelight.database.driver.DriverFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class TokenManagerTest {

    private val repository = SqlDelightAuthRepository(DatabaseFactory.createDatabase(DriverFactory()))

    /** Runs while the backend answers the refresh. */
    private var duringRefresh: suspend () -> Unit = {}

    /** How the backend answers the refresh. */
    private var answer: MockRequestHandleScope.() -> HttpResponseData = {
        respond(
            """{"accessToken":"first-renewed","refreshToken":"refresh-first-renewed"}""",
            HttpStatusCode.OK,
            headersOf(HttpHeaders.ContentType, "application/json")
        )
    }

    private var refreshCalls = 0

    private val authApi = AuthApi(
        client = HttpClient(
            MockEngine {
                refreshCalls++
                duringRefresh()
                answer()
            }
        ) {
            install(ContentNegotiation) { json() }
        },
        baseUrl = "https://api.test"
    )

    private val tokenManager = TokenManager(repository, authApi)

    private suspend fun signIn(id: String, token: String) {
        repository.saveUser(WriteopiaUser(id = id, name = id, email = "$id@example.com"), selected = true)
        repository.saveTokens(id, token, "refresh-$token", null)
    }

    /** The refresh runs on real threads, which the test's virtual time doesn't wait for. */
    private suspend fun <T> inRealTime(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5.seconds) { block() } }

    @Test
    fun `a refresh stores the renewed tokens for the user signed in`() = runTest {
        signIn("first", "first")

        val result = tokenManager.refreshTokens()

        assertIs<TokenRefreshResult.Success>(result)
        assertEquals("first-renewed", repository.getAccessToken())
    }

    @Test
    fun `a refresh that another account's sign-in overtook stores nothing`() = runTest {
        signIn("first", "first")
        duringRefresh = {
            repository.logout()
            signIn("second", "second")
        }

        val result = tokenManager.refreshTokens()

        assertEquals(TokenRefreshResult.Failure, result)
        // The second account keeps its own tokens, and the first one's aren't stored back.
        assertEquals("second", repository.getAccessToken())
        repository.saveUser(WriteopiaUser(id = "first", name = "first", email = "first@example.com"), selected = true)
        assertNull(repository.getAccessToken())
    }

    @Test
    fun `a refresh whose caller is cancelled still stores the renewed tokens`() = runTest {
        signIn("first", "first")
        val answering = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        duringRefresh = {
            answering.complete(Unit)
            release.await()
        }

        // The backend has rotated the token when the caller goes away (a screen closed).
        val caller = launch { tokenManager.refreshTokens() }
        inRealTime { answering.await() }
        caller.cancel()
        release.complete(Unit)

        // Before, the answer was dropped and the app kept the used-up refresh token.
        inRealTime {
            while (repository.getRefreshToken() != "refresh-first-renewed") delay(10)
        }
    }

    @Test
    fun `callers asking at once share one refresh`() = runTest {
        signIn("first", "first")
        val answering = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        duringRefresh = {
            answering.complete(Unit)
            release.await()
        }

        val first = async { tokenManager.refreshTokens(staleAccessToken = "first") }
        inRealTime { answering.await() }
        val second = async { tokenManager.refreshTokens(staleAccessToken = "first") }
        release.complete(Unit)

        assertIs<TokenRefreshResult.Success>(first.await())
        assertIs<TokenRefreshResult.Success>(second.await())
        assertEquals(1, refreshCalls)
    }

    @Test
    fun `a request refused with a token already replaced gets the stored tokens`() = runTest {
        signIn("first", "renewed")

        val result = tokenManager.refreshTokens(staleAccessToken = "expired")

        assertEquals(TokenRefreshResult.Success("renewed", "refresh-renewed"), result)
        assertEquals(0, refreshCalls)
    }

    @Test
    fun `a refused refresh token ends the session`() = runTest {
        signIn("first", "first")
        answer = { respond("Invalid or expired refresh token", HttpStatusCode.Unauthorized) }

        val result = tokenManager.refreshTokens()

        assertEquals(TokenRefreshResult.Rejected, result)
        assertNull(repository.getAccessToken())
        assertEquals(WriteopiaUser.NO_USER, repository.getUser().id)
        inRealTime { SessionEvents.expired.first() }
    }

    @Test
    fun `a refresh that fails on the backend keeps the session`() = runTest {
        signIn("first", "first")
        answer = { respond("Token refresh failed", HttpStatusCode.InternalServerError) }

        val result = tokenManager.refreshTokens()

        assertEquals(TokenRefreshResult.Failure, result)
        assertEquals("first", repository.getAccessToken())
        assertEquals("first", repository.getUser().id)
    }
}

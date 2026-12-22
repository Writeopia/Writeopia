package io.writeopia.sdk.network.injector

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.writeopia.sdk.network.oauth.BearerTokenHandler
import io.writeopia.sdk.network.oauth.TokenRefreshResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * The app's client ([ApiInjectorDefaults.httpClient]) over a mock engine: which token each request
 * carries as the signed-in account changes.
 */
class ClientTokensTest {

    /** The stored tokens of the signed-in account, as the app's TokenManager reads them. */
    private class StoredTokens : BearerTokenHandler {
        var accessToken: String? = null
        var refreshed: CompletableDeferred<TokenRefreshResult>? = null
        val refreshStarted = CompletableDeferred<Unit>()
        var reads = 0

        /** Replaces the default refresh: what the app's TokenManager does with the client. */
        var refresh: (suspend () -> TokenRefreshResult)? = null

        override suspend fun getIdToken(): String? = accessToken.also { reads++ }

        override suspend fun getRefreshToken(): String? = accessToken?.let { "refresh-$it" }

        override suspend fun refreshTokens(): TokenRefreshResult {
            refresh?.let { return it() }
            refreshStarted.complete(Unit)
            return refreshed?.await() ?: TokenRefreshResult.Failure
        }
    }

    private val stored = StoredTokens()
    private val sent = mutableListOf<Pair<String, String?>>()

    /** Tokens the server refuses with 401. */
    private val expired = mutableSetOf<String>()

    private val client: HttpClient = ApiInjectorDefaults.httpClient(
        apiLogger = object : Logger {
            override fun log(message: String) {}
        },
        engine = MockEngine { request ->
            val authorization = request.headers[HttpHeaders.Authorization]
            sent += request.url.encodedPath to authorization

            if (request.url.encodedPath == "/api/auth/refresh") {
                // The refresh token is refused: rotated already, expired or revoked.
                respond("", HttpStatusCode.Unauthorized)
            } else if (authorization?.removePrefix("Bearer ") in expired) {
                respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Bearer"))
            } else {
                respond("", HttpStatusCode.OK)
            }
        }
    )

    @BeforeTest
    fun setUp() = runTest {
        WriteopiaConnectionInjector.setBearerTokenHandler(stored)
        WriteopiaConnectionInjector.clearCachedTokens()
    }

    @AfterTest
    fun tearDown() = runTest {
        WriteopiaConnectionInjector.clearCachedTokens()
        client.close()
    }

    @Test
    fun `the token is read once and kept`() = runTest {
        stored.accessToken = "first"

        client.get("https://api.test/a")
        client.get("https://api.test/b")

        assertEquals<List<Pair<String, String?>>>(listOf("/a" to "Bearer first", "/b" to "Bearer first"), sent)
        assertEquals(1, stored.reads)
    }

    @Test
    fun `after clearing, requests carry the account signed in now`() = runTest {
        stored.accessToken = "first"
        client.get("https://api.test/a")

        stored.accessToken = "second"
        WriteopiaConnectionInjector.clearCachedTokens()
        client.get("https://api.test/b")

        assertEquals<List<Pair<String, String?>>>(listOf("/a" to "Bearer first", "/b" to "Bearer second"), sent)
    }

    @Test
    fun `after clearing with no account, requests carry no token`() = runTest {
        stored.accessToken = "first"
        client.get("https://api.test/a")

        stored.accessToken = null
        WriteopiaConnectionInjector.clearCachedTokens()
        client.get("https://api.test/b")

        assertEquals<List<Pair<String, String?>>>(listOf("/a" to "Bearer first", "/b" to null), sent)
    }

    @Test
    fun `a clear during a refresh takes effect at once, and the refresh is dropped`() = runTest {
        stored.accessToken = "first"
        client.get("https://api.test/warm-up")
        expired += "first"
        stored.refreshed = CompletableDeferred()

        // The first account's request is refused, and its refresh hangs on the server.
        val refreshing = async { client.get("https://api.test/refused") }
        stored.refreshStarted.await()

        // Meanwhile it signs out and another account signs in.
        stored.accessToken = "second"
        WriteopiaConnectionInjector.clearCachedTokens()
        client.get("https://api.test/during")

        // The refresh ends with the first account's new tokens.
        stored.refreshed?.complete(TokenRefreshResult.Success("first-renewed", "refresh-first-renewed"))
        val refused = refreshing.await()
        client.get("https://api.test/after")

        assertEquals("Bearer second", sent.single { it.first == "/during" }.second)
        assertEquals("Bearer second", sent.single { it.first == "/after" }.second)
        // The first account's request is not sent again with the second account's token.
        assertEquals(listOf("Bearer first"), sent.filter { it.first == "/refused" }.map { it.second })
        assertEquals(HttpStatusCode.Unauthorized, refused.status)
    }

    @Test
    fun `a refused refresh ends the request instead of hanging it`() = runTest {
        stored.accessToken = "first"
        client.get("https://api.test/warm-up")
        expired += "first"
        // The refresh goes through the same client, like TokenManager's.
        stored.refresh = {
            val response = client.post("https://api.test/api/auth/refresh")
            if (response.status == HttpStatusCode.OK) {
                TokenRefreshResult.Success("first-renewed", "refresh-first-renewed")
            } else {
                TokenRefreshResult.Failure
            }
        }

        // Before: the refresh's own 401 started a refresh inside the refresh, which waited on the
        // lock the outer one held, and every request waited behind them for good.
        // Real time: the mock engine answers on its own threads, which virtual time doesn't wait for.
        val (refused, next) = withContext(Dispatchers.Default.limitedParallelism(1)) {
            withTimeout(5.seconds) {
                client.get("https://api.test/refused") to client.get("https://api.test/next")
            }
        }

        assertEquals(HttpStatusCode.Unauthorized, refused.status)
        assertEquals(HttpStatusCode.Unauthorized, next.status)
        // The refresh request carries no access token, and was sent once per refused request.
        assertEquals(listOf<String?>(null, null), sent.filter { it.first == "/api/auth/refresh" }.map { it.second })
    }
}

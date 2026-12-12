package io.writeopia.auth.core.token

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TokenManagerTest {

    private val repository = SqlDelightAuthRepository(DatabaseFactory.createDatabase(DriverFactory()))

    /** Runs while the backend answers the refresh. */
    private var duringRefresh: suspend () -> Unit = {}

    private val authApi = AuthApi(
        client = HttpClient(
            MockEngine {
                duringRefresh()
                respond(
                    """{"accessToken":"first-renewed","refreshToken":"refresh-first-renewed"}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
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
}

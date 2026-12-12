package io.writeopia.auth.core.manager

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.clearAuthTokens
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sqldelight.database.DatabaseFactory
import io.writeopia.sqldelight.database.driver.DriverFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The client is set up like the app's (`WriteopiaConnectionInjector`): its bearer plugin loads the
 * stored token of the signed-in user once and keeps it.
 */
class TokenCacheClearingAuthRepositoryTest {

    private val sentTokens = mutableListOf<String?>()

    private lateinit var repository: AuthRepository

    private val client = HttpClient(
        MockEngine { request ->
            sentTokens += request.headers[HttpHeaders.Authorization]
            respond("", HttpStatusCode.OK)
        }
    ) {
        install(Auth) {
            bearer {
                loadTokens {
                    repository.getAccessToken()?.let { BearerTokens(it, repository.getRefreshToken() ?: "") }
                }
                sendWithoutRequest { true }
            }
        }
    }

    private fun repository(clearsClientTokens: Boolean): AuthRepository {
        val stored = SqlDelightAuthRepository(DatabaseFactory.createDatabase(DriverFactory()))
        return if (clearsClientTokens) {
            TokenCacheClearingAuthRepository(stored, clearCachedTokens = client::clearAuthTokens)
        } else {
            stored
        }
    }

    private suspend fun signIn(id: String, token: String) {
        repository.saveUser(WriteopiaUser(id = id, name = id, email = "$id@example.com"), selected = true)
        repository.saveTokens(id, token, "refresh-$id", null)
    }

    @Test
    fun `after a sign-out the next account's requests carry its own token`() = runTest {
        repository = repository(clearsClientTokens = true)

        signIn("first", "token-first")
        client.get("https://api.test/api/workspace/user")
        repository.logout()
        signIn("second", "token-second")
        client.get("https://api.test/api/workspace/user")

        assertEquals<List<String?>>(listOf("Bearer token-first", "Bearer token-second"), sentTokens)
    }

    @Test
    fun `without clearing, the client keeps the previous account's token`() = runTest {
        // What the app did before: the second account was served as the first one.
        repository = repository(clearsClientTokens = false)

        signIn("first", "token-first")
        client.get("https://api.test/api/workspace/user")
        repository.logout()
        signIn("second", "token-second")
        client.get("https://api.test/api/workspace/user")

        assertEquals<List<String?>>(listOf("Bearer token-first", "Bearer token-first"), sentTokens)
    }

    @Test
    fun `the offline space sends no token after a sign-out`() = runTest {
        repository = repository(clearsClientTokens = true)

        signIn("first", "token-first")
        client.get("https://api.test/api/workspace/user")
        repository.logout()
        repository.useOffline()
        client.get("https://api.test/api/workspace/user")

        assertEquals("Bearer token-first", sentTokens.first())
        assertNull(sentTokens.last())
    }
}

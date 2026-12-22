package io.writeopia.auth.core.manager

import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sqldelight.database.DatabaseFactory
import io.writeopia.sqldelight.database.driver.DriverFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * When the client's tokens are forgotten. What the client then sends is covered by the network
 * plugin's ClientTokensTest.
 */
class TokenCacheClearingAuthRepositoryTest {

    /** The access token stored for the selected user each time the client's copy was forgotten. */
    private val storedAtClear = mutableListOf<String?>()

    private val stored = SqlDelightAuthRepository(DatabaseFactory.createDatabase(DriverFactory()))

    private val repository = TokenCacheClearingAuthRepository(stored) {
        storedAtClear += stored.getAccessToken()
    }

    private suspend fun signIn(id: String, token: String) {
        repository.saveUser(WriteopiaUser(id = id, name = id, email = "$id@example.com"), selected = true)
        repository.saveTokens(id, token, "refresh-$id", null)
    }

    @Test
    fun `signing in, out and in as another account forgets the client's tokens after each change`() = runTest {
        signIn("first", "token-first")
        repository.logout()
        signIn("second", "token-second")

        // Selecting a user, saving their tokens, signing out: each time after the change.
        assertEquals<List<String?>>(listOf(null, "token-first", null, null, "token-second"), storedAtClear)
    }

    @Test
    fun `switching to the offline space and clearing tokens forget them`() = runTest {
        signIn("first", "token-first")
        storedAtClear.clear()

        repository.useOffline()
        repository.clearTokens()
        repository.unselectAllUsers()

        assertEquals(3, storedAtClear.size)
    }

    @Test
    fun `saving a user that is not selected keeps them`() = runTest {
        repository.saveUser(WriteopiaUser(id = "other", name = "other", email = "other@example.com"), selected = false)

        assertEquals(emptyList(), storedAtClear)
    }

    @Test
    fun `a sign-out that fails halfway still forgets them`() = runTest {
        var forgotten = 0
        val failing = object : AuthRepository by stored {
            override suspend fun logout(): ResultData<Boolean> = error("token store unavailable")

            override suspend fun useOffline() = error("database closed")
        }
        val repository = TokenCacheClearingAuthRepository(failing) { forgotten++ }

        assertFailsWith<IllegalStateException> { repository.logout() }
        assertFailsWith<IllegalStateException> { repository.useOffline() }

        assertEquals(2, forgotten)
    }

    @Test
    fun `a sign-out returns what the stored sign-out answered`() = runTest {
        signIn("first", "token-first")

        assertIs<ResultData.Complete<Boolean>>(repository.logout())
    }
}

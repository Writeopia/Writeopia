package io.writeopia.api.core.auth.service

import app.cash.sqldelight.driver.jdbc.JdbcPreparedStatement
import io.writeopia.api.core.auth.configureTestPersistence
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.auth.service.RefreshTokenService.generateAndStoreTokens
import io.writeopia.api.core.auth.service.RefreshTokenService.revokeAllUserTokens
import io.writeopia.api.core.auth.service.RefreshTokenService.revokeToken
import io.writeopia.api.core.auth.service.RefreshTokenService.validateAndRotate
import io.writeopia.api.core.auth.utils.JwtConfig
import io.writeopia.databse.HikariCp
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RefreshTokenServiceTest {

    private val db = configureTestPersistence()
    private val userId = UUID.randomUUID().toString()
    private val email = "refresh-$userId@example.com"

    @BeforeTest
    fun setUp() {
        db.insertUser(
            id = userId,
            name = "Refresh Test",
            username = "refresh_${userId.take(8)}",
            email = email,
            password = "hash",
            salt = "salt",
            status = UserStatus.ACTIVE,
        )
    }

    @AfterTest
    fun tearDown() {
        db.deleteUserByEmail(email)
    }

    @Test
    fun `a used token whose answer was lost is redeemed again, however late`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        val now = System.currentTimeMillis()

        val lost = assertNotNull(db.validateAndRotate(token, currentTime = now))
        // The computer slept through the answer; the app comes back with the old token a day later.
        val again = assertNotNull(db.validateAndRotate(token, currentTime = now + DAY))

        // Both pairs work: whichever the app kept, it can refresh with it.
        assertNotEquals(lost.refreshToken, again.refreshToken)
        assertNotNull(db.validateAndRotate(again.refreshToken, currentTime = now + DAY + 1_000))
    }

    @Test
    fun `a used token is refused once a token it was exchanged for was used`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        val now = System.currentTimeMillis()

        val child = assertNotNull(db.validateAndRotate(token, currentTime = now))
        assertNotNull(db.validateAndRotate(child.refreshToken, currentTime = now + 1_000))

        // The app had the child, so the old token coming back is a replay.
        assertNull(db.validateAndRotate(token, currentTime = now + 2_000))
    }

    @Test
    fun `a used token is refused once a later redemption of it was used`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        val now = System.currentTimeMillis()

        assertNotNull(db.validateAndRotate(token, currentTime = now))
        val second = assertNotNull(db.validateAndRotate(token, currentTime = now + 1_000))
        assertNotNull(db.validateAndRotate(second.refreshToken, currentTime = now + 2_000))

        assertNull(db.validateAndRotate(token, currentTime = now + 3_000))
    }

    @Test
    fun `a token revoked by a sign-out is refused at once`() {
        val token = db.generateAndStoreTokens(userId).refreshToken

        db.revokeToken(token)

        assertNull(db.validateAndRotate(token))
    }

    @Test
    fun `a used token is refused after signing out with it`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        assertNotNull(db.validateAndRotate(token))

        // The app never got the new pair and signs out with the token it holds.
        db.revokeToken(token)

        assertNull(db.validateAndRotate(token))
    }

    @Test
    fun `a used token is refused after signing out with its successor`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        val child = assertNotNull(db.validateAndRotate(token))

        db.revokeToken(child.refreshToken)

        assertNull(db.validateAndRotate(token))
    }

    @Test
    fun `a used token is refused after signing out everywhere`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        assertNotNull(db.validateAndRotate(token))

        db.revokeAllUserTokens(userId)

        assertNull(db.validateAndRotate(token))
    }

    @Test
    fun `a token stored by a refresh that raced a sign-out everywhere is refused`() {
        val token = db.generateAndStoreTokens(userId).refreshToken
        val child = assertNotNull(db.validateAndRotate(token))
        db.revokeAllUserTokens(userId)
        // The child was stored too late for the sign-out to see it, so it is still active.
        HikariCp.driver(debugMode = true).execute(
            null,
            "UPDATE refresh_token_entity SET revoked = FALSE WHERE id = ?",
            1,
        ) { (this as JdbcPreparedStatement).bindString(0, JwtConfig.extractTokenId(child.refreshToken)) }

        assertNull(db.validateAndRotate(child.refreshToken))
    }

    @Test
    fun `two requests redeeming the same token at once both end with a working pair`() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            // Many rounds, so both requests are sometimes past the first check before either
            // revokes. The token is rotated once; the other request gets a pair through the
            // redemption of a used token instead of being refused.
            repeat(ROUNDS) { round ->
                val token = db.generateAndStoreTokens(userId).refreshToken
                val barrier = CyclicBarrier(2)
                val results = List(2) {
                    pool.submit<TokenPair?> {
                        barrier.await(10, TimeUnit.SECONDS)
                        db.validateAndRotate(token)
                    }
                }.map { it.get(30, TimeUnit.SECONDS) }

                assertEquals(2, results.count { it != null }, "round $round: pairs handed out")
                results.forEach { pair -> assertNotNull(db.validateAndRotate(pair!!.refreshToken), "round $round") }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private companion object {
        const val ROUNDS = 30
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

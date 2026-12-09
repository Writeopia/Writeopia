package io.writeopia.api.core.auth.service

import io.writeopia.api.core.auth.configureTestPersistence
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.auth.service.RefreshTokenService.generateAndStoreTokens
import io.writeopia.api.core.auth.service.RefreshTokenService.validateAndRotate
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun `a refresh token rotates once, then is refused`() {
        val token = db.generateAndStoreTokens(userId).refreshToken

        assertNotNull(db.validateAndRotate(token))
        assertNull(db.validateAndRotate(token))
    }

    @Test
    fun `two requests redeeming the same token at once rotate it only once`() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            // The race needs both requests past the first check before either revokes: many
            // rounds make sure the overlap happens.
            repeat(ROUNDS) { round ->
                val token = db.generateAndStoreTokens(userId).refreshToken
                val barrier = CyclicBarrier(2)
                val results = List(2) {
                    pool.submit<TokenPair?> {
                        barrier.await(10, TimeUnit.SECONDS)
                        db.validateAndRotate(token)
                    }
                }.map { it.get(30, TimeUnit.SECONDS) }

                assertEquals(1, results.count { it != null }, "round $round: rotations of one token")
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private companion object {
        const val ROUNDS = 30
    }
}

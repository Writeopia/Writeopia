package io.writeopia.api.core.auth.service.apple

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.writeopia.api.core.auth.models.AppleTokenException
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppleSignUpTokensTest {

    private fun algorithm(): Algorithm {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        return Algorithm.RSA256(pair.public as RSAPublicKey, pair.private as RSAPrivateKey)
    }

    private val algorithm = algorithm()
    private var now = Instant.now()
    private val tokens = AppleSignUpTokens(algorithm = { algorithm }, validity = Duration.ofMinutes(30), now = { now })

    private val signUp = AppleSignUp(
        subject = "001234.sub",
        email = "x7k2@privaterelay.appleid.com",
        name = "",
        isPrivateEmail = true,
        refreshToken = "apple-refresh",
        clientId = "io.writeopia.WriteopiaNative",
    )

    @Test
    fun `reads back what it issued`() {
        assertEquals(signUp, tokens.read(tokens.issue(signUp)))
        assertEquals(signUp.copy(refreshToken = null), tokens.read(tokens.issue(signUp.copy(refreshToken = null))))
    }

    @Test
    fun `refuses an expired token`() {
        val token = tokens.issue(signUp)
        now = now.plus(Duration.ofMinutes(31))

        assertFailsWith<AppleTokenException> { tokens.read(token) }
    }

    @Test
    fun `refuses a token signed with another key`() {
        val other = AppleSignUpTokens(algorithm = { algorithm() })

        assertFailsWith<AppleTokenException> { tokens.read(other.issue(signUp)) }
    }

    @Test
    fun `refuses a session token signed with the same key`() {
        val accessToken = JWT.create()
            .withIssuer("writeopia")
            .withAudience("writeopia-app")
            .withClaim("type", "access")
            .withClaim("userId", "user-1")
            .withSubject("001234.sub")
            .withExpiresAt(now.plusSeconds(600))
            .sign(algorithm)

        assertFailsWith<AppleTokenException> { tokens.read(accessToken) }
    }
}

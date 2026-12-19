package io.writeopia.api.core.auth.service.apple

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkProvider
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.writeopia.api.core.auth.models.AppleTokenException
import kotlinx.coroutines.runBlocking
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleJwksTokenVerifierTest {

    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val publicKey = keyPair.public as RSAPublicKey

    private val jwks = JwkProvider { keyId ->
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun unsigned(value: java.math.BigInteger) = encoder.encodeToString(value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray())
        Jwk.fromValues(
            mapOf(
                "kid" to keyId,
                "kty" to "RSA",
                "alg" to "RS256",
                "use" to "sig",
                "n" to unsigned(publicKey.modulus),
                "e" to unsigned(publicKey.publicExponent),
            )
        )
    }

    private val verifier = AppleJwksTokenVerifier(listOf("io.writeopia.WriteopiaNative"), jwks)

    private fun token(
        issuer: String = "https://appleid.apple.com",
        audience: String = "io.writeopia.WriteopiaNative",
        expiresAt: Instant = Instant.now().plusSeconds(600),
        extra: com.auth0.jwt.JWTCreator.Builder.() -> Unit = {},
    ): String = JWT.create()
        .withKeyId("apple-key")
        .withIssuer(issuer)
        .withAudience(audience)
        .withSubject("001234.sub")
        .withExpiresAt(expiresAt)
        .apply(extra)
        .sign(Algorithm.RSA256(publicKey, keyPair.private as RSAPrivateKey))

    @Test
    fun `reads the claims of a valid token`() = runBlocking {
        val identity = verifier.verify(
            token {
                withClaim("email", "x7k2@privaterelay.appleid.com")
                withClaim("email_verified", "true")
                // Apple sends this boolean as a string.
                withClaim("is_private_email", "true")
                withClaim("nonce", "abc123")
            }
        )

        assertEquals("001234.sub", identity.subject)
        assertEquals("x7k2@privaterelay.appleid.com", identity.email)
        assertTrue(identity.emailVerified)
        assertTrue(identity.isPrivateEmail)
        assertEquals("io.writeopia.WriteopiaNative", identity.audience)
        assertEquals("abc123", identity.nonce)
    }

    @Test
    fun `a token without email or nonce has neither`() = runBlocking {
        val identity = verifier.verify(token())

        assertNull(identity.email)
        assertNull(identity.nonce)
        assertFalse(identity.emailVerified)
        assertFalse(identity.isPrivateEmail)
    }

    @Test
    fun `refuses another audience, another issuer and an expired token`() {
        listOf(
            token(audience = "com.other.app"),
            token(issuer = "https://accounts.google.com"),
            token(expiresAt = Instant.now().minusSeconds(3600)),
            "not-a-jwt",
        ).forEach { bad ->
            assertFailsWith<AppleTokenException> { runBlocking { verifier.verify(bad) } }
        }
    }

    @Test
    fun `refuses a token signed with another key`() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val forged = JWT.create()
            .withKeyId("apple-key")
            .withIssuer("https://appleid.apple.com")
            .withAudience("io.writeopia.WriteopiaNative")
            .withSubject("001234.sub")
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.RSA256(other.public as RSAPublicKey, other.private as RSAPrivateKey))

        assertFailsWith<AppleTokenException> { runBlocking { verifier.verify(forged) } }
    }
}

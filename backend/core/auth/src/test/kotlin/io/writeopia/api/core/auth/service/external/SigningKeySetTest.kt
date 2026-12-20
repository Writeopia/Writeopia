package io.writeopia.api.core.auth.service.external

import com.auth0.jwk.Jwk
import com.auth0.jwk.SigningKeyNotFoundException
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SigningKeySetTest {

    private fun key(id: String) = Jwk.fromValues(mapOf("kid" to id, "kty" to "RSA", "n" to "AQAB", "e" to "AQAB"))

    private var now = Instant.parse("2026-12-20T10:00:00Z")
    private var fetches = 0
    private var served = listOf(key("k1"), key("k2"))
    private var failing = false
    private val keys = SigningKeySet(
        url = "https://appleid.apple.com/auth/keys",
        fetch = {
            fetches++
            if (failing) error("unreachable")
            served
        },
        now = { now },
    )

    @Test
    fun `one fetch serves every key of the set`() {
        assertEquals("k1", keys.get("k1").id)
        assertEquals("k2", keys.get("k2").id)
        assertEquals(1, fetches)
    }

    @Test
    fun `made-up key ids fetch again at most once a minute and never hide the real keys`() {
        keys.get("k1")
        repeat(100) { i -> assertFailsWith<SigningKeyNotFoundException> { keys.get("made-up-$i") } }

        assertEquals(1, fetches)
        assertEquals("k2", keys.get("k2").id)

        now = now.plus(Duration.ofMinutes(1))
        assertFailsWith<SigningKeyNotFoundException> { keys.get("made-up") }
        assertEquals(2, fetches)
    }

    @Test
    fun `a new key of the provider is fetched once the minute has passed`() {
        keys.get("k1")
        served = served + key("k3")
        now = now.plus(Duration.ofMinutes(2))

        assertEquals("k3", keys.get("k3").id)
        assertEquals(2, fetches)
    }

    @Test
    fun `the set is fetched again after a day`() {
        keys.get("k1")
        now = now.plus(Duration.ofHours(24))

        keys.get("k1")
        assertEquals(2, fetches)
    }

    @Test
    fun `a failed fetch keeps the keys there are`() {
        keys.get("k1")
        failing = true
        now = now.plus(Duration.ofHours(25))

        assertEquals("k1", keys.get("k1").id)
        assertEquals(2, fetches)
    }

    @Test
    fun `the message names the key id, as jwks-rsa's does`() {
        val error = assertFailsWith<SigningKeyNotFoundException> { keys.get("native-check") }
        assertEquals("No key found in https://appleid.apple.com/auth/keys with kid native-check", error.message)
    }
}

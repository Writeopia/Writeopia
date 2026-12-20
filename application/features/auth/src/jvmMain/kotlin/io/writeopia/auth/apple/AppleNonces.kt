package io.writeopia.auth.apple

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Random values and the nonce hash of Apple's web flow (the same on Android and the desktop). */
internal object AppleNonces {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /** 32 random bytes, base64url: 43 characters, within the relay's 16..128. */
    fun random(): String = encoder.encodeToString(ByteArray(32).also(random::nextBytes))

    /** Lowercase hex SHA-256, as the backend checks it against the token's `nonce` claim. */
    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun authorization(target: String): AppleAuthorization {
        val nonce = random()
        return AppleAuthorization(target = target, random = random(), nonce = nonce, hashedNonce = sha256Hex(nonce))
    }
}

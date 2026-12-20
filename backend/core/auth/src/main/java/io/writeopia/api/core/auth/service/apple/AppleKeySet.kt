package io.writeopia.api.core.auth.service.apple

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkProvider
import com.auth0.jwk.SigningKeyNotFoundException
import com.auth0.jwk.UrlJwkProvider
import io.writeopia.connection.logger
import java.net.URI
import java.time.Duration
import java.time.Instant

internal const val APPLE_JWKS_URL = "https://appleid.apple.com/auth/keys"

/**
 * Apple's signing keys, fetched all at once and kept. A key id that isn't among them fetches
 * the set again at most once a minute, so tokens naming made-up key ids (the id comes from the
 * unverified token header) can't keep the real keys from loading: they are all there after one
 * fetch. The set is fetched again once a day, and a failed fetch keeps the keys there are.
 */
internal class AppleKeySet(
    private val fetch: () -> List<Jwk> = { UrlJwkProvider(URI.create(APPLE_JWKS_URL).toURL()).all },
    private val maxAge: Duration = Duration.ofHours(24),
    private val minRefreshInterval: Duration = Duration.ofMinutes(1),
    private val now: () -> Instant = Instant::now,
) : JwkProvider {
    private var keys: Map<String, Jwk> = emptyMap()
    private var fetchedAt: Instant? = null

    @Synchronized
    override fun get(keyId: String?): Jwk {
        val time = now()
        val last = fetchedAt
        val stale = last == null || last.plus(maxAge) <= time
        val mayFetch = last == null || last.plus(minRefreshInterval) <= time
        if ((stale || keyId !in keys) && mayFetch) {
            fetchedAt = time
            try {
                keys = fetch().filter { it.id != null }.associateBy { it.id }
            } catch (e: Exception) {
                logger.warn("Apple's sign-in keys could not be fetched, keeping ${keys.size}: ${e.message}")
            }
        }
        return keys[keyId] ?: throw SigningKeyNotFoundException("No key found in $APPLE_JWKS_URL with kid $keyId", null)
    }
}

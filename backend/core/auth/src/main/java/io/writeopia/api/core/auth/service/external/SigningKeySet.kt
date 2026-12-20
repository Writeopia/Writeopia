package io.writeopia.api.core.auth.service.external

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkProvider
import com.auth0.jwk.SigningKeyNotFoundException
import com.auth0.jwk.UrlJwkProvider
import io.writeopia.connection.logger
import java.net.URI
import java.time.Duration
import java.time.Instant

/**
 * A sign-in provider's signing keys (Google's, Apple's), fetched all at once from [url] and kept.
 * A key id that isn't among them fetches the set again at most once a minute, so tokens naming
 * made-up key ids (the id comes from the unverified token header) can't keep the real keys from
 * loading: they are all there after one fetch. The set is fetched again once a day, and a failed
 * fetch keeps the keys there are.
 */
internal class SigningKeySet(
    private val url: String,
    private val fetch: () -> List<Jwk> = { UrlJwkProvider(URI.create(url).toURL()).all },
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
                logger.warn("Signing keys of $url could not be fetched, keeping ${keys.size}: ${e.message}")
            }
        }
        // jwks-rsa's wording, which the native image check looks for.
        return keys[keyId] ?: throw SigningKeyNotFoundException("No key found in $url with kid $keyId", null)
    }
}

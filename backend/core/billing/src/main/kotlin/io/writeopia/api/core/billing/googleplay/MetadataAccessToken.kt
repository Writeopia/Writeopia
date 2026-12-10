package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.writeopia.api.core.billing.googleplay.dto.MetadataTokenResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

/**
 * An access token of the service account the service runs as, with the `androidpublisher` scope,
 * from the metadata server; kept until a minute before it expires.
 */
class MetadataAccessToken(
    private val client: HttpClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var cached: Pair<String, Long>? = null

    suspend fun get(): String = lock.withLock {
        cached?.let { (token, expiresAt) -> if (now() < expiresAt) return@withLock token }

        val (status, body) = withTimeoutOrNull(5.seconds) {
            val response = client.get(METADATA_TOKEN) {
                url.parameters.append("scopes", SCOPE)
                header("Metadata-Flavor", "Google")
            }
            response.status.value to response.bodyAsText()
        } ?: throw IllegalStateException("No access token from the metadata server within 5s")
        check(status == 200) { "No access token from the metadata server: $status" }

        val token = json.decodeFromString(MetadataTokenResponse.serializer(), body)
        cached = token.access_token to now() + (token.expires_in - 60).coerceAtLeast(0) * 1000
        token.access_token
    }

    private companion object {
        const val METADATA_TOKEN =
            "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token"
        const val SCOPE = "https://www.googleapis.com/auth/androidpublisher"
    }
}

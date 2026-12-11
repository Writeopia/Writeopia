package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.writeopia.api.core.billing.googleplay.dto.MetadataTokenResponse
import io.writeopia.connection.UnloggedRequest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

/**
 * An access token of the service account the service runs as, with the `androidpublisher` scope,
 * from the metadata server; kept until a minute before it expires.
 */
object MetadataAccessToken {

    private const val METADATA_TOKEN =
        "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token"
    private const val ANDROID_PUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher"

    private val tokenJson = Json { ignoreUnknownKeys = true }
    private val tokenLock = Mutex()

    /** The token and when it stops being used (a minute before it expires), epoch ms. */
    private var cachedToken: Pair<String, Long>? = null

    suspend fun get(client: HttpClient, now: () -> Long = System::currentTimeMillis): String = tokenLock.withLock {
        cachedToken?.let { (token, expiresAt) -> if (now() < expiresAt) return@withLock token }

        val (status, body) = withTimeoutOrNull(5.seconds) {
            val response = client.get(METADATA_TOKEN) {
                attributes.put(UnloggedRequest, Unit)
                url.parameters.append("scopes", ANDROID_PUBLISHER_SCOPE)
                header("Metadata-Flavor", "Google")
            }
            response.status.value to response.bodyAsText()
        } ?: throw IllegalStateException("No access token from the metadata server within 5s")
        check(status == 200) { "No access token from the metadata server: $status" }

        val token = tokenJson.decodeFromString(MetadataTokenResponse.serializer(), body)
        cachedToken = token.access_token to now() + (token.expires_in - 60).coerceAtLeast(0) * 1000
        token.access_token
    }
}

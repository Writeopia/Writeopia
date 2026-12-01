package io.writeopia.api.documents.webpresentation.generation

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.connection.logger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** Loads a page in a headless browser and tells what it did (the renderer service). */
fun interface PageRenderer {
    /** Throws when the renderer can't be reached or answers an error. */
    suspend fun render(request: RenderRequest): RenderResponse
}

/**
 * The renderer service (`backend/micro/renderer`) over HTTP. In production it is a private Cloud
 * Run service: each call carries an ID token of this service's account, from the metadata server.
 * Without [useIdToken] (local runs), calls go without it.
 */
class HttpPageRenderer(
    private val baseUrl: String,
    private val useIdToken: Boolean = true,
    private val client: HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 110_000
            connectTimeoutMillis = 10_000
        }
    },
    private val now: () -> Long = System::currentTimeMillis,
) : PageRenderer {

    private val json = Json { ignoreUnknownKeys = true }
    private val tokenLock = Mutex()
    private var token: Pair<String, Long>? = null

    override suspend fun render(request: RenderRequest): RenderResponse {
        val idToken = if (useIdToken) idToken() else null
        val response = client.post("${baseUrl.trimEnd('/')}/render") {
            contentType(ContentType.Application.Json)
            idToken?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            setBody(json.encodeToString(RenderRequest.serializer(), request))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw IllegalStateException("The renderer answered ${response.status}: ${text.take(200)}")
        }
        return json.decodeFromString(RenderResponse.serializer(), text)
    }

    /** An ID token for the renderer's address, kept for 50 minutes (they last an hour). */
    private suspend fun idToken(): String = tokenLock.withLock {
        token?.takeIf { (_, expiresAt) -> expiresAt > now() }?.first?.let { return@withLock it }
        val response = client.get(METADATA_IDENTITY) {
            header("Metadata-Flavor", "Google")
            parameter("audience", baseUrl.trimEnd('/'))
        }
        if (!response.status.isSuccess()) throw IllegalStateException("No ID token for the renderer: ${response.status}")
        response.bodyAsText().trim().also { fresh -> token = fresh to now() + TOKEN_LIFETIME_MS }
    }

    companion object {
        private const val METADATA_IDENTITY =
            "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/identity"
        private const val TOKEN_LIFETIME_MS = 50 * 60 * 1000L

        /**
         * The renderer of `RENDERER_URL`; null without it (then pages are only checked statically).
         * Debug mode calls it without an ID token, for a renderer run locally.
         */
        fun fromEnvironment(debug: Boolean): PageRenderer? {
            val url = System.getenv("RENDERER_URL")?.takeIf { it.isNotBlank() }
            if (url == null) {
                logger.info("RENDERER_URL is not set: generated presentations are not rendered before publishing")
                return null
            }
            return HttpPageRenderer(url, useIdToken = !debug)
        }
    }
}

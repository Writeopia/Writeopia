package io.writeopia.connection

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.DEFAULT
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import io.writeopia.sdk.serialization.json.writeopiaJson
import kotlinx.serialization.json.Json

object ApiInjectorDefaults {
    /** [engine]: the default engine when null; tests pass a mock. */
    fun httpClient(
        json: Json = writeopiaJson,
        apiLogger: Logger,
        engine: HttpClientEngine? = null,
    ): HttpClient {
        val config: HttpClientConfig<*>.() -> Unit = { configure(json, apiLogger) }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }

    private fun HttpClientConfig<*>.configure(json: Json, apiLogger: Logger) {
        install(HttpTimeout) {
//            requestTimeoutMillis = 300000
//            socketTimeoutMillis = 300000
        }

        install(ContentNegotiation) {
            json(json = json)
        }

        // The method, url and status of each call; no headers (they carry tokens and keys). A
        // request whose url holds something private sets [UnloggedRequest] and isn't logged.
        install(Logging) {
            logger = apiLogger
            level = LogLevel.INFO
            sanitizeHeader { header -> header == HttpHeaders.Authorization }
            filter { request -> !request.attributes.contains(UnloggedRequest) }
        }
    }
}

/**
 * Set on a request (`attributes.put(UnloggedRequest, Unit)`) to keep it out of the logs of the
 * client: for urls that carry something private, like a Google Play purchase token.
 */
val UnloggedRequest: AttributeKey<Unit> = AttributeKey("UnloggedRequest")

/** The client the backend services share for their outgoing calls. */
val wrWebClient: HttpClient =
    ApiInjectorDefaults.httpClient(
//            bearerTokenHandler = bearerTokenHandler,
        apiLogger =  Logger.Companion.DEFAULT
    )

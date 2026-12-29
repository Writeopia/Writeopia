package io.writeopia.api.core.billing.appstore

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import io.writeopia.api.core.billing.appstore.model.AppStoreConfig
import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import io.writeopia.api.core.billing.appstore.model.AppStoreStatus
import io.writeopia.api.core.billing.appstore.model.AppStoreSubscription
import io.writeopia.connection.UnloggedRequest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.util.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Apple doesn't know the transaction in any environment billing looked in. */
class AppStoreTransactionNotFoundException(message: String) : Exception(message)

/**
 * The App Store Server API call billing makes: the status of the subscriptions of a transaction
 * (`GET /inApps/v1/subscriptions/{transactionId}`), authenticated with an ES256 JWT signed by the
 * In-App Purchase key. Its answer comes from Apple over TLS, so the JWS it holds
 * (`signedTransactionInfo`, `signedRenewalInfo`) are read without checking their signature.
 *
 * Kept out of the client's logs ([UnloggedRequest]); each call has a deadline for the whole
 * exchange, running out being an error, never a cancellation of the caller.
 */
object AppStoreApi {

    val DEADLINE: Duration = 20.seconds

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The subscriptions of the customer of [transactionId] in this app, one per subscription
     * group, as Apple has them now. Looks in [environment] when known, else in production then
     * (when allowed) in the sandbox. Throws [AppStoreTransactionNotFoundException] when no
     * environment knows the transaction.
     */
    suspend fun subscriptions(
        client: HttpClient,
        config: AppStoreConfig,
        transactionId: String,
        environment: AppStoreEnvironment? = null,
        now: () -> Instant = Instant::now,
        deadline: Duration = DEADLINE,
    ): List<AppStoreSubscription> {
        val environments = environment?.let { listOf(it) } ?: config.environments

        for (env in environments) {
            val (status, body) = call(deadline) {
                client.get("${config.baseUrl(env)}/inApps/v1/subscriptions/${transactionId.encodeURLPathPart()}") {
                    attributes.put(UnloggedRequest, Unit)
                    bearerAuth(token(config, now()))
                }
            }

            if (status == 404) {
                // Apple answers some passing failures with 404 too: those are retried later (the
                // app reports again, Apple sends the notification again), never read as unknown.
                val code = errorCode(body)
                check(code !in RETRYABLE_NOT_FOUND) { "The App Store answered 404 with retryable error $code" }
                // Not a transaction of this environment (4040010), or none at all.
                continue
            }
            check(status in 200..299) { "The App Store answered $status: ${body.take(300)}" }
            return parse(body, env)
        }
        throw AppStoreTransactionNotFoundException("No App Store environment knows the transaction")
    }

    /**
     * 404 error codes Apple says to retry: AccountNotFoundRetryableError,
     * AppNotFoundRetryableError, OriginalTransactionIdNotFoundRetryableError.
     */
    private val RETRYABLE_NOT_FOUND = setOf(4040002L, 4040004L, 4040006L)

    private fun errorCode(body: String): Long? = runCatching {
        json.parseToJsonElement(body).jsonObject["errorCode"]?.jsonPrimitive?.longOrNull
    }.getOrNull()

    /** The bearer token of the Server API: valid five minutes (Apple allows up to an hour). */
    internal fun token(config: AppStoreConfig, issuedAt: Instant): String = JWT.create()
        .withKeyId(config.keyId)
        .withHeader(mapOf("typ" to "JWT"))
        .withIssuer(config.issuerId)
        .withIssuedAt(issuedAt)
        .withExpiresAt(issuedAt.plusSeconds(300))
        .withAudience("appstoreconnect-v1")
        .withClaim("bid", config.bundleId)
        .sign(Algorithm.ECDSA256(null, config.privateKey))

    internal fun parse(body: String, environment: AppStoreEnvironment): List<AppStoreSubscription> {
        val root = json.parseToJsonElement(body).jsonObject
        val bundleId = root.string("bundleId").orEmpty()
        val answeredEnvironment = AppStoreEnvironment.fromApple(root.string("environment")) ?: environment

        val groups = (root["data"] as? JsonArray).orEmpty()
        return groups.flatMap { group ->
            (group.jsonObject["lastTransactions"] as? JsonArray).orEmpty().mapNotNull { item ->
                val last = item.jsonObject
                val transaction = last.string("signedTransactionInfo")?.let(AppleJws::payload) ?: return@mapNotNull null
                val renewal = last.string("signedRenewalInfo")?.let(AppleJws::payload)

                AppStoreSubscription(
                    originalTransactionId = last.string("originalTransactionId")
                        ?: transaction.string("originalTransactionId")
                        ?: return@mapNotNull null,
                    productId = transaction.string("productId").orEmpty(),
                    bundleId = transaction.string("bundleId") ?: bundleId,
                    status = AppStoreStatus.fromApple(last["status"]?.jsonPrimitive?.intOrNull ?: 0),
                    expiresAtMs = transaction["expiresDate"]?.jsonPrimitive?.longOrNull,
                    autoRenew = renewal?.get("autoRenewStatus")?.jsonPrimitive?.intOrNull == 1,
                    appAccountToken = transaction.string("appAccountToken")?.takeIf { it.isNotBlank() },
                    environment = answeredEnvironment,
                )
            }
        }
    }

    private suspend fun call(deadline: Duration, request: suspend () -> HttpResponse): Pair<Int, String> =
        withTimeoutOrNull(deadline) {
            val response = request()
            response.status.value to response.bodyAsText()
        } ?: throw IllegalStateException("No complete answer from the App Store within $deadline")
}

/** The payload of a JWS Apple signed, read without checking the signature (see [AppStoreApi]). */
internal object AppleJws {
    private val json = Json { ignoreUnknownKeys = true }

    /** Throws [IllegalArgumentException] when [jws] isn't a JWS with a JSON object payload. */
    fun payload(jws: String): JsonObject {
        val parts = jws.split('.')
        require(parts.size == 3) { "Not a JWS" }
        val decoded = try {
            Base64.getUrlDecoder().decode(parts[1].trimEnd('='))
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("The JWS payload is not base64url", e)
        }
        return try {
            json.parseToJsonElement(decoded.toString(Charsets.UTF_8)).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException("The JWS payload is not a JSON object", e)
        }
    }
}

internal fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()

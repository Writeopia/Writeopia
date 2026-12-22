package io.writeopia.api.core.billing.stripe

import com.stripe.exception.SignatureVerificationException
import com.stripe.net.Webhook
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A Stripe webhook event, cut down to what billing needs: which subscription and which customer
 * it is about. The subscription itself is read again from Stripe, so the order in which events
 * arrive, and the API version of their payload, do not matter.
 *
 * @property clientReferenceId The Writeopia user id, on `checkout.session.*` events.
 */
data class StripeEvent(
    val id: String,
    val type: String,
    val subscriptionId: String?,
    val customerId: String?,
    val clientReferenceId: String?,
)

class InvalidStripeEventException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Checks that a webhook request comes from Stripe, and reads its event. */
class StripeWebhook(
    private val signingSecret: String,
    private val toleranceSeconds: Long = Webhook.DEFAULT_TOLERANCE,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The event in [payload], the raw request body, if [signatureHeader] (`Stripe-Signature`) signs
     * it with the secret and is recent. Throws [InvalidStripeEventException] otherwise.
     */
    fun parse(payload: String, signatureHeader: String?): StripeEvent {
        if (signatureHeader.isNullOrBlank()) throw InvalidStripeEventException("Missing Stripe-Signature")

        try {
            Webhook.Signature.verifyHeader(payload, signatureHeader, signingSecret, toleranceSeconds)
        } catch (e: SignatureVerificationException) {
            throw InvalidStripeEventException("Invalid Stripe-Signature", e)
        } catch (e: RuntimeException) {
            // A malformed header ("t=invalid", a lone "t"): stripe-java fails while reading it.
            throw InvalidStripeEventException("Malformed Stripe-Signature", e)
        }

        return try {
            read(json.parseToJsonElement(payload).jsonObject)
        } catch (e: IllegalArgumentException) {
            // Malformed JSON, or an element of the wrong kind: SerializationException is one too.
            throw InvalidStripeEventException("Malformed Stripe event", e)
        }
    }

    private fun read(event: JsonObject): StripeEvent {
        val dataObject = event["data"]?.jsonObject?.get("object")?.jsonObject
            ?: throw IllegalArgumentException("No data.object")

        val isSubscription = dataObject.string("object") == "subscription"

        return StripeEvent(
            id = event.string("id") ?: throw IllegalArgumentException("No id"),
            type = event.string("type") ?: throw IllegalArgumentException("No type"),
            subscriptionId = if (isSubscription) dataObject.string("id") else dataObject.string("subscription"),
            customerId = dataObject.string("customer"),
            clientReferenceId = dataObject.string("client_reference_id"),
        )
    }

    /** A string field; null when missing, null, or an expanded object instead of an id. */
    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content
}

package io.writeopia.api.core.communication

import io.writeopia.api.core.email.EmailSender
import io.writeopia.api.core.email.ItemSharedEmail
import io.writeopia.connection.logger
import io.writeopia.pubsub.ItemSharedEventPayload
import io.writeopia.pubsub.decodePubsubPushData
import io.writeopia.sdk.serialization.json.writeopiaJson
import kotlinx.serialization.SerializationException

/**
 * Invites a person to an item that was shared with them (the item-shared event, written by
 * documents in the transaction that shares it). Like [SignUpCommunication], it holds no state: a
 * redelivered event sends the email again.
 */
class ItemSharedCommunication(private val emailSender: EmailSender = EmailSender.mailgun()) {

    /** [body] is the request body of a Pub/Sub push. */
    suspend fun onItemSharedPush(body: String): CommunicationResult {
        val event = try {
            writeopiaJson.decodeFromString(ItemSharedEventPayload.serializer(), decodePubsubPushData(body))
        } catch (e: SerializationException) {
            // The class only: the message can quote the event, which has an email address.
            logger.error("[Communication] unreadable item-shared event: ${e::class.simpleName}")
            return CommunicationResult.MALFORMED
        } catch (e: IllegalArgumentException) {
            logger.error("[Communication] unreadable item-shared event: ${e::class.simpleName}")
            return CommunicationResult.MALFORMED
        }
        if (!event.email.contains('@') || event.url.isBlank()) {
            logger.error("[Communication] item-shared event without an email address or a link")
            return CommunicationResult.MALFORMED
        }

        val sent = ItemSharedEmail.send(
            emailSender,
            toEmail = event.email,
            sharedBy = event.sharedBy.oneLine(),
            itemType = event.itemType,
            title = event.title.oneLine(),
            url = event.url,
        )
        return if (sent) {
            logger.info("[Communication] invitation to a ${event.itemType} sent")
            CommunicationResult.SENT
        } else {
            logger.warn("[Communication] invitation to a ${event.itemType} not sent, Pub/Sub will retry")
            CommunicationResult.FAILED
        }
    }

    /** People write these, and the subject of an email is a single line. */
    private fun String.oneLine(): String = replace(Regex("\\s+"), " ").trim()
}

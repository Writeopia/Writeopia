package io.writeopia.api.core.communication

import io.writeopia.api.core.email.EmailSender
import io.writeopia.api.core.email.WelcomeEmail
import io.writeopia.connection.logger
import io.writeopia.pubsub.UserSignedUpEventPayload
import io.writeopia.pubsub.decodePubsubPushData
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Writes to a person whose account was just created (the user-signed-up event, written by
 * auth in the transaction that creates the account and published by Debezium).
 *
 * Pub/Sub delivers at least once, so a person can, rarely, get the welcome email twice: this
 * holds no state to tell a redelivery apart, which is what lets its service scale to zero
 * with no database.
 */
class SignUpCommunication(private val emailSender: EmailSender = EmailSender.mailgun()) {

    /** [body] is the request body of a Pub/Sub push. */
    suspend fun onSignedUpPush(body: String): CommunicationResult {
        val event = try {
            eventJson.decodeFromString(UserSignedUpEventPayload.serializer(), decodePubsubPushData(body))
        } catch (e: SerializationException) {
            logger.error("[Communication] unreadable user-signed-up event: ${e.message}")
            return CommunicationResult.MALFORMED
        } catch (e: IllegalArgumentException) {
            // Bad base64 in message.data.
            logger.error("[Communication] unreadable user-signed-up event: ${e.message}")
            return CommunicationResult.MALFORMED
        }
        return onSignedUp(event)
    }

    suspend fun onSignedUp(event: UserSignedUpEventPayload): CommunicationResult {
        val email = event.email.trim()
        if (email.isEmpty() || !email.contains('@')) {
            logger.error("[Communication] user-signed-up event for user ${event.userId} has no email address")
            return CommunicationResult.MALFORMED
        }

        val name = event.name.trim().ifEmpty { email.substringBefore('@') }
        val sent = WelcomeEmail.send(emailSender, toEmail = email, userName = name)

        return if (sent) {
            logger.info("[Communication] welcome email sent for user ${event.userId}")
            CommunicationResult.SENT
        } else {
            logger.warn("[Communication] welcome email for user ${event.userId} not sent, Pub/Sub will retry")
            CommunicationResult.FAILED
        }
    }

    private companion object {
        // Auth may add fields to the event before this service is redeployed.
        val eventJson = Json { ignoreUnknownKeys = true }
    }
}

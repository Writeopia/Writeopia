package io.writeopia.api.communication

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.writeopia.api.core.communication.CommunicationResult
import io.writeopia.api.core.communication.ItemSharedCommunication
import io.writeopia.api.core.communication.SignUpCommunication

/**
 * No auth check here: the service has no public route. Its Cloud Run ingress is internal and
 * only the pubsub-invoker service account may invoke it (communication.tf in the infra repo),
 * so Cloud Run rejects any request without that identity's token before it reaches this code,
 * like the account-deletion event routes of auth, documents and media.
 */
fun Application.configureRouting(
    signUpCommunication: SignUpCommunication,
    itemSharedCommunication: ItemSharedCommunication,
) {
    routing {
        get("/health") {
            call.respondText("OK")
        }

        // Push subscription of the user-signed-up topic.
        post("/api/communication/internal/events/user-signed-up") {
            val result = signUpCommunication.onSignedUpPush(call.receiveText())
            call.respond(result.toStatus())
        }

        // Push subscription of the item-shared topic.
        post("/api/communication/internal/events/item-shared") {
            val result = itemSharedCommunication.onItemSharedPush(call.receiveText())
            call.respond(result.toStatus())
        }
    }
}

// A 2xx acks the message; anything else makes Pub/Sub deliver it again (then the DLQ).
private fun CommunicationResult.toStatus(): HttpStatusCode =
    when (this) {
        CommunicationResult.SENT, CommunicationResult.MALFORMED -> HttpStatusCode.OK
        CommunicationResult.FAILED -> HttpStatusCode.InternalServerError
    }

package io.writeopia.pubsub

import kotlinx.serialization.json.Json
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the user-events Pub/Sub contract shared by auth (which writes the outbox row), the
 * communication service (which reads the push) and the infra (communication.tf, Debezium).
 */
class UserEventsPubsubContractTest {

    @Test
    fun `decodes a pubsub push envelope into the signed up payload`() {
        val payload = """{"userId":"user-1","email":"ada@example.com","name":"Ada"}"""
        val encoded = Base64.getEncoder().encodeToString(payload.encodeToByteArray())
        val pushBody = """{"message":{"data":"$encoded","messageId":"1"},"subscription":"s"}"""

        assertEquals(
            UserSignedUpEventPayload(userId = "user-1", email = "ada@example.com", name = "Ada"),
            Json.decodeFromString(UserSignedUpEventPayload.serializer(), decodePubsubPushData(pushBody)),
        )
    }

    @Test
    fun `topic and outbox names match the external contract`() {
        assertEquals("user-signed-up", UserEventTopics.SIGNED_UP)
        assertEquals("UserSignedUp", UserEventTypes.SIGNED_UP)
        assertEquals("user", USER_AGGREGATE_TYPE)
        assertEquals("item-shared", UserEventTopics.ITEM_SHARED)
        assertEquals("ItemShared", UserEventTypes.ITEM_SHARED)
    }
}

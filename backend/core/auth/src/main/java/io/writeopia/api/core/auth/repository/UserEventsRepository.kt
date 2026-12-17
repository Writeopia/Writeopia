package io.writeopia.api.core.auth.repository

import io.writeopia.pubsub.USER_AGGREGATE_TYPE
import io.writeopia.pubsub.UserEventTopics
import io.writeopia.pubsub.UserEventTypes
import io.writeopia.pubsub.UserSignedUpEventPayload
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock

/**
 * Announces a new account to the communication service (the welcome email). Call it inside
 * the transaction that creates the user: the outbox row is then written if and only if the
 * account is, and Debezium publishes it to [UserEventTopics.SIGNED_UP] once committed.
 */
fun WriteopiaDbBackend.insertUserSignedUpEvent(userId: String, email: String, name: String) {
    insertOutboxEvent(
        id = GenerateId.generate(),
        aggregateType = USER_AGGREGATE_TYPE,
        aggregateId = userId,
        eventType = UserEventTypes.SIGNED_UP,
        topic = UserEventTopics.SIGNED_UP,
        payload = writeopiaJson.encodeToString(
            UserSignedUpEventPayload.serializer(),
            UserSignedUpEventPayload(userId = userId, email = email, name = name),
        ),
        createdAt = Clock.System.now().toEpochMilliseconds(),
    )
}

/**
 * Removes the account's [UserEventTopics.SIGNED_UP] rows, which hold its email and name. Call it
 * in the transaction that deletes the account, so no copy of them outlives it.
 */
fun WriteopiaDbBackend.deleteUserSignedUpEvents(userId: String) {
    outboxEventQueries.deleteByAggregateIdAndTopic(userId, UserEventTopics.SIGNED_UP)
}

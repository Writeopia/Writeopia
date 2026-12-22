package io.writeopia.pubsub

import kotlinx.serialization.Serializable

/**
 * Pub/Sub topics for a user's lifecycle, outside the account-deletion saga. Published by
 * Debezium from outbox_event rows (route by the `topic` column), never by app code directly.
 * Must match communication.tf in the infra repo.
 */
object UserEventTopics {
    const val SIGNED_UP = "user-signed-up"
    const val ITEM_SHARED = "item-shared"
}

/** Outbox `event_type` values for the topics above. */
object UserEventTypes {
    const val SIGNED_UP = "UserSignedUp"
    const val ITEM_SHARED = "ItemShared"
}

/** The `aggregate_type` written to outbox_event for user lifecycle events. */
const val USER_AGGREGATE_TYPE = "user"

/**
 * Wire payload of [UserEventTopics.SIGNED_UP]: written when an account is created (password
 * sign-up or the first Google sign-in), in the transaction that creates it. Carries what the
 * communication service needs to write to the person, so that service needs no database.
 */
@Serializable
data class UserSignedUpEventPayload(
    val userId: String,
    val email: String,
    val name: String,
)

/** The `aggregate_type` written to outbox_event when an item is shared with a person. */
const val ITEM_ACCESS_AGGREGATE_TYPE = "item-access"

/**
 * Wire payload of [UserEventTopics.ITEM_SHARED]: a member of a workspace shared one of its items
 * with a person outside it, who gets an email with [url]. No nullable field: Debezium expands it.
 */
@Serializable
data class ItemSharedEventPayload(
    /** "presentation" or "document". */
    val itemType: String,
    val title: String,
    val email: String,
    val sharedBy: String,
    val url: String,
)

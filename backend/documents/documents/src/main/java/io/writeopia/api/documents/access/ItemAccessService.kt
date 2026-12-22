package io.writeopia.api.documents.access

import io.writeopia.api.core.auth.repository.insertOutboxEvent
import io.writeopia.databse.transactionReadCommitted
import io.writeopia.pubsub.ITEM_ACCESS_AGGREGATE_TYPE
import io.writeopia.pubsub.ItemSharedEventPayload
import io.writeopia.pubsub.UserEventTopics
import io.writeopia.pubsub.UserEventTypes
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sdk.serialization.response.ItemAccessPersonApi
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID

/** What can be shared with people outside its workspace. [value] is what the table holds. */
enum class ItemType(val value: String) {
    PRESENTATION("presentation"),
}

/** An item of a workspace, with what its invitation email says. */
data class SharedItem(
    val type: ItemType,
    val id: String,
    val workspaceId: String,
    val title: String,
    /** The page of the webapp that opens it. */
    val url: String,
)

/**
 * Who, outside a workspace, may open its items, whatever their type. Only that: who asks to
 * change it must be checked to be a member, and whether an item is public is the item's own.
 */
class ItemAccessService(
    private val writeopiaDb: WriteopiaDbBackend,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface ShareResult {
        data object Shared : ShareResult

        data class Refused(val message: String) : ShareResult

        data class TooManyInvitations(val message: String) : ShareResult
    }

    fun people(type: ItemType, itemId: String, workspaceId: String): List<ItemAccessPersonApi> =
        writeopiaDb.itemAccessEntityQueries.selectByItem(type.value, itemId, workspaceId).executeAsList()
            .map { access -> ItemAccessPersonApi(id = access.id, email = access.email, createdAt = access.created_at) }

    /**
     * Lets the person of [email] open [item], and invites them by email. Nothing is written or sent
     * for someone who already may. [mayShare] is asked once no membership change nor deletion of the
     * workspace can slip in: whether [userId] is still a member and the item still exists.
     */
    fun share(item: SharedItem, email: String, userId: String, mayShare: () -> Boolean): ShareResult {
        val address = email.trim().lowercase()
        if (address.length > MAX_EMAIL_LENGTH || !EMAIL_REGEX.matches(address)) {
            return ShareResult.Refused("Enter a valid email address.")
        }

        return writeopiaDb.transactionReadCommitted {
            // One share of a workspace at a time, so the people below are counted right.
            writeopiaDb.workspaceEntityQueries.lockWorkspace(item.workspaceId).executeAsOneOrNull()
            if (!mayShare()) {
                return@transactionReadCommitted ShareResult.Refused("This can't be shared anymore.")
            }

            if (writeopiaDb.workspaceToUserQueries.isEmailInWorkspace(item.workspaceId, address).executeAsOne()) {
                return@transactionReadCommitted ShareResult.Refused("$address is already a member of this workspace.")
            }

            val people = people(item.type, item.id, item.workspaceId)
            if (people.any { it.email == address }) return@transactionReadCommitted ShareResult.Shared
            if (people.size >= MAX_PEOPLE) {
                return@transactionReadCommitted ShareResult.Refused("At most $MAX_PEOPLE people can be added.")
            }

            // The limit is of the person, in all their workspaces: one invitation of theirs at a time.
            writeopiaDb.userEntityQueries.lockBillingById(userId).executeAsOneOrNull()
            val time = now()
            val yesterday = time - DAY_MILLIS
            writeopiaDb.itemInvitationEntityQueries.deleteOlder(userId, yesterday)
            val invitations = writeopiaDb.itemInvitationEntityQueries.countByUser(userId, yesterday).executeAsOne()
            if (invitations >= MAX_INVITATIONS_A_DAY) {
                return@transactionReadCommitted ShareResult.TooManyInvitations(
                    "You sent $MAX_INVITATIONS_A_DAY invitations in the last day. Try again tomorrow."
                )
            }

            val accessId = UUID.randomUUID().toString()
            writeopiaDb.itemAccessEntityQueries.insert(
                id = accessId,
                item_type = item.type.value,
                item_id = item.id,
                workspace_id = item.workspaceId,
                email = address,
                invited_by = userId,
                created_at = time,
            )
            writeopiaDb.itemInvitationEntityQueries.insert(userId, time)
            announce(item, address, userId, accessId, time)
            ShareResult.Shared
        }
    }

    /** Takes [item][itemId] away from a person; it is fine if they no longer had it. */
    fun remove(type: ItemType, itemId: String, workspaceId: String, accessId: String) {
        writeopiaDb.itemAccessEntityQueries.deleteById(accessId, type.value, itemId, workspaceId)
    }

    /**
     * How [userId] came to have the item: null when it wasn't shared with the email of their
     * account, or that email isn't confirmed.
     */
    fun accessOf(userId: String, type: ItemType, itemId: String): Access? =
        writeopiaDb.itemAccessEntityQueries.selectForUser(type.value, itemId, userId).executeAsOneOrNull()
            ?.let { access -> Access(sharedBy = nameOf(access.invited_by)) }

    /** [sharedBy] is the name of who shared it, null once their account is gone. */
    data class Access(val sharedBy: String?)

    /**
     * The event the communication service sends the invitation for. The row is deleted in the same
     * transaction: Debezium reads the insert from the write-ahead log, and no copy of the address
     * of someone who may have no account stays behind.
     */
    private fun announce(item: SharedItem, email: String, userId: String, accessId: String, time: Long) {
        writeopiaDb.insertOutboxEvent(
            id = UUID.randomUUID().toString(),
            aggregateType = ITEM_ACCESS_AGGREGATE_TYPE,
            aggregateId = accessId,
            eventType = UserEventTypes.ITEM_SHARED,
            topic = UserEventTopics.ITEM_SHARED,
            payload = writeopiaJson.encodeToString(
                ItemSharedEventPayload.serializer(),
                ItemSharedEventPayload(
                    itemType = item.type.value,
                    title = item.title,
                    email = email,
                    sharedBy = nameOf(userId) ?: "Someone",
                    url = item.url,
                ),
            ),
            createdAt = time,
        )
        writeopiaDb.outboxEventQueries.deleteByAggregateIdAndTopic(accessId, UserEventTopics.ITEM_SHARED)
    }

    private fun nameOf(userId: String): String? =
        writeopiaDb.userEntityQueries.selectUserById(userId).executeAsOneOrNull()?.name?.trim()?.ifEmpty { null }

    companion object {
        const val MAX_PEOPLE = 100

        /** Each one is an email to an address the user chose, so they can't be endless. */
        const val MAX_INVITATIONS_A_DAY = 50

        private const val MAX_EMAIL_LENGTH = 254
        private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

        // The same emails an account can have (AuthRouting).
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}

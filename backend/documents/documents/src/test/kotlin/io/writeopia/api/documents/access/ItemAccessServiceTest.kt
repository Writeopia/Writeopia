package io.writeopia.api.documents.access

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.documents.repository.hardDeleteWorkspaceContents
import io.writeopia.api.documents.documents.repository.sweepRemainingUserAccountData
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemAccessServiceTest {

    private val db = configureTestPersistence()
    private var time = 1_000_000_000L
    private val service = ItemAccessService(db, now = { time })
    private val run = UUID.randomUUID().toString().take(8)
    private val workspaceId = "ws-$run"
    private val type = ItemType.PRESENTATION
    private val ada = user("Ada")

    private fun user(name: String, status: String = "ACTIVE", email: String = "$name-$run@example.com"): String {
        val id = "$name-$run-id"
        db.userEntityQueries.insertUser(
            id = id,
            name = name,
            username = "$name-$run",
            created_at = 1,
            email = email,
            password = "",
            salt = "",
            confirmation_code = null,
            confirmation_code_expiry = null,
            account_type = "FREE",
            status = status,
        )
        return id
    }

    private fun item(id: String = "deck-$run") =
        SharedItem(type, id, workspaceId, title = "Roadmap", url = "https://app.test/shared/presentation/$id")

    private fun share(email: String, item: SharedItem = item()) = service.share(item, email, ada)

    private fun people() = service.people(type, item().id, workspaceId).map { it.email }

    @Test
    fun `a person gets in with the email it was shared with, whatever its case`() {
        val bob = user("Bob")
        assertNull(service.accessOf(bob, type, item().id))

        assertEquals(ItemAccessService.ShareResult.Shared, share("  BOB-$run@Example.com "))
        assertEquals(listOf("bob-$run@example.com"), people())
        assertEquals("Ada", assertNotNull(service.accessOf(bob, type, item().id)).sharedBy)
        assertNull(service.accessOf(user("Eve"), type, item().id))
        assertNull(service.accessOf(bob, type, "another-deck"))
    }

    @Test
    fun `an account whose email isn't confirmed doesn't get in`() {
        val bob = user("Bob", status = "EMAIL_CONFIRMATION_PENDING")
        share("bob-$run@example.com")
        assertNull(service.accessOf(bob, type, item().id))

        db.userEntityQueries.enableUserByEmail("Bob-$run@example.com")
        assertNotNull(service.accessOf(bob, type, item().id))
    }

    @Test
    fun `sharing again changes nothing, and removing takes the access away`() {
        val bob = user("Bob")
        share("bob-$run@example.com")
        share("bob-$run@example.com")
        assertEquals(1, people().size)
        assertEquals(1, db.itemInvitationEntityQueries.countByUser(ada, 0).executeAsOne())

        val accessId = service.people(type, item().id, workspaceId).single().id
        service.remove(type, "another-deck", workspaceId, accessId)
        service.remove(type, item().id, "another-workspace", accessId)
        assertEquals(1, people().size)
        repeat(2) { service.remove(type, item().id, workspaceId, accessId) }
        assertNull(service.accessOf(bob, type, item().id))
    }

    @Test
    fun `an invalid email and a member are refused`() {
        listOf("", "bob", "bob@", "a b@example.com").forEach { assertIs<ItemAccessService.ShareResult.Refused>(share(it)) }

        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, user("Bob"), "USER")
        assertIs<ItemAccessService.ShareResult.Refused>(share("bob-$run@example.com"))
        assertTrue(people().isEmpty())
    }

    @Test
    fun `invitations are limited by day`() {
        repeat(ItemAccessService.MAX_INVITATIONS_A_DAY) { share("p$it-$run@example.com") }
        assertIs<ItemAccessService.ShareResult.TooManyInvitations>(share("late-$run@example.com"))

        time += 24 * 60 * 60 * 1000L
        assertEquals(ItemAccessService.ShareResult.Shared, share("late-$run@example.com"))
    }

    @Test
    fun `no copy of the address stays in the outbox`() {
        share("bob-$run@example.com")
        val accessId = service.people(type, item().id, workspaceId).single().id
        assertTrue(db.outboxEventQueries.selectByAggregateId(accessId).executeAsList().isEmpty())
    }

    @Test
    fun `access goes with the workspace, and with the account it was given to`() {
        val bob = user("Bob")
        share("bob-$run@example.com")
        share("eve-$run@example.com")

        db.sweepRemainingUserAccountData(bob)
        assertEquals(listOf("eve-$run@example.com"), people())

        db.transaction { db.hardDeleteWorkspaceContents(workspaceId) }
        assertTrue(people().isEmpty())
    }
}

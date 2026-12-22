package io.writeopia.api.core.communication

import io.writeopia.api.core.email.EmailSender
import kotlinx.coroutines.test.runTest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ItemSharedCommunicationTest {
    private val sent = mutableListOf<Triple<String, String, String>>()
    private var mailgunUp = true
    private val communication = ItemSharedCommunication(
        EmailSender { to, subject, text, _ ->
            if (mailgunUp) sent += Triple(to, subject, text)
            mailgunUp
        }
    )

    private fun push(data: String): String {
        val encoded = Base64.getEncoder().encodeToString(data.encodeToByteArray())
        return """{"message":{"data":"$encoded","messageId":"1"},"subscription":"projects/p/subscriptions/s"}"""
    }

    private val event =
        """{"itemType":"presentation","title":"Roadmap","email":"bob@example.com","sharedBy":"Ada\nL","url":"https://a.test/1"}"""

    @Test
    fun `the person gets who shared it and the link, with a subject of one line`() = runTest {
        assertEquals(CommunicationResult.SENT, communication.onItemSharedPush(push(event)))

        val (to, subject, text) = sent.single()
        assertEquals("bob@example.com", to)
        assertEquals("Ada L shared a presentation with you", subject)
        assertContains(text, "Roadmap")
        assertContains(text, "https://a.test/1")
    }

    @Test
    fun `a failed send is reported so Pub-Sub retries`() = runTest {
        mailgunUp = false
        assertEquals(CommunicationResult.FAILED, communication.onItemSharedPush(push(event)))
    }

    @Test
    fun `an unreadable event or one without an address is dropped`() = runTest {
        assertEquals(CommunicationResult.MALFORMED, communication.onItemSharedPush("not json"))
        assertEquals(CommunicationResult.MALFORMED, communication.onItemSharedPush(push("""{"title":"x"}""")))
        assertEquals(
            CommunicationResult.MALFORMED,
            communication.onItemSharedPush(push(event.replace("bob@example.com", ""))),
        )
        assertTrue(sent.isEmpty())
    }
}

package io.writeopia.api.core.communication

import io.writeopia.api.core.email.EmailSender
import kotlinx.coroutines.test.runTest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SignUpCommunicationTest {
    private val sent = mutableListOf<Pair<String, String>>()
    private var mailgunUp = true
    private val sender = EmailSender { to, subject, _, _ ->
        if (mailgunUp) sent += to to subject
        mailgunUp
    }
    private val communication = SignUpCommunication(sender)

    private fun push(data: String): String {
        val encoded = Base64.getEncoder().encodeToString(data.encodeToByteArray())
        return """{"message":{"data":"$encoded","messageId":"1"},"subscription":"projects/p/subscriptions/s"}"""
    }

    @Test
    fun `a sign-up sends the welcome email`() = runTest {
        val result = communication.onSignedUpPush(push("""{"userId":"u1","email":"ada@example.com","name":"Ada"}"""))

        assertEquals(CommunicationResult.SENT, result)
        assertEquals(listOf("ada@example.com" to "Welcome to Writeopia"), sent)
    }

    @Test
    fun `fields this version doesn't know are ignored`() = runTest {
        val result = communication.onSignedUpPush(
            push("""{"userId":"u1","email":"ada@example.com","name":"Ada","languages":["pt-BR"]}""")
        )

        assertEquals(CommunicationResult.SENT, result)
    }

    @Test
    fun `a failed send is reported so Pub-Sub retries`() = runTest {
        mailgunUp = false

        val result = communication.onSignedUpPush(push("""{"userId":"u1","email":"ada@example.com","name":"Ada"}"""))

        assertEquals(CommunicationResult.FAILED, result)
    }

    @Test
    fun `an unreadable event is dropped without sending`() = runTest {
        assertEquals(CommunicationResult.MALFORMED, communication.onSignedUpPush("not json"))
        assertEquals(CommunicationResult.MALFORMED, communication.onSignedUpPush(push("""{"userId":"u1"}""")))
        assertEquals(
            CommunicationResult.MALFORMED,
            communication.onSignedUpPush("""{"message":{"data":"%%% not base64"}}"""),
        )
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `an event without an address is dropped without sending`() = runTest {
        val result = communication.onSignedUpPush(push("""{"userId":"u1","email":" ","name":"Ada"}"""))

        assertEquals(CommunicationResult.MALFORMED, result)
        assertTrue(sent.isEmpty())
    }
}

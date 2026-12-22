package io.writeopia.api.communication

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.communication.ItemSharedCommunication
import io.writeopia.api.core.communication.SignUpCommunication
import io.writeopia.api.core.email.EmailSender
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApplicationTest {
    private val route = "/api/communication/internal/events/user-signed-up"

    private fun push(data: String): String {
        val encoded = Base64.getEncoder().encodeToString(data.encodeToByteArray())
        return """{"message":{"data":"$encoded","messageId":"1"},"subscription":"projects/p/subscriptions/s"}"""
    }

    private fun app(sender: EmailSender, block: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { module(SignUpCommunication(sender), ItemSharedCommunication(sender)) }
            block()
        }

    @Test
    fun `health answers`() = app({ _, _, _, _ -> true }) {
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
    }

    @Test
    fun `a sign-up push sends the welcome email and acks`() {
        val sentTo = mutableListOf<String>()
        app({ to, _, _, _ -> sentTo += to; true }) {
            val response = client.post(route) {
                setBody(push("""{"userId":"u1","email":"ada@example.com","name":"Ada"}"""))
            }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(listOf("ada@example.com"), sentTo)
        }
    }

    @Test
    fun `an item-shared push sends the invitation and acks`() {
        val sentTo = mutableListOf<String>()
        app({ to, _, _, _ -> sentTo += to; true }) {
            val response = client.post("/api/communication/internal/events/item-shared") {
                setBody(
                    push(
                        """{"itemType":"presentation","title":"Roadmap","email":"bob@example.com","sharedBy":"Ada","url":"https://a.test/1"}"""
                    )
                )
            }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(listOf("bob@example.com"), sentTo)
        }
    }

    @Test
    fun `a failed send answers 500 so Pub-Sub delivers it again`() = app({ _, _, _, _ -> false }) {
        val response = client.post(route) {
            setBody(push("""{"userId":"u1","email":"ada@example.com","name":"Ada"}"""))
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun `an unreadable push is acked, since a retry can't fix it`() = app({ _, _, _, _ -> error("must not send") }) {
        assertEquals(HttpStatusCode.OK, client.post(route) { setBody("not json") }.status)
    }

    @Test
    fun `only debug runs may start without Mailgun`() {
        assertTrue(canSend(debugMode = false, mailgunConfigured = true))
        assertTrue(canSend(debugMode = true, mailgunConfigured = false))
        assertFalse(canSend(debugMode = false, mailgunConfigured = false))
    }
}

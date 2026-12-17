package io.writeopia.api.core.email

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WelcomeEmailTest {
    @Test
    fun `sends the welcome email to the new user`() = runTest {
        var sent: List<String> = emptyList()
        val sender = EmailSender { to, subject, text, html ->
            sent = listOf(to, subject, text, html)
            true
        }

        assertTrue(WelcomeEmail.send(sender, "ada@example.com", "Ada"))
        assertEquals("ada@example.com", sent[0])
        assertEquals("Welcome to Writeopia", sent[1])
        assertTrue(sent[2].startsWith("Hi Ada,"))
        assertTrue(sent[3].contains("<p>Hi Ada,</p>"))
    }

    @Test
    fun `the name is escaped in the html and kept as typed in the text`() {
        val name = "<b>Ada</b> & \"Bob\""

        val html = WelcomeEmail.html(name)

        assertFalse(html.contains("<b>Ada</b>"))
        assertTrue(html.contains("&lt;b&gt;Ada&lt;/b&gt; &amp; &quot;Bob&quot;"))
        assertTrue(WelcomeEmail.text(name).startsWith("Hi $name,"))
    }

    @Test
    fun `reports a failed send`() = runTest {
        assertFalse(WelcomeEmail.send({ _, _, _, _ -> false }, "ada@example.com", "Ada"))
    }
}

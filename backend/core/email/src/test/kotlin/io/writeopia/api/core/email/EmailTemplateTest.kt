package io.writeopia.api.core.email

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmailTemplateTest {
    // Every email the code sends, with the keys its caller gives.
    private val emails = mapOf(
        EmailService.CONFIRMATION to mapOf("name" to "Ada", "code" to "123456"),
        EmailService.REGISTRATION_CODE to mapOf("code" to "123456"),
        EmailService.PASSWORD_RESET to mapOf("name" to "Ada", "code" to "123456"),
        EmailService.ACCOUNT_DELETED to mapOf("name" to "Ada"),
        ExportEmailService.TEMPLATE to mapOf(
            "name" to "Ada",
            "downloadUrl" to "https://example.com/export.zip",
            "documentCount" to "3",
            "folderCount" to "1",
        ),
        WelcomeEmail.TEMPLATE to mapOf("name" to "Ada"),
        ItemSharedEmail.TEMPLATE to mapOf(
            "sharedBy" to "Ada",
            "itemType" to "presentation",
            "title" to "Roadmap",
            "email" to "bob@example.com",
            "url" to "https://example.com/shared/presentation/1",
        ),
    )

    @Test
    fun `every email renders from its files with every placeholder filled`() {
        emails.forEach { (name, values) ->
            val email = EmailTemplate.named(name).render(values)

            assertTrue(email.subject.isNotBlank() && !email.subject.contains('\n'), "$name: subject")
            assertTrue(email.text.isNotBlank(), "$name: text")
            assertTrue(email.html.startsWith("<!DOCTYPE html>"), "$name: html")
            listOf(email.subject, email.text, email.html).forEach {
                assertFalse(it.contains("{{"), "$name: a placeholder was left: $it")
            }
            values.values.forEach { value ->
                assertTrue(email.text.contains(value), "$name: text lacks $value")
                assertTrue(email.html.contains(value), "$name: html lacks $value")
            }
        }
    }

    @Test
    fun `values are escaped in the html only`() {
        val email = EmailTemplate.named(EmailService.PASSWORD_RESET)
            .render(mapOf("name" to "<b>Ada</b> & \"Bob\"", "code" to "1"))

        assertTrue(email.html.contains("Hi &lt;b&gt;Ada&lt;/b&gt; &amp; &quot;Bob&quot;,"))
        assertFalse(email.html.contains("<b>Ada</b>"))
        assertTrue(email.text.startsWith("Hi <b>Ada</b> & \"Bob\","))
    }

    @Test
    fun `a missing value fails instead of sending the placeholder`() {
        assertFailsWith<IllegalArgumentException> {
            EmailTemplate.named(EmailService.CONFIRMATION).render(mapOf("name" to "Ada"))
        }
    }

    @Test
    fun `an unknown template fails`() {
        assertFailsWith<IllegalStateException> { EmailTemplate.named("no_such_email") }
    }

    @Test
    fun `the subject is read from its file`() {
        assertEquals("Welcome to Writeopia", EmailTemplate.named(WelcomeEmail.TEMPLATE).render(mapOf("name" to "Ada")).subject)
    }
}

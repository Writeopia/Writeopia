package io.writeopia.api.core.email

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.writeopia.connection.logger
import java.util.Base64

internal class MailgunEmailSender(
    private val client: HttpClient = HttpClient(),
    private val apiKey: String? = System.getenv("MAILGUN_API_KEY"),
    private val domain: String? = System.getenv("MAILGUN_DOMAIN"),
    private val fromEmail: String = System.getenv("MAILGUN_FROM_EMAIL") ?: "noreply@writeopia.io",
    // Only for local checks against a fake Mailgun (the auth native-image check); never set
    // on Cloud Run.
    private val baseUrl: String =
        System.getenv("MAILGUN_API_BASE_URL")?.takeIf { it.isNotBlank() } ?: "https://api.eu.mailgun.net",
) : EmailSender {
    /** False without MAILGUN_API_KEY or MAILGUN_DOMAIN: then [send] only logs the email. */
    val isConfigured: Boolean get() = !apiKey.isNullOrBlank() && !domain.isNullOrBlank()

    override suspend fun send(toEmail: String, subject: String, text: String, html: String): Boolean {
        // Reports success, so local runs of auth work without Mailgun. A service that must not
        // drop emails this way checks isConfigured at startup (see the communication service).
        if (!isConfigured) {
            logger.warn("Mailgun not configured. MAILGUN_API_KEY or MAILGUN_DOMAIN missing.")
            logger.info("Email not sent to $toEmail. Subject: $subject\n$text")
            return true
        }

        return try {
            val response = client.submitForm(
                url = "$baseUrl/v3/$domain/messages",
                formParameters = Parameters.build {
                    append("from", "Writeopia <$fromEmail>")
                    append("to", toEmail)
                    append("subject", subject)
                    append("text", text)
                    append("html", html)
                }
            ) {
                header("Authorization", "Basic ${Base64.getEncoder().encodeToString("api:$apiKey".toByteArray())}")
            }

            if (response.status == HttpStatusCode.OK) {
                // No address nor subject in the logs: invitations go to people with no account.
                logger.info("Email sent")
                true
            } else {
                logger.error("Failed to send email: ${response.status}")
                false
            }
        } catch (e: Exception) {
            logger.error("Error sending email: ${e.message}")
            e.printStackTrace()
            false
        }
    }
}

internal val mailgunSender = MailgunEmailSender()

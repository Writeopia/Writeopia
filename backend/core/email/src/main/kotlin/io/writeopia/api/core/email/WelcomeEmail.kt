package io.writeopia.api.core.email

/** The email sent once an account is created, by the communication service. */
object WelcomeEmail {
    internal const val TEMPLATE = "welcome"

    suspend fun send(sender: EmailSender, toEmail: String, userName: String): Boolean =
        sender.sendTemplate(TEMPLATE, toEmail, mapOf("name" to userName))
}

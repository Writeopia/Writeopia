package io.writeopia.api.core.email

/** Sends one email. Answers false when it could not be sent, so the caller can retry. */
fun interface EmailSender {
    suspend fun send(toEmail: String, subject: String, text: String, html: String): Boolean

    companion object {
        /** Mailgun, configured by MAILGUN_API_KEY, MAILGUN_DOMAIN and MAILGUN_FROM_EMAIL. */
        fun mailgun(): EmailSender = mailgunSender

        /**
         * Whether [mailgun] really sends. Without MAILGUN_API_KEY and MAILGUN_DOMAIN it only logs
         * each email and still reports it sent.
         */
        fun mailgunConfigured(): Boolean = mailgunSender.isConfigured
    }
}

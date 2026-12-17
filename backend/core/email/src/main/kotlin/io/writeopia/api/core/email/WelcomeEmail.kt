package io.writeopia.api.core.email

/** The email sent once an account is created, by the communication service. */
object WelcomeEmail {
    const val SUBJECT = "Welcome to Writeopia"

    suspend fun send(sender: EmailSender, toEmail: String, userName: String): Boolean =
        sender.send(
            toEmail = toEmail,
            subject = SUBJECT,
            text = text(userName),
            html = html(userName),
        )

    internal fun text(userName: String): String =
        """
        Hi $userName,

        Welcome to Writeopia! Your account is ready.

        Your documents are saved on your device and synced to your account, so you can keep
        writing on the desktop, on your phone or on the web, online or offline.

        A few things to try first:
        - Open the tutorials in your workspace to learn the editor.
        - Organize your notes in folders and find them again with the search.
        - Ask the AI to help you write, summarize or present a document.

        Download the apps at https://writeopia.io/download

        If you didn't create a Writeopia account, please contact us.

        Best regards,
        The Writeopia Team
        """.trimIndent()

    internal fun html(userName: String): String {
        // The name is whatever the person typed at sign-up: never markup.
        val name = escapeHtml(userName)
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; line-height: 1.6; color: #333; }
                    .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                    .tips { background: #f5f5f5; padding: 15px 20px; border-radius: 8px; margin: 20px 0; }
                    .button { display: inline-block; background: #4A90D9; color: white; padding: 12px 24px; text-decoration: none; border-radius: 6px; margin: 10px 0; }
                    .footer { color: #666; font-size: 14px; margin-top: 30px; }
                </style>
            </head>
            <body>
                <div class="container">
                    <h1>Welcome to Writeopia!</h1>
                    <p>Hi $name,</p>
                    <p>Your account is ready. Your documents are saved on your device and synced to your account, so you can keep writing on the desktop, on your phone or on the web, online or offline.</p>
                    <div class="tips">
                        <p><strong>A few things to try first:</strong></p>
                        <ul>
                            <li>Open the tutorials in your workspace to learn the editor.</li>
                            <li>Organize your notes in folders and find them again with the search.</li>
                            <li>Ask the AI to help you write, summarize or present a document.</li>
                        </ul>
                    </div>
                    <a href="https://writeopia.io/download" class="button">Download the apps</a>
                    <p class="footer">If you didn't create a Writeopia account, please contact us.</p>
                    <p class="footer">Best regards,<br>The Writeopia Team</p>
                </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(value: String): String =
        buildString(value.length) {
            value.forEach { c ->
                when (c) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(c)
                }
            }
        }
}

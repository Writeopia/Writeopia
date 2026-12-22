package io.writeopia.api.core.email

/** The email a person gets when an item (a presentation) is shared with them, by the communication service. */
object ItemSharedEmail {
    internal const val TEMPLATE = "item_shared"

    /** [itemType] is how the email calls the item, like "presentation". */
    suspend fun send(
        sender: EmailSender,
        toEmail: String,
        sharedBy: String,
        itemType: String,
        title: String,
        url: String,
    ): Boolean = sender.sendTemplate(
        TEMPLATE,
        toEmail,
        mapOf("sharedBy" to sharedBy, "itemType" to itemType, "title" to title, "email" to toEmail, "url" to url),
    )
}

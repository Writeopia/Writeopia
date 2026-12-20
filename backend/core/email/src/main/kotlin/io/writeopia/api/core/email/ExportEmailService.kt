package io.writeopia.api.core.email

object ExportEmailService {
    internal const val TEMPLATE = "export_ready"

    suspend fun sendExportReadyEmail(
        toEmail: String,
        userName: String,
        downloadUrl: String,
        documentCount: Int,
        folderCount: Int
    ): Boolean = mailgunSender.sendTemplate(
        name = TEMPLATE,
        toEmail = toEmail,
        values = mapOf(
            "name" to userName,
            "downloadUrl" to downloadUrl,
            "documentCount" to documentCount.toString(),
            "folderCount" to folderCount.toString(),
        ),
    )
}

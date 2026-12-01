package io.writeopia.api.documents.webpresentation

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.sdk.export.DocumentToMarkdown
import io.writeopia.sdk.models.document.Document

/**
 * The presentation button of the editor with the cloud AI: the AI writes the slides of a
 * document ([WebDeck]), the page is published like the ones of Claude Code ([WebPresentationsService])
 * and shows as a card in the documents menu, in the folder of the document unless told otherwise.
 */
class WebPresentationGenerator(
    private val service: WebPresentationsService,
    private val document: suspend (documentId: String, workspaceId: String) -> Document?,
    private val generate: suspend (prompt: String, model: String?) -> AiGenerateResponse,
) {
    sealed interface Result {
        data class Published(val presentation: WebPresentationRow) : Result

        /** The document isn't in the workspace (not synced yet, or deleted): HTTP 404. */
        data class NotFound(val message: String) : Result

        /** The document can't be turned into slides: HTTP 400. */
        data class Invalid(val message: String) : Result

        /** The AI failed or wrote no slides: HTTP 500, the detail kept for the logs. */
        data class Error(val message: String) : Result
    }

    suspend fun generate(
        workspaceId: String,
        documentId: String,
        userId: String,
        folderId: String?,
        model: String?,
    ): Result {
        val document = document(documentId, workspaceId)
            ?: return Result.NotFound("The document was not found on the server. Sync it and try again.")

        val markdown = DocumentToMarkdown.parse(document.content).trim()
        if (markdown.isBlank()) return Result.Invalid("The document has no text to make a presentation from.")
        if (markdown.length > MAX_DOCUMENT_LENGTH) {
            return Result.Invalid(
                "The document is too long for a presentation: ${markdown.length} characters, at most $MAX_DOCUMENT_LENGTH."
            )
        }

        val title = document.title.trim().ifEmpty { "Presentation" }.take(WebPresentationsService.MAX_TITLE_LENGTH)
        val prompt = WebDeck.prompt(title, markdown)

        // Asked again once when the answer holds no slide: the model sometimes answers in prose.
        var content: WebDeck.Content? = null
        var lastError = "The AI wrote no slides."
        repeat(ATTEMPTS) {
            if (content != null) return@repeat
            val answer = generate(prompt, model)
            val text = answer.response
            when {
                answer.error != null -> lastError = answer.error!!
                text.isNullOrBlank() -> lastError = "The AI answered nothing."
                else -> WebDeck.parse(text).takeIf { it.slides.isNotEmpty() }?.let { content = it }
            }
        }
        val deck = content ?: return Result.Error(lastError)

        val folder = folderId?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.parentId.takeIf { it.isNotBlank() }
            ?: WebPresentationsService.ROOT_FOLDER

        return when (
            val published = service.publish(
                workspaceId = workspaceId,
                documentId = documentId,
                userId = userId,
                title = title,
                html = WebDeck.page(title, deck),
                presentationId = null,
                folderId = folder,
            )
        ) {
            is WebPresentationsService.Result.Published -> Result.Published(published.presentation)
            is WebPresentationsService.Result.Invalid -> Result.Invalid(published.message)
            is WebPresentationsService.Result.TooLarge -> Result.Error(published.message)
            WebPresentationsService.Result.NotFound -> Result.Error("The presentation could not be saved.")
        }
    }

    companion object {
        /** Keeps a huge document from exceeding the model context, like the slides of the app. */
        const val MAX_DOCUMENT_LENGTH = 100_000

        private const val ATTEMPTS = 2
    }
}

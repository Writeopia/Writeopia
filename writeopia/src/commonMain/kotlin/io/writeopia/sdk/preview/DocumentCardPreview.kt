package io.writeopia.sdk.preview

import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.story.StoryTypes

/**
 * What a [StoryTypes.DOCUMENT_CARD] shows of the document it links to: its title, its header
 * (picture or color), its icon and the first lines of its text.
 */
data class DocumentCardPreview(
    val title: String,
    val lines: List<String>,
    /** ARGB color of the header; null when it has none or has a picture. */
    val headerColor: Int? = null,
    /** The picture of the header (the `url` of the title), which takes the place of the color. */
    val headerImageUrl: String? = null,
    val icon: MenuItem.Icon? = null,
)

private val previewTypes = setOf(
    StoryTypes.TEXT.type.number,
    StoryTypes.CHECK_ITEM.type.number,
    StoryTypes.UNORDERED_LIST_ITEM.type.number,
    StoryTypes.CODE_BLOCK.type.number,
    StoryTypes.AI_ANSWER.type.number,
)

/**
 * The [DocumentCardPreview] of this document: the first [maxLines] lines of text, in the order
 * of the document, skipping the title and the steps without text. The header color is left out
 * when the header has a picture, which takes its place.
 */
fun Document.cardPreview(maxLines: Int = 2): DocumentCardPreview {
    val steps = content.entries.sortedBy { it.key }.map { it.value }
    val titleStep = steps.firstOrNull { it.type.number == StoryTypes.TITLE.type.number }
    val headerImageUrl = titleStep?.url?.takeIf { it.isNotBlank() }

    val lines = steps.asSequence()
        .filter { step -> step.type.number in previewTypes }
        .flatMap { step -> (step.text ?: "").lineSequence() }
        .map { line -> line.trim() }
        .filter { line -> line.isNotEmpty() }
        .take(maxLines)
        .toList()

    return DocumentCardPreview(
        title = title.takeIf { it.isNotBlank() } ?: titleStep?.text.orEmpty(),
        lines = lines,
        headerColor = titleStep?.decoration?.backgroundColor?.takeIf { headerImageUrl == null },
        headerImageUrl = headerImageUrl,
        icon = icon,
    )
}

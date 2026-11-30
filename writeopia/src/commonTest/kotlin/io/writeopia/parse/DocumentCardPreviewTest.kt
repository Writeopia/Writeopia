package io.writeopia.parse

import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.Decoration
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.preview.cardPreview
import io.writeopia.sdk.utils.iterables.Rank
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
class DocumentCardPreviewTest {

    private fun document(title: String, vararg steps: StoryStep): Document {
        val now = Clock.System.now()
        return Document(
            title = title,
            content = steps.mapIndexed { i, step -> Rank.at(i) to step }.toMap(),
            createdAt = now,
            lastUpdatedAt = now,
            lastSyncedAt = null,
            workspaceId = "",
            parentId = ""
        )
    }

    @Test
    fun `it takes the first two lines of text after the title`() {
        val preview = document(
            "Trip",
            StoryStep(
                type = StoryTypes.TITLE.type,
                text = "Trip",
                decoration = Decoration(backgroundColor = 42)
            ),
            StoryStep(type = StoryTypes.TEXT.type, text = ""),
            StoryStep(type = StoryTypes.IMAGE.type, url = "https://image"),
            StoryStep(type = StoryTypes.TEXT.type, text = "  Pack the bags  "),
            StoryStep(type = StoryTypes.CHECK_ITEM.type, text = "Passport\nTickets"),
            StoryStep(type = StoryTypes.TEXT.type, text = "Not shown"),
        ).cardPreview()

        assertEquals("Trip", preview.title)
        assertEquals(listOf("Pack the bags", "Passport"), preview.lines)
        assertEquals(42, preview.headerColor)
    }

    @Test
    fun `without a document title the title step is used`() {
        val preview = document(
            "",
            StoryStep(type = StoryTypes.TITLE.type, text = "From the step"),
        ).cardPreview()

        assertEquals("From the step", preview.title)
        assertEquals(emptyList(), preview.lines)
    }

    @Test
    fun `a header picture leaves the color out`() {
        val preview = document(
            "T",
            StoryStep(
                type = StoryTypes.TITLE.type,
                text = "T",
                url = "https://cdn/header.png",
                decoration = Decoration(backgroundColor = 42)
            ),
        ).cardPreview()

        assertEquals(null, preview.headerColor)
        assertEquals("https://cdn/header.png", preview.headerImageUrl)
    }

    @Test
    fun `steps are read in the order of their positions`() {
        val now = Clock.System.now()
        val preview = Document(
            title = "T",
            content = mapOf(
                Rank.at(2) to StoryStep(type = StoryTypes.TEXT.type, text = "second"),
                Rank.at(1) to StoryStep(type = StoryTypes.TEXT.type, text = "first"),
            ),
            createdAt = now,
            lastUpdatedAt = now,
            lastSyncedAt = null,
            workspaceId = "",
            parentId = ""
        ).cardPreview()

        assertEquals(listOf("first", "second"), preview.lines)
    }

    @Test
    fun `unknown step types are read as text`() {
        assertEquals(StoryTypes.TEXT, StoryTypes.fromNumber(9999))
        assertEquals(StoryTypes.TEXT, StoryTypes.fromName("from_a_newer_app"))
        assertEquals(StoryTypes.DOCUMENT_CARD, StoryTypes.fromNumber(26))
    }

    @Test
    fun `a stored type this version does not know keeps its number`() {
        assertEquals(9999, StoryTypes.storyTypeOf(9999).number)
        assertEquals(StoryTypes.DOCUMENT_CARD.type, StoryTypes.storyTypeOf(26))
    }
}

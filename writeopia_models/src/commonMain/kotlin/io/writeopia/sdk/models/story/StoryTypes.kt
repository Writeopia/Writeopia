package io.writeopia.sdk.models.story

/**
 * The default types of [StoryTypes]. You can add more types without extending this enum (which
 * is final), by creating new strings of types.
 */
enum class StoryTypes(val type: StoryType) {
    TEXT(StoryType("message", 0)),
    TEXT_BOX(
        StoryType(
            "message_box",
            1
        )
    ),
    IMAGE(StoryType("image", 2)),
    GROUP_IMAGE(
        StoryType(
            "group_image",
            3
        )
    ),
    AUDIO(StoryType("audio", 4)),
    GROUP_VIDEO(
        StoryType(
            "group_video",
            5
        )
    ),
    VIDEO(StoryType("video", 6)),
    SPACE(StoryType("space", 7)),
    LAST_SPACE(
        StoryType(
            "last_space",
            8
        )
    ),
    ADD_BUTTON(StoryType("add_button", 9)),
    CHECK_ITEM(
        StoryType(
            "check_item",
            10
        )
    ),
    TITLE(StoryType("title", 11)),
    UNORDERED_LIST_ITEM(StoryType("unordered_list_item", 16)),
    CODE_BLOCK(
        StoryType(
            "code_block",
            23
        )
    ),
    ON_DRAG_SPACE(StoryType("on_drag_space", 17)),
    AI_ANSWER(StoryType("ai_answer", 18)),
    LOADING(StoryType("loading", 19)),

    /**
     * A placeholder drawn where content is being rewritten by the AI. Ephemeral: it is never
     * saved. [StoryStep.text] holds the text it replaced, so the drawer can take about the same
     * room and the text can come back if the AI fails.
     */
    SKELETON(StoryType("skeleton", 25)),
    DOCUMENT_LINK(StoryType("document_link", 20)),

    /**
     * A link to another document drawn as a card: its title and the first lines of its content.
     * Holds the same data as [DOCUMENT_LINK] ([StoryStep.documentLink]), only drawn differently.
     */
    DOCUMENT_CARD(StoryType("document_card", 26)),
    DIVIDER(StoryType("divider", 21)),
    EQUATION(StoryType("equation", 22)),

    /**
     * A card with a link to a web page: [StoryStep.url] holds the address and [StoryStep.text]
     * a short description of the page, written by the AI once the card is synced.
     */
    LINK_CARD(StoryType("link_card", 24)),
    DRAWING(StoryType("drawing", 100)),
    SPREADSHEET(StoryType("spreadsheet", 101)),
    SPREADSHEET_ROW(StoryType("spreadsheet_row", 102)),
    SPREADSHEET_CELL(StoryType("spreadsheet_cell", 103)),
    ;

    companion object {
        /** A type this version does not know (added by a newer app) is read as [TEXT]. */
        fun fromName(stringValue: String): StoryTypes =
            entries.firstOrNull { it.type.name == stringValue } ?: TEXT

        /**
         * The type with this number. A number no type has (a type since removed, like the old
         * headings 12 to 15, or one from a newer client) reads as [TEXT], so its text still shows:
         * one such step must not make a whole document, or a whole sync, fail to load.
         */
        fun fromNumber(number: Int): StoryTypes = entries.firstOrNull { it.type.number == number } ?: TEXT

        /**
         * The [StoryType] stored with [number]. A type this version does not know keeps its number
         * (it is not drawn), so saving the document again doesn't turn it into another type.
         */
        fun storyTypeOf(number: Int): StoryType =
            entries.firstOrNull { it.type.number == number }?.type ?: StoryType(UNKNOWN_NAME, number)

        const val UNKNOWN_NAME = "unknown"
    }
}

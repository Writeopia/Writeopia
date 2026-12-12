import WrModels

/// The step types the editor knows how to draw and edit.
public enum StoryTypes {
    /// Steps that hold editable text and can receive the focus.
    public static let textTypes: Set<Int> = [
        StoryType.title.number,
        StoryType.text.number,
        StoryType.checkItem.number,
        StoryType.unorderedListItem.number,
        StoryType.aiAnswer.number,
        StoryType.codeBlock.number,
    ]

    /// Every type the editor draws. Other types are kept in the document but not shown.
    public static let supported: Set<Int> = textTypes.union([
        StoryType.image.number,
        StoryType.divider.number,
        StoryType.documentLink.number,
        StoryType.documentCard.number,
        StoryType.linkCard.number,
        StoryType.equation.number,
        StoryType.loading.number,
        StoryType.skeleton.number,
        StoryType.space.number,
        StoryType.onDragSpace.number,
        StoryType.lastSpace.number,
    ])

    /// Steps that only exist while editing and are never part of the document.
    public static let ephemeral: Set<Int> = [
        StoryType.loading.number,
        StoryType.skeleton.number,
        StoryType.space.number,
        StoryType.onDragSpace.number,
        StoryType.lastSpace.number,
    ]
}

public extension StoryStep {
    var isTextStep: Bool { StoryTypes.textTypes.contains(type.number) }
    var isTitle: Bool { type.number == StoryType.title.number }
    /// A link to another document, drawn as a line (`documentLink`) or as a card (`documentCard`).
    var isDocumentLink: Bool {
        type.number == StoryType.documentLink.number || type.number == StoryType.documentCard.number
    }
    /// Steps that go back to a regular paragraph on backspace at the start, or on Return when empty.
    var isListLike: Bool {
        type.number == StoryType.checkItem.number ||
            type.number == StoryType.unorderedListItem.number ||
            type.number == StoryType.codeBlock.number
    }

    /// List items suggested by the AI, shown in gray until accepted. Like `AI_SUGGESTION` of the SDK.
    var isAiSuggestion: Bool { hasTag(AiTag.suggestion) }
    /// The first suggestion of a group, which shows the accept and dismiss buttons.
    var isFirstAiSuggestion: Bool { hasTag(AiTag.firstSuggestion) }
}

/// Tags of the steps suggested by the AI, the same as the Compose app.
public enum AiTag {
    public static let suggestion = "AI_SUGGESTION"
    public static let firstSuggestion = "FIRST_AI_SUGGESTION"
}

/// Block tags that can be toggled from the selection menu. Mirrors `Tag` of the Kotlin models.
public enum BlockTag: String, CaseIterable, Sendable {
    case box = "HIGH_LIGHT_BLOCK"
    case card = "CARD_BLOCK"
    case h1 = "H1"
    case h2 = "H2"
    case h3 = "H3"
    case h4 = "H4"

    public static let headings: [BlockTag] = [.h1, .h2, .h3, .h4]

    public var isHeading: Bool { Self.headings.contains(self) }
}

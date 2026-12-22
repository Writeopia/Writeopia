import CoreGraphics
import Foundation

/// A block of content inside a document. See `CLAUDE_CODE_WRITEOPIA_MANUAL.md` for the format.
/// Its `position` is a rank (see `Rank`): a sort key with room between any two, so a step can
/// be added between two others without moving the rest (see `Positions.swift` in the editor).
public struct StoryStep: Codable, Identifiable, Equatable, Hashable, Sendable {
    public let id: String
    public var type: StoryType
    public var text: String?
    public var checked: Bool?
    public var url: String?
    public var path: String?
    public var steps: [StoryStep]
    public var tags: [TagInfo]
    public var spans: [SpanInfo]
    public var position: String
    public var documentLink: DocumentLink?
    /// Group this step belongs to, if any.
    public var parentId: String?
    public var decoration: Decoration?
    /// Epoch milliseconds of the last change of this step, used to merge copies of a document.
    public var lastUpdatedAt: Int64?
    /// Indentation level, `0...maxDepth`: the whole row is drawn `depth` levels to the right, like
    /// a sub-list. Any value set or read is clamped; a title is made and read at 0 (the editor
    /// never indents it). Encoded
    /// only when not 0, so a document without indentation is the same JSON as before (older
    /// Compose clients fail on unknown keys).
    public var depth: Int {
        didSet {
            let clamped = Self.clampedDepth(depth)
            if clamped != depth { depth = clamped }
        }
    }

    /// The deepest indentation level.
    public static let maxDepth = 2

    public static func clampedDepth(_ depth: Int) -> Int {
        Swift.min(Swift.max(depth, 0), maxDepth)
    }

    public init(
        id: String = UUID().uuidString,
        type: StoryType,
        text: String? = nil,
        checked: Bool? = nil,
        url: String? = nil,
        path: String? = nil,
        steps: [StoryStep] = [],
        tags: [TagInfo] = [],
        spans: [SpanInfo] = [],
        position: String,
        documentLink: DocumentLink? = nil,
        parentId: String? = nil,
        decoration: Decoration? = nil,
        lastUpdatedAt: Int64? = nil,
        depth: Int = 0
    ) {
        self.id = id
        self.type = type
        self.text = text
        self.checked = checked
        self.url = url
        self.path = path
        self.steps = steps
        self.tags = tags
        self.spans = spans
        self.position = position
        self.documentLink = documentLink
        self.parentId = parentId
        self.decoration = decoration
        self.lastUpdatedAt = lastUpdatedAt
        self.depth = type.number == StoryType.title.number ? 0 : Self.clampedDepth(depth)
    }

    private enum CodingKeys: String, CodingKey {
        case id, type, text, checked, url, path, steps, tags, spans, position, documentLink, parentId, decoration
        case lastUpdatedAt, depth
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        type = try container.decodeIfPresent(StoryType.self, forKey: .type) ?? .message
        text = try container.decodeIfPresent(String.self, forKey: .text)
        checked = try container.decodeIfPresent(Bool.self, forKey: .checked)
        url = try container.decodeIfPresent(String.self, forKey: .url)
        path = try container.decodeIfPresent(String.self, forKey: .path)
        steps = try container.decodeIfPresent([StoryStep].self, forKey: .steps) ?? []
        tags = try container.decodeIfPresent([TagInfo].self, forKey: .tags) ?? []
        spans = try container.decodeIfPresent([SpanInfo].self, forKey: .spans) ?? []
        // Positions are ranks; a step saved before they were carries a number (an index, or
        // 1.5 between 1 and 2), read as the rank at its whole part, like the Kotlin SDK.
        if let rank = try? container.decodeIfPresent(String.self, forKey: .position) {
            position = rank
        } else if let whole = try? container.decodeIfPresent(Int.self, forKey: .position) {
            position = Rank.at(Swift.max(whole, 0))
        } else if let fraction = try container.decodeIfPresent(Double.self, forKey: .position) {
            position = Rank.at(Swift.max(Int(fraction.rounded(.down)), 0))
        } else {
            position = Rank.first
        }
        documentLink = try container.decodeIfPresent(DocumentLink.self, forKey: .documentLink)
        parentId = try container.decodeIfPresent(String.self, forKey: .parentId)
        decoration = try container.decodeIfPresent(Decoration.self, forKey: .decoration)
        lastUpdatedAt = try container.decodeIfPresent(Int64.self, forKey: .lastUpdatedAt)
        let depth = (try? container.decodeIfPresent(Int.self, forKey: .depth)) ?? 0
        self.depth = type.number == StoryType.title.number ? 0 : Self.clampedDepth(depth)
    }

    /// Like the synthesized encoding (nil optionals left out), with `depth` left out at 0.
    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(type, forKey: .type)
        try container.encodeIfPresent(text, forKey: .text)
        try container.encodeIfPresent(checked, forKey: .checked)
        try container.encodeIfPresent(url, forKey: .url)
        try container.encodeIfPresent(path, forKey: .path)
        try container.encode(steps, forKey: .steps)
        try container.encode(tags, forKey: .tags)
        try container.encode(spans, forKey: .spans)
        try container.encode(position, forKey: .position)
        try container.encodeIfPresent(documentLink, forKey: .documentLink)
        try container.encodeIfPresent(parentId, forKey: .parentId)
        try container.encodeIfPresent(decoration, forKey: .decoration)
        try container.encodeIfPresent(lastUpdatedAt, forKey: .lastUpdatedAt)
        if depth != 0 {
            try container.encode(depth, forKey: .depth)
        }
    }

    /// Same content, ignoring the position and the timestamp. Used to find the steps changed by
    /// an edit.
    public func hasSameContent(as other: StoryStep) -> Bool {
        var this = self
        var that = other
        this.position = Rank.none
        that.position = Rank.none
        this.lastUpdatedAt = nil
        that.lastUpdatedAt = nil
        return this == that
    }

    public func hasTag(_ tag: String) -> Bool {
        tags.contains { $0.tag == tag }
    }

    /// Heading level (1...4) when the step is tagged as a heading.
    public var headingLevel: Int? {
        for level in 1...4 where hasTag("H\(level)") {
            return level
        }
        return nil
    }
}

public struct StoryType: Codable, Equatable, Hashable, Sendable {
    public let name: String
    public let number: Int

    public init(name: String, number: Int) {
        self.name = name
        self.number = number
    }

    public static let message = StoryType(name: "message", number: 0)
    /// Same as `message`, named like `StoryTypes.TEXT` in the SDK.
    public static let text = message
    public static let image = StoryType(name: "image", number: 2)
    public static let space = StoryType(name: "space", number: 7)
    public static let lastSpace = StoryType(name: "last_space", number: 8)
    public static let checkItem = StoryType(name: "check_item", number: 10)
    public static let title = StoryType(name: "title", number: 11)
    public static let unorderedListItem = StoryType(name: "unordered_list_item", number: 16)
    public static let onDragSpace = StoryType(name: "on_drag_space", number: 17)
    public static let aiAnswer = StoryType(name: "ai_answer", number: 18)
    public static let loading = StoryType(name: "loading", number: 19)
    /// A placeholder drawn where text is being rewritten by the AI. Never saved: its text is
    /// the text it replaced, so the drawer takes about the same room.
    public static let skeleton = StoryType(name: "skeleton", number: 25)
    public static let documentLink = StoryType(name: "document_link", number: 20)
    /// A link to another document drawn as a card with its title and first lines. Holds the
    /// same data as `documentLink`, only drawn differently.
    public static let documentCard = StoryType(name: "document_card", number: 26)
    public static let divider = StoryType(name: "divider", number: 21)
    public static let codeBlock = StoryType(name: "code_block", number: 23)
    /// A card for a pasted web address: `url` is the address, `text` the description the
    /// backend AI writes for the page.
    public static let linkCard = StoryType(name: "link_card", number: 24)
    /// A math equation: `text` is its LaTeX, `url` the picture the backend rendered of it (black
    /// glyphs on a transparent background, `EquationImage.scale` pixels per point).
    public static let equation = StoryType(name: "equation", number: 22)
    /// Free drawing; the strokes are stored as JSON in the text of the step.
    public static let drawing = StoryType(name: "drawing", number: 100)
}

public struct TagInfo: Codable, Equatable, Hashable, Sendable {
    public let tag: String
    public let position: Int

    public init(tag: String, position: Int = 0) {
        self.tag = tag
        self.position = position
    }
}

public struct SpanInfo: Codable, Equatable, Hashable, Sendable {
    public let start: Int
    public let end: Int
    public let span: String
    public let extra: String?

    public init(start: Int, end: Int, span: String, extra: String? = nil) {
        self.start = start
        self.end = end
        self.span = span
        self.extra = extra
    }
}

public struct Decoration: Codable, Equatable, Hashable, Sendable {
    public let backgroundColor: Int?

    public init(backgroundColor: Int? = nil) {
        self.backgroundColor = backgroundColor
    }
}

public struct DocumentLink: Codable, Equatable, Hashable, Sendable {
    public let id: String
    public let title: String?

    public init(id: String, title: String? = nil) {
        self.id = id
        self.title = title
    }
}

/// How the pictures of equations are drawn, the same as `EquationImage` of the Kotlin models: the
/// backend renders at `scale` pixels per point, and the apps show the picture at its pixel size
/// over `scale`, tinted with the text color.
public enum EquationImage {
    public static let scale: CGFloat = 3
}

import Foundation

/// Every text of a presentation made by the cloud AI, slide by slide, in order. The page keeps
/// exactly this JSON in `<script type="application/json" id="writeopia-content">` and draws each
/// text into the elements marked `data-wr="<slide id>.<field key>"`, so editing the texts only
/// replaces that block. Mirrors `WebPresentationContentApi` of the Compose app.
public struct WebPresentationContent: Codable, Equatable, Sendable {
    public var slides: [WebPresentationSlide]

    public init(slides: [WebPresentationSlide]) {
        self.slides = slides
    }

    private enum CodingKeys: String, CodingKey { case slides }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        slides = try container.decodeIfPresent([WebPresentationSlide].self, forKey: .slides) ?? []
    }
}

/// One slide (or card, scene…): `id` like `s1`, its texts in the order they show.
public struct WebPresentationSlide: Codable, Equatable, Sendable, Identifiable {
    public let id: String
    public var fields: [WebPresentationField]

    public init(id: String, fields: [WebPresentationField]) {
        self.id = id
        self.fields = fields
    }

    private enum CodingKeys: String, CodingKey { case id, fields }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        fields = try container.decodeIfPresent([WebPresentationField].self, forKey: .fields) ?? []
    }
}

/// One text of a slide: `key` like `title` or `point1`, unique within its slide.
public struct WebPresentationField: Codable, Equatable, Sendable, Identifiable {
    public let key: String
    public var text: String

    public var id: String { key }

    public init(key: String, text: String) {
        self.key = key
        self.text = text
    }

    /// A readable label for the key: `title` → "Title", `point1` → "Point 1", `sub_title` → "Sub title".
    public var label: String {
        var words = ""
        var previous: Character?
        for character in key {
            if character == "_" || character == "-" {
                words.append(" ")
            } else if let previous, character.isNumber, !previous.isNumber, previous != "_", previous != "-" {
                words.append(" ")
                words.append(character)
            } else if let previous, character.isUppercase, previous.isLowercase {
                words.append(" ")
                words.append(Character(character.lowercased()))
            } else {
                words.append(character)
            }
            previous = character
        }
        let trimmed = words.trimmingCharacters(in: .whitespaces)
        guard let first = trimmed.first else { return key }
        return first.uppercased() + trimmed.dropFirst()
    }
}

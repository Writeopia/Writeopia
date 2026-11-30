import Foundation

/// A presentation Claude Code wrote as a web page and published: `url` opens it, for anyone with
/// the link. Mirrors `WebPresentation` of the Compose app.
public struct WebPresentation: Codable, Equatable, Sendable, Identifiable {
    public let id: String
    public let documentId: String
    public let title: String
    public let url: String
    public let updatedAt: Int64

    public init(id: String, documentId: String, title: String, url: String, updatedAt: Int64) {
        self.id = id
        self.documentId = documentId
        self.title = title
        self.url = url
        self.updatedAt = updatedAt
    }
}

/// Why a presentation could not be published, in the words Claude Code reads.
public struct WebPresentationError: LocalizedError, Equatable {
    public let message: String

    public init(_ message: String) { self.message = message }

    public var errorDescription: String? { message }
}

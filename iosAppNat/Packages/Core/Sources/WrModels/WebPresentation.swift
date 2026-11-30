import Foundation

/// A presentation Claude Code wrote as a web page and published: `url` opens it, for anyone with
/// the link. Mirrors `WebPresentation` of the Compose app.
public struct WebPresentation: Codable, Equatable, Sendable, Identifiable {
    public static let rootFolder = "root"

    public let id: String
    public let documentId: String
    public let title: String
    public let url: String
    public let updatedAt: Int64
    /// The folder whose documents menu shows it, `rootFolder` for the top level.
    public let folderId: String

    public init(id: String, documentId: String, title: String, url: String, updatedAt: Int64, folderId: String = rootFolder) {
        self.id = id
        self.documentId = documentId
        self.title = title
        self.url = url
        self.updatedAt = updatedAt
        self.folderId = folderId
    }

    private enum CodingKeys: String, CodingKey {
        case id, documentId, title, url, updatedAt, folderId
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        documentId = try container.decode(String.self, forKey: .documentId)
        title = try container.decode(String.self, forKey: .title)
        url = try container.decode(String.self, forKey: .url)
        updatedAt = try container.decode(Int64.self, forKey: .updatedAt)
        folderId = try container.decodeIfPresent(String.self, forKey: .folderId) ?? Self.rootFolder
    }
}

public extension Notification.Name {
    /// A presentation was published or unpublished from this app (by Claude Code or in a menu):
    /// the screens that show them read them again.
    static let webPresentationsChanged = Notification.Name("io.writeopia.webPresentationsChanged")
}

/// Why a presentation could not be published, in the words Claude Code reads.
public struct WebPresentationError: LocalizedError, Equatable {
    public let message: String

    public init(_ message: String) { self.message = message }

    public var errorDescription: String? { message }
}

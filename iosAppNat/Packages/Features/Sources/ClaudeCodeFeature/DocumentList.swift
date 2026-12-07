import Foundation
import Writeopia

/// A document as Claude Code sees it in a folder listing.
public struct LiveDocument: Equatable, Sendable {
    public let id: String
    public let title: String

    public init(id: String, title: String) {
        self.id = id
        self.title = title
    }
}

/// The answer of list_documents: the documents of one folder, by title, each with its
/// document_id, and how to link to one. Mirrors `DocumentList.kt` word for word.
enum DocumentList {
    static func describe(folder: LiveFolder?, documents: [LiveDocument]) -> String {
        let place = folder.map { "\"\($0.name)\" (folder_id: \($0.id))" } ?? "the top level"
        if documents.isEmpty { return "Writeopia has no documents in \(place)." }

        let lines = documents
            .map { document -> LiveDocument in
                let title = document.title.trimmingCharacters(in: .whitespacesAndNewlines)
                return LiveDocument(id: document.id, title: title.isEmpty ? "Untitled" : title)
            }
            .enumerated()
            .sorted { a, b in
                let (x, y) = (a.element.title.lowercased(), b.element.title.lowercased())
                return x == y ? a.offset < b.offset : x < y
            }
            .map { "- \($0.element.title) (document_id: \($0.element.id))" }
            .joined(separator: "\n")

        return "Documents in \(place) (\(documents.count)):\n\(lines)\n\n" +
            "To link to one, write a line holding only [its title](\(LiveMarkdown.documentLinkPrefix)<document_id>)."
    }
}

import Foundation
import WrModels
import WrNetwork

/// Publishing the presentations Claude Code writes as web pages. Abstracted so Claude Code's tools
/// can be tested offline.
public protocol WebPresentationPublishing: AnyObject {
    /// Publishes `html`; with `presentationId`, replaces that presentation's page and keeps its
    /// link. `folderId` is the folder whose documents menu shows it; nil keeps the folder of a
    /// presentation published before (the top level for a new one).
    func publish(documentId: String, title: String, html: String, presentationId: String?, folderId: String?) async throws -> WebPresentation
    func presentations(ofDocument documentId: String) async throws -> [WebPresentation]
    /// Every presentation of the workspace, for the documents menu.
    func workspacePresentations() async throws -> [WebPresentation]
    /// Moves the presentation to `folderId` and/or sets the person's `favorite`, without its page.
    /// Throws `APIError.notFound` when the workspace has no such presentation.
    func update(id: String, folderId: String?, favorite: Bool?) async throws -> WebPresentation
    /// Takes the page down: its link stops working.
    func unpublish(id: String) async throws
}

/// The presentation button of the editor with the cloud AI: the backend has the AI write a deck of
/// the document as a web page and publishes it, in the folder of the document.
public protocol WebPresentationGenerating: AnyObject {
    /// The published page. The document must be on the backend (synced).
    func generatePresentation(documentId: String) async throws -> WebPresentation
}

/// The presentations written as web pages of an online workspace: the backend puts each page in a
/// public bucket and answers with its link. Mirrors `WebPresentationsApi.kt`: the errors read the
/// same, since Claude Code is told them.
public final class WebPresentationsAPI: WebPresentationPublishing, WebPresentationGenerating {
    private let client: APIClient
    private let workspaceId: String

    public init(client: APIClient, workspaceId: String) {
        self.client = client
        self.workspaceId = workspaceId
    }

    private var base: String { "api/docs/workspace/\(workspaceId)" }

    private struct PublishBody: Encodable {
        var title: String
        var html: String
        var presentationId: String?
        var folderId: String?
    }

    private struct PublishResponse: Decodable {
        var presentation: WebPresentation?
        var error: String?
    }

    private struct ListResponse: Decodable {
        var presentations: [WebPresentation]
    }

    public func publish(documentId: String, title: String, html: String, presentationId: String?, folderId: String?) async throws -> WebPresentation {
        let response: PublishResponse = try await translated(presentationId: presentationId) {
            try await client.send(
                .post,
                "\(base)/document/\(documentId)/web-presentations",
                body: PublishBody(title: title, html: html, presentationId: presentationId, folderId: folderId)
            )
        }
        guard let presentation = response.presentation else {
            throw WebPresentationError(response.error ?? "The presentation could not be published.")
        }
        NotificationCenter.default.post(name: .webPresentationsChanged, object: nil)
        return presentation
    }

    private struct GenerateBody: Encodable {
        var folderId: String?
    }

    public func generatePresentation(documentId: String) async throws -> WebPresentation {
        let response: PublishResponse
        do {
            response = try await client.send(
                .post,
                "\(base)/document/\(documentId)/web-presentations/generate",
                body: GenerateBody(folderId: nil)
            )
        } catch let error as APIError {
            throw Self.translateGeneration(error)
        }
        guard let presentation = response.presentation else {
            throw WebPresentationError(response.error ?? "The AI could not make the presentation. Please try again.")
        }
        NotificationCenter.default.post(name: .webPresentationsChanged, object: nil)
        return presentation
    }

    /// The texts of the backend (`WebPresentationsRouting.kt`), which `APIClient` doesn't read
    /// back for these statuses, and those of `WebPresentationsApi.generate` in the Compose apps.
    static func translateGeneration(_ error: APIError) -> Error {
        switch error {
        case .notFound:
            WebPresentationError("The document was not found on the server. Sync it and try again.")
        case .unexpectedStatus(503):
            WebPresentationError("The cloud AI is not available right now.")
        case .unexpectedStatus(504):
            WebPresentationError("The AI took too long to write the slides. Please try again.")
        case .unexpectedStatus(500):
            WebPresentationError("The AI could not make the presentation. Please try again.")
        default:
            translate(error, presentationId: nil)
        }
    }

    public func presentations(ofDocument documentId: String) async throws -> [WebPresentation] {
        let response: ListResponse = try await translated(presentationId: nil) {
            try await client.get("\(base)/document/\(documentId)/web-presentations")
        }
        return response.presentations
    }

    private struct UpdateBody: Encodable {
        var folderId: String?
        var favorite: Bool?
    }

    public func update(id: String, folderId: String?, favorite: Bool?) async throws -> WebPresentation {
        let response: PublishResponse = try await translated(presentationId: nil) {
            try await client.send(.put, "\(base)/web-presentation/\(id)", body: UpdateBody(folderId: folderId, favorite: favorite))
        }
        guard let presentation = response.presentation else {
            throw WebPresentationError(response.error ?? "The presentation could not be changed.")
        }
        return presentation
    }

    public func workspacePresentations() async throws -> [WebPresentation] {
        let response: ListResponse = try await translated(presentationId: nil) {
            try await client.get("\(base)/web-presentations")
        }
        return response.presentations
    }

    public func unpublish(id: String) async throws {
        do {
            try await translated(presentationId: nil) {
                try await client.perform(.delete, "\(base)/web-presentation/\(id)")
            }
        } catch APIError.notFound {
            // Already gone is as good as unpublished.
        }
        NotificationCenter.default.post(name: .webPresentationsChanged, object: nil)
    }

    private func translated<T>(presentationId: String?, _ call: () async throws -> T) async throws -> T {
        do {
            return try await call()
        } catch let error as APIError {
            throw Self.translate(error, presentationId: presentationId)
        }
    }

    static func translate(_ error: APIError, presentationId: String?) -> Error {
        switch error {
        case .unauthorized:
            WebPresentationError("The Writeopia session ended. Sign in again in the app.")
        case .forbidden:
            WebPresentationError("Publishing presentations needs a premium account in an online workspace.")
        case .unexpectedStatus(413):
            WebPresentationError("The page is too large to publish (at most 3 MB).")
        case .notFound where presentationId != nil:
            WebPresentationError("No presentation with the id \(presentationId ?? "") in this workspace.")
        case .badRequest(let message):
            WebPresentationError(message ?? "The request was not valid.")
        default:
            error
        }
    }
}

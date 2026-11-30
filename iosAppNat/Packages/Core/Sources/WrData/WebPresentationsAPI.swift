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

/// The presentations written as web pages of an online workspace: the backend puts each page in a
/// public bucket and answers with its link. Mirrors `WebPresentationsApi.kt`: the errors read the
/// same, since Claude Code is told them.
public final class WebPresentationsAPI: WebPresentationPublishing {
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

import Foundation
import Testing
import WrModels
import WrNetwork
@testable import WrData

/// The errors of publishing read like `WebPresentationsApi.kt`: Claude Code is told them.
@Suite struct WebPresentationsAPITests {
    private func message(_ error: APIError, presentationId: String? = nil) -> String {
        WebPresentationsAPI.translate(error, presentationId: presentationId).localizedDescription
    }

    @Test func theErrorsReadLikeTheComposeApp() {
        #expect(message(.unauthorized) == "The Writeopia session ended. Sign in again in the app.")
        #expect(message(.forbidden("premium")) == "Publishing presentations needs a premium account in an online workspace.")
        #expect(message(.unexpectedStatus(413)) == "The page is too large to publish (at most 3 MB).")
        #expect(message(.badRequest("The title is required.")) == "The title is required.")
        #expect(message(.notFound, presentationId: "p9") == "No presentation with the id p9 in this workspace.")
    }

    @Test func theErrorsOfGeneratingReadLikeTheBackend() {
        func generating(_ error: APIError) -> String { WebPresentationsAPI.translateGeneration(error).localizedDescription }

        #expect(generating(.notFound) == "The document was not found on the server. Sync it and try again.")
        #expect(generating(.unexpectedStatus(503)) == "The cloud AI is not available right now.")
        #expect(generating(.unexpectedStatus(504)) == "The AI took too long to write the slides. Please try again.")
        #expect(generating(.unexpectedStatus(500)) == "The AI could not make the presentation. Please try again.")
        #expect(generating(.forbidden(nil)) == "Publishing presentations needs a premium account in an online workspace.")
        #expect(generating(.quotaExceeded) == "You reached today's limit of presentations. Try again tomorrow.")
    }

    @Test func otherErrorsStayAsTheyAre() {
        #expect(WebPresentationsAPI.translate(.offline, presentationId: nil) as? APIError == .offline)
    }

    @Test func aPresentationDecodesFromTheBackend() throws {
        let json = #"{"id":"p1","documentId":"d1","title":"Sky","url":"https://pages.test/p1","sizeBytes":12,"createdAt":1,"updatedAt":2}"#
        let presentation = try JSONDecoder().decode(WebPresentation.self, from: Data(json.utf8))

        #expect(presentation == WebPresentation(id: "p1", documentId: "d1", title: "Sky", url: "https://pages.test/p1", updatedAt: 2, createdAt: 1))
    }
}

import Foundation
import Testing
import WriteopiaUI
import WrModels
@testable import ClaudeCodeFeature

/// The same cases as `PresentationsTest.kt`: both apps answer publish_presentation and
/// list_presentations word for word.
private final class FakePresentations: LiveDocumentsWriting {
    var published: [(documentId: String?, title: String, html: String, presentationId: String?, folderId: String?)] = []
    var existing: [WebPresentation] = []

    func create(title: String, markdown: String?, folderId: String?) async -> LiveOutcome { .finished }
    func append(documentId: String?, markdown: String) async -> LiveOutcome { .finished }
    func createFolder(name: String, parentId: String?) async -> LiveOutcome { .finished }
    func listFolders() async -> LiveOutcome { .finished }
    func listDocuments(folderId: String?) async -> LiveOutcome { .finished }
    func finish() async -> LiveOutcome { .finished }
    func setHeaderImage(documentId: String?, description: String?) async -> LiveOutcome { .finished }
    func listTags() async -> LiveOutcome { .finished }
    func currentPlace(includeContent: Bool) async -> LiveOutcome { .finished }
    func addTags(documentId: String?, names: [String]) async -> LiveOutcome { .finished }
    func search(query: String, limit: Int) async -> LiveOutcome { .finished }
    func read(documentId: String, offset: Int) async -> LiveOutcome { .finished }

    func publishPresentation(documentId: String?, title: String, html: String, presentationId: String?, folderId: String?) async -> LiveOutcome {
        published.append((documentId, title, html, presentationId, folderId))
        let id = presentationId ?? "p1"
        return .presentationPublished(
            WebPresentation(
                id: id,
                documentId: documentId ?? "doc-open",
                title: title.trimmingCharacters(in: .whitespaces),
                url: "https://pages.test/presentations/ws/\(id)/index.html",
                updatedAt: 1,
                folderId: folderId ?? (presentationId == nil ? "plans" : "kept")
            ),
            replaced: presentationId != nil
        )
    }

    func listPresentations(documentId: String?) async -> LiveOutcome {
        .presentations(documentId: documentId ?? "", existing.filter { $0.documentId == documentId })
    }
}

private func call(_ documents: LiveDocumentsWriting, _ name: String, _ arguments: [String: String]) async -> (String, Bool) {
    let body = try! JSONSerialization.data(withJSONObject: [
        "jsonrpc": "2.0", "id": 1, "method": "tools/call",
        "params": ["name": name, "arguments": arguments],
    ])
    let answer = (try? JSONSerialization.jsonObject(with: await McpHandler(documents: documents, serverVersion: "t").handle(body) ?? Data()))
        as? [String: Any] ?? [:]
    let result = answer["result"] as? [String: Any]
    let text = ((result?["content"] as? [[String: Any]])?.first?["text"] as? String) ?? ""
    return (text, result?["isError"] as? Bool ?? false)
}

private let page = "<!doctype html><html><body><section>Slide</section></body></html>"

@Suite struct PresentationsTests {
    @Test func aPublishedPresentationAnswersItsLink() async {
        let (text, isError) = await call(FakePresentations(), "publish_presentation", ["title": "Roadmap", "html": page])

        #expect(!isError)
        #expect(text ==
            "Published \"Roadmap\" (presentation_id: p1) for the document doc-open, in the folder plans: " +
            "https://pages.test/presentations/ws/p1/index.html\nAnyone with the link can open it. To change " +
            "it, call publish_presentation again with this presentation_id: the link stays the same.")
    }

    @Test func publishingAgainKeepsTheLink() async {
        let documents = FakePresentations()
        let (text, isError) = await call(
            documents,
            "publish_presentation",
            ["title": "Roadmap", "html": page, "document_id": "doc-1", "presentation_id": "p9"]
        )

        #expect(!isError)
        #expect(text ==
            "Published the new version of \"Roadmap\" (presentation_id: p9), in the folder kept: " +
            "https://pages.test/presentations/ws/p9/index.html\nThe link is the same as before; a browser may " +
            "show the old version for up to a minute.")
        #expect(documents.published.first?.presentationId == "p9")
    }

    @Test func theFolderIdReachesThePublisher() async {
        let documents = FakePresentations()
        let (text, _) = await call(
            documents,
            "publish_presentation",
            ["title": "Roadmap", "html": page, "document_id": "d", "folder_id": "talks"]
        )

        #expect(documents.published.first?.folderId == "talks")
        #expect(text.hasPrefix("Published \"Roadmap\" (presentation_id: p1) for the document d, in the folder talks: "))
    }

    @Test func theTitleAndThePageAreRequired() async {
        let documents = FakePresentations()
        let noPage = await call(documents, "publish_presentation", ["title": "Roadmap", "document_id": "d"])
        let noTitle = await call(documents, "publish_presentation", ["html": page, "document_id": "d"])

        #expect(noPage.0 == "The html is required: the whole page of the presentation." && noPage.1)
        #expect(noTitle.0 == "The title is required." && noTitle.1)
        #expect(documents.published.isEmpty)
    }

    @Test func listsThePresentationsOfADocument() async {
        let documents = FakePresentations()
        let empty = await call(documents, "list_presentations", ["document_id": "d"])
        #expect(empty.0 == "The document d has no published presentations. Publish one with publish_presentation.")
        #expect(!empty.1)

        documents.existing = [
            WebPresentation(id: "p1", documentId: "d", title: "Roadmap", url: "https://pages.test/a", updatedAt: 1),
            WebPresentation(id: "p2", documentId: "d", title: "Q3", url: "https://pages.test/b", updatedAt: 2),
        ]
        let listed = await call(documents, "list_presentations", ["document_id": "d"])
        #expect(listed.0 ==
            "Published presentations of the document d (2):\n" +
            "- \"Roadmap\" (presentation_id: p1): https://pages.test/a\n" +
            "- \"Q3\" (presentation_id: p2): https://pages.test/b")
    }

    @Test func anAppThatCantPublishSaysSo() async {
        final class Plain: LiveDocumentsWriting {
            func create(title: String, markdown: String?, folderId: String?) async -> LiveOutcome { .finished }
            func append(documentId: String?, markdown: String) async -> LiveOutcome { .finished }
            func createFolder(name: String, parentId: String?) async -> LiveOutcome { .finished }
            func listFolders() async -> LiveOutcome { .finished }
            func listDocuments(folderId: String?) async -> LiveOutcome { .finished }
            func finish() async -> LiveOutcome { .finished }
            func setHeaderImage(documentId: String?, description: String?) async -> LiveOutcome { .finished }
            func listTags() async -> LiveOutcome { .finished }
            func currentPlace(includeContent: Bool) async -> LiveOutcome { .finished }
            func addTags(documentId: String?, names: [String]) async -> LiveOutcome { .finished }
            func search(query: String, limit: Int) async -> LiveOutcome { .finished }
            func read(documentId: String, offset: Int) async -> LiveOutcome { .finished }
        }
        let (text, isError) = await call(Plain(), "list_presentations", ["document_id": "d"])

        #expect(text == "This Writeopia app can't publish presentations." && isError)
    }
}

/// `LiveDocuments` itself, without a session: what it refuses before reaching the cloud.
@Suite(.serialized) struct LivePresentationsTests {
    private func documents(_ editors: LiveEditors = LiveEditors()) -> LiveDocuments {
        LiveDocuments(session: { nil }, editors: editors)
    }

    @Test func withoutADocumentOpenNorAnIdNothingIsPublished() async {
        let outcome = await documents().publishPresentation(documentId: nil, title: "R", html: page, presentationId: nil, folderId: nil)

        #expect(outcome == .failed(
            "No document is open in Writeopia. Pass the document_id of the document the presentation is about."
        ))
    }

    @Test func theOfflineWorkspaceCantPublish() async {
        let outcome = await documents().publishPresentation(documentId: "d", title: "R", html: page, presentationId: nil, folderId: nil)

        #expect(outcome == .failed(LiveDocuments.offline))
        #expect(LiveDocuments.offline ==
            "Presentations are published by the Writeopia cloud: the person must sign in to an online " +
            "workspace (premium) in the app. The offline workspace can't publish.")
    }

    @Test func aPageTooLargeIsRefusedBeforeReachingTheCloud() async {
        let html = String(repeating: "a", count: LiveDocuments.maxPresentationBytes + 1)
        let outcome = await documents().publishPresentation(documentId: "d", title: "Big", html: html, presentationId: nil, folderId: nil)

        guard case let .failed(reason) = outcome else {
            Issue.record("Expected a failure, got \(outcome)")
            return
        }
        #expect(reason.hasPrefix("The page has \(html.utf8.count) bytes"))
    }

    @Test func rightAfterThePersonStoppedClaudeNothingIsPublished() async {
        let editors = LiveEditors()
        editors.stop()

        let outcome = await documents(editors).publishPresentation(documentId: "d", title: "R", html: page, presentationId: nil, folderId: nil)

        #expect(outcome == .stopped)
    }
}

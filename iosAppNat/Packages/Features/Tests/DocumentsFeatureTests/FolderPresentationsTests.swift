import Foundation
import Testing
import WrData
import WrModels
@testable import DocumentsFeature

/// The same cases as `FolderPresentationsTest.kt`.
private final class FakePublisher: WebPresentationPublishing {
    var pages: [WebPresentation] = [
        WebPresentation(id: "inTalks", documentId: "d", title: "inTalks", url: "https://pages.test/a", updatedAt: 1, folderId: "talks"),
        WebPresentation(id: "atTop", documentId: "d", title: "atTop", url: "https://pages.test/b", updatedAt: 1, folderId: "root"),
        WebPresentation(id: "orphan", documentId: "d", title: "orphan", url: "https://pages.test/c", updatedAt: 1, folderId: "deleted"),
    ]
    var unpublished: [String] = []

    func publish(documentId: String, title: String, html: String, presentationId: String?, folderId: String?) async throws -> WebPresentation {
        throw WebPresentationError("not used")
    }

    func presentations(ofDocument documentId: String) async throws -> [WebPresentation] { [] }

    func workspacePresentations() async throws -> [WebPresentation] { pages }

    func unpublish(id: String) async throws {
        unpublished.append(id)
        pages.removeAll { $0.id == id }
    }
}

@Suite struct FolderPresentationsTests {
    private func model(_ folderId: String?, publisher: FakePublisher? = FakePublisher()) -> FolderPresentationsModel {
        FolderPresentationsModel(folderId: folderId, publisher: publisher, folderExists: { $0 == "talks" })
    }

    @Test func aFolderShowsThePresentationsPublishedIntoIt() async {
        let talks = model("talks")
        await talks.load()

        #expect(talks.presentations.map(\.id) == ["inTalks"])
    }

    @Test func theTopLevelAlsoShowsThePresentationsWhoseFolderIsGone() async {
        let top = model("root")
        await top.load()

        #expect(Set(top.presentations.map(\.id)) == ["atTop", "orphan"])
    }

    @Test func unpublishingTakesTheCardAway() async {
        let publisher = FakePublisher()
        let talks = model("talks", publisher: publisher)
        await talks.load()

        await talks.unpublish(talks.presentations[0])

        #expect(talks.presentations.isEmpty)
        #expect(publisher.unpublished == ["inTalks"])
    }

    @Test func favoritesTagsAndTheOfflineSpaceShowNone() async {
        let favorites = model(nil)
        let offline = model("talks", publisher: nil)
        await favorites.load()
        await offline.load()

        #expect(favorites.presentations.isEmpty && offline.presentations.isEmpty)
    }
}

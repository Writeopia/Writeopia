import Foundation
import Testing
import WrModels
@testable import DocumentsFeature

/// The same cases as the folder rules of `NotesUseCase.kt`.
@Suite struct FolderPresentationsTests {
    private let all = [
        WebPresentation(id: "inTalks", documentId: "d", title: "inTalks", url: "https://slides.test/a", updatedAt: 1, folderId: "talks"),
        WebPresentation(id: "atTop", documentId: "d", title: "atTop", url: "https://slides.test/b", updatedAt: 1, folderId: "root"),
        WebPresentation(id: "orphan", documentId: "d", title: "orphan", url: "https://slides.test/c", updatedAt: 1, folderId: "deleted"),
    ]

    @Test func aFolderShowsThePresentationsPublishedIntoIt() async {
        let shown = await FolderPresentations.of(folderId: "talks", in: all) { $0 == "talks" }
        #expect(shown.map(\.id) == ["inTalks"])
    }

    @Test func theTopLevelAlsoShowsThePresentationsWhoseFolderIsGone() async {
        let shown = await FolderPresentations.of(folderId: "root", in: all) { $0 == "talks" }
        #expect(Set(shown.map(\.id)) == ["atTop", "orphan"])
    }

    @Test func aPresentationIsAnItemOfTheMenu() {
        let item = FolderItem.presentation(all[0])
        #expect(item.isPresentation && !item.isFolder)
        #expect(item.route == nil)
        #expect(FolderItem.Payload(item.payload.rawValue) == FolderItem.Payload(kind: .presentation, id: "inTalks"))
    }
}

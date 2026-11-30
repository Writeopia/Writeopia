import Foundation
import Testing
import WrModels
import WrNetwork
@testable import WrData

/// The same cases as `WebPresentationsRepositoryTest.kt`.
private final class MemoryPresentationStore: WebPresentationStoring {
    var rows: [String: StoredWebPresentation] = [:]

    func storedWebPresentations(workspaceId: String) throws -> [StoredWebPresentation] {
        rows.values.filter { $0.workspaceId == workspaceId }
    }

    func storeWebPresentations(_ presentations: [StoredWebPresentation]) throws {
        for stored in presentations { rows[stored.presentation.id] = stored }
    }

    func deleteWebPresentations(ids: [String]) throws {
        for id in ids { rows[id] = nil }
    }
}

private final class FakePresentationsBackend: WebPresentationPublishing {
    var online = true
    var remote: [WebPresentation] = [
        WebPresentation(id: "p1", documentId: "d", title: "p1", url: "https://slides.test/p1", updatedAt: 2),
        WebPresentation(id: "p2", documentId: "d", title: "p2", url: "https://slides.test/p2", updatedAt: 2, folderId: "talks", favorite: true),
    ]
    var updates: [(id: String, folderId: String?, favorite: Bool?)] = []

    func publish(documentId: String, title: String, html: String, presentationId: String?, folderId: String?) async throws -> WebPresentation {
        throw APIError.offline
    }

    func presentations(ofDocument documentId: String) async throws -> [WebPresentation] { [] }

    func workspacePresentations() async throws -> [WebPresentation] {
        guard online else { throw APIError.offline }
        return remote
    }

    func update(id: String, folderId: String?, favorite: Bool?) async throws -> WebPresentation {
        guard online else { throw APIError.offline }
        guard let index = remote.firstIndex(where: { $0.id == id }) else { throw APIError.notFound }
        updates.append((id, folderId, favorite))
        if let folderId { remote[index].folderId = folderId }
        if let favorite { remote[index].favorite = favorite }
        return remote[index]
    }

    func unpublish(id: String) async throws {
        guard online else { throw APIError.offline }
        remote.removeAll { $0.id == id }
    }
}

@Suite struct WebPresentationsRepositoryTests {
    private let store = MemoryPresentationStore()
    private let backend = FakePresentationsBackend()
    /// A workspace of its own per test: what the repositories share (unpublished ids, the sync
    /// queue) is kept by workspace, and the tests run in parallel.
    private let workspaceId = "w-\(UUID().uuidString)"
    private var repository: WebPresentationsRepository { WebPresentationsRepository(store: store, api: backend, workspaceId: workspaceId) }

    private func cards() -> [String: String] {
        Dictionary(uniqueKeysWithValues: repository.presentations().map { ($0.id, "\($0.folderId)|\($0.favorite)") })
    }

    @Test func aSyncKeepsALocalCopyOfEveryCard() async {
        #expect(await repository.sync())
        #expect(cards() == ["p1": "root|false", "p2": "talks|true"])
    }

    @Test func theCardsStayOfflineAndChangesMadeOfflineAreSentLater() async {
        await repository.sync()
        backend.online = false

        repository.move(ids: ["p1"], to: "talks")
        repository.setFavorite(ids: ["p1"], favorite: true)
        #expect(await repository.sync() == false)
        #expect(cards()["p1"] == "talks|true")

        backend.online = true
        #expect(await repository.sync())
        #expect(backend.updates.count == 1)
        #expect(backend.updates.first?.folderId == "talks" && backend.updates.first?.favorite == true)
        #expect(cards()["p1"] == "talks|true")

        // Sent once: nothing pending any more.
        await repository.sync()
        #expect(backend.updates.count == 1)
    }

    @Test func aPresentationUnpublishedElsewhereLeavesTheMenu() async {
        await repository.sync()
        backend.remote.removeAll { $0.id == "p2" }

        await repository.sync()

        #expect(Set(cards().keys) == ["p1"])
    }

    @Test func unpublishingNeedsTheBackend() async {
        await repository.sync()
        backend.online = false
        await #expect(throws: (any Error).self) { try await repository.unpublish(ids: ["p1"]) }
        #expect(Set(cards().keys) == ["p1", "p2"])

        backend.online = true
        try? await repository.unpublish(ids: ["p1"])
        #expect(Set(cards().keys) == ["p2"])
    }
}

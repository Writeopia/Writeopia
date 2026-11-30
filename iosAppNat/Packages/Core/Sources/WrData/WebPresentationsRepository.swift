import Foundation
import WrModels
import WrNetwork

/// Where the local copies of the published presentations are kept (the app database).
public protocol WebPresentationStoring: AnyObject {
    func storedWebPresentations(workspaceId: String) throws -> [StoredWebPresentation]
    func storeWebPresentations(_ presentations: [StoredWebPresentation]) throws
    func deleteWebPresentations(ids: [String]) throws
}

/// The presentations Claude Code published, as the documents menu shows them: a local copy of each
/// card (title, link, folder, favorite; never the page), so they show offline. Moves and favorites
/// are kept here first and sent to the backend by `sync`, like the pending favorites of the
/// documents; unpublishing needs the backend. Mirrors `WebPresentationsRepository.kt`.
public final class WebPresentationsRepository {
    private let store: WebPresentationStoring
    private let api: WebPresentationPublishing?
    public let workspaceId: String

    public init(store: WebPresentationStoring, api: WebPresentationPublishing?, workspaceId: String) {
        self.store = store
        self.api = api
        self.workspaceId = workspaceId
    }

    /// The local copies of the workspace's presentations.
    public func presentations() -> [WebPresentation] {
        ((try? store.storedWebPresentations(workspaceId: workspaceId)) ?? []).map(\.presentation)
    }

    /// Sends what changed here, then reads the backend's list and keeps it, the changes the backend
    /// didn't take yet aside. False when the backend couldn't be reached (the copy stays).
    @discardableResult
    public func sync() async -> Bool {
        guard let api else { return false }
        let local = (try? store.storedWebPresentations(workspaceId: workspaceId)) ?? []
        for stored in local where stored.pendingFolder || stored.pendingFavorite {
            do {
                _ = try await api.update(
                    id: stored.presentation.id,
                    folderId: stored.pendingFolder ? stored.presentation.folderId : nil,
                    favorite: stored.pendingFavorite ? stored.presentation.favorite : nil
                )
                var sent = stored
                sent.pendingFolder = false
                sent.pendingFavorite = false
                try? store.storeWebPresentations([sent])
            } catch APIError.notFound {
                try? store.deleteWebPresentations(ids: [stored.presentation.id])
            } catch {
                // Kept for the next sync.
            }
        }

        guard let remote = try? await api.workspacePresentations() else { return false }
        let mine = Dictionary(
            ((try? store.storedWebPresentations(workspaceId: workspaceId)) ?? []).map { ($0.presentation.id, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        let kept = remote.map { presentation -> StoredWebPresentation in
            var copy = StoredWebPresentation(presentation: presentation, workspaceId: workspaceId)
            if let local = mine[presentation.id] {
                if local.pendingFolder {
                    copy.presentation.folderId = local.presentation.folderId
                    copy.pendingFolder = true
                }
                if local.pendingFavorite {
                    copy.presentation.favorite = local.presentation.favorite
                    copy.pendingFavorite = true
                }
            }
            return copy
        }
        // Gone from the backend: unpublished, here or on another device.
        let gone = Set(mine.keys).subtracting(kept.map(\.presentation.id))
        do {
            try store.deleteWebPresentations(ids: Array(gone))
            try store.storeWebPresentations(kept)
        } catch {
            return false
        }
        return true
    }

    /// Moves the presentations to `folderId` here, to send with the next `sync`.
    public func move(ids: [String], to folderId: String) {
        change(ids) {
            $0.presentation.folderId = folderId
            $0.pendingFolder = true
        }
    }

    /// Marks the presentations as favorites (or not) here, to send with the next `sync`.
    public func setFavorite(ids: [String], favorite: Bool) {
        change(ids) {
            $0.presentation.favorite = favorite
            $0.pendingFavorite = true
        }
    }

    /// Takes the pages down on the backend and the cards off the menu. Needs the network: the ones
    /// that could not be unpublished stay, and the first reason is thrown.
    public func unpublish(ids: [String]) async throws {
        guard let api else { throw WebPresentationError("This app can't unpublish presentations.") }
        var removed: [String] = []
        var failure: Error?
        for id in ids {
            do {
                try await api.unpublish(id: id)
                removed.append(id)
            } catch {
                failure = failure ?? error
            }
        }
        try? store.deleteWebPresentations(ids: removed)
        if let failure { throw failure }
    }

    private func change(_ ids: [String], _ transform: (inout StoredWebPresentation) -> Void) {
        let wanted = Set(ids)
        let changed = ((try? store.storedWebPresentations(workspaceId: workspaceId)) ?? [])
            .filter { wanted.contains($0.presentation.id) }
            .map { stored -> StoredWebPresentation in
                var copy = stored
                transform(&copy)
                return copy
            }
        guard !changed.isEmpty else { return }
        try? store.storeWebPresentations(changed)
    }
}

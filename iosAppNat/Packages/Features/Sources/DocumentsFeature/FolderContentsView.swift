import NoteEditor
import WriteopiaUI
import Writeopia
import Observation
import SwiftUI
import WrAnalytics
import WrData
import WrDesign
import WrModels
import WrNetwork
import WrSession
#if canImport(UIKit)
import UIKit
#endif

/// The size of the cards of folders and documents. The Mac and the iPad have room for large
/// cards; phones keep the compact ones, like the adaptive grids of the Compose app (220 on
/// desktop, 150 on phones).
enum CardSize {
    static var isLarge: Bool {
        #if os(macOS)
        true
        #else
        UIDevice.current.userInterfaceIdiom == .pad
        #endif
    }

    /// Cards are at least this wide and fill the width, so wider windows get more columns.
    static var minWidth: CGFloat { isLarge ? 280 : 150 }
    /// Height of a card of the grid without a header.
    static var minHeight: CGFloat { isLarge ? 200 : 150 }
    /// Height of the colored header of a card, and of its picture header.
    static var colorHeaderHeight: CGFloat { isLarge ? 88 : 70 }
    static var pictureHeaderHeight: CGFloat { isLarge ? 124 : 96 }
    static var padding: CGFloat { isLarge ? 16 : 14 }
}

@Observable
final class FolderContentsViewModel {
    private(set) var folders: [Folder] = []
    private(set) var documents: [WrDocument] = []
    /// The presentations Claude Code published into this folder (or favorited, in Favorites).
    private(set) var presentations: [WebPresentation] = []
    private(set) var isLoading = false
    private(set) var isSyncing = false
    private(set) var errorMessage: String?
    /// Last sync failure; the local documents are shown anyway.
    private(set) var syncError: String?
    var actionError: String?

    // Selection by sliding the cards, like the notes list of the Compose app.
    private(set) var selectedIds: Set<String> = []
    private(set) var isSummarizing = false
    var summaryError: String?
    /// The summary in progress, awaited by tests.
    @ObservationIgnored private(set) var summaryTask: Task<Void, Never>?

    /// The folder shown, with its current title and icon; nil for the root.
    private(set) var folder: Folder?
    /// The folders from the root down to the parent of this one, for the breadcrumb.
    private(set) var ancestors: [Folder] = []

    let folderId: String
    /// The tag whose documents are listed, when this "folder" is a tag.
    let tag: DocumentTag?
    let settings: FolderDisplaySettings
    let repository: DocumentsRepository
    /// What opening this folder syncs: the whole workspace, so what changed in any folder (a
    /// document favorited elsewhere, say) arrives here, or just this folder, like before.
    let syncScope: SyncScope
    private let aiClient: AiStreaming?
    /// The local copy of the published presentations; nil outside an online workspace.
    private let cards: WebPresentationsRepository?
    private let analytics: AnalyticsTracker

    init(
        folderId: String,
        folder: Folder? = nil,
        tag: DocumentTag? = nil,
        repository: DocumentsRepository,
        aiClient: AiStreaming? = nil,
        settings: FolderDisplaySettings = FolderDisplaySettings(preferences: nil),
        syncScope: SyncScope = .workspace,
        presentations: WebPresentationsRepository? = nil,
        analytics: AnalyticsTracker = Analytics.shared
    ) {
        self.cards = presentations
        self.folderId = folderId
        // The folder that was opened, so its menu works before the stored copy is read.
        self.folder = folder?.id == folderId ? folder : nil
        self.tag = tag
        self.repository = repository
        self.aiClient = aiClient
        self.settings = settings
        self.analytics = analytics
        self.syncScope = syncScope
    }

    /// The "folder" that lists every favorite of the workspace.
    static let favoritesId = "wr.favorites"

    /// The "folder" that lists the documents carrying a tag.
    static func tagFolderId(_ tagId: String) -> String { "wr.tag:\(tagId)" }

    var isRoot: Bool { folderId == Folder.rootId }
    var isFavorites: Bool { folderId == Self.favoritesId }
    var isTag: Bool { tag != nil }
    /// Items can be created and dropped only in a real folder.
    var canCreateItems: Bool { !isFavorites && !isTag }
    /// Documents of the open space sync with the backend, so the cards tell which ones still
    /// have to be sent. A private space never syncs, so nothing is marked there.
    var showsSyncState: Bool { repository is DocumentSyncing }

    var hasSelection: Bool { !selectedIds.isEmpty }
    var canSummarize: Bool { aiClient != nil }
    /// Folders and published presentations can be selected, but not duplicated nor summarized:
    /// with one in the selection, only favorite, move and delete are offered, like the Compose app.
    var selectionHasFolders: Bool {
        folders.contains { selectedIds.contains($0.id) } || presentations.contains { selectedIds.contains($0.id) }
    }

    private var presentationIds: Set<String> { Set(presentations.map(\.id)) }

    func select(_ id: String, _ selected: Bool) {
        if selected {
            selectedIds.insert(id)
        } else {
            selectedIds.remove(id)
        }
    }

    func toggleSelection(_ id: String) {
        if selectedIds.contains(id) {
            selectedIds.remove(id)
        } else {
            selectedIds.insert(id)
        }
    }

    func isSelected(_ id: String) -> Bool { selectedIds.contains(id) }

    func clearSelection() {
        selectedIds.removeAll()
    }

    /// Whether every selected item is a favorite, so the button removes them from the favorites.
    var selectionIsFavorite: Bool {
        let selected = items.filter { selectedIds.contains($0.id) }
        return !selected.isEmpty && selected.allSatisfy(\.isFavorite)
    }

    /// Copies the selected documents and folders, like "Copy" of the Compose selection menu.
    func copySelected() async {
        let ids = Array(selectedIds.subtracting(presentationIds))
        clearSelection()
        await perform { try await self.repository.duplicate(ids: ids) }
    }

    /// Favorites the selection, or removes it from the favorites when it's all favorites already.
    func favoriteSelected() async {
        let published = selectedIds.intersection(presentationIds)
        let ids = Array(selectedIds.subtracting(published))
        let favorite = !selectionIsFavorite
        clearSelection()
        if !published.isEmpty, let cards {
            // Kept here first, sent with the presentations' sync (later, when offline).
            cards.setFavorite(ids: Array(published), favorite: favorite)
            await loadLocal()
            await cards.sync()
        }
        if !ids.isEmpty {
            await perform { try await self.repository.setFavorite(ids: ids, favorite: favorite) }
        }
        await loadLocal()
    }

    /// The selected folders, which the picker mustn't offer as a destination.
    var selectedFolderIds: Set<String> {
        Set(folders.map(\.id)).intersection(selectedIds)
    }

    /// Moves every selected folder and document into `folderId`, like dragging the selection
    /// onto a folder in the Compose app. Each move bumps the item's timestamp, so the next sync
    /// sends it to the backend when it couldn't be sent right away.
    func moveSelected(to folderId: String) async {
        let ids = selectedIds.subtracting([folderId])
        clearSelection()
        guard !ids.isEmpty else { return }

        let movingFolders = Set(folders.map(\.id)).intersection(ids)
        let movingPresentations = presentationIds.intersection(ids)
        folders.removeAll { ids.contains($0.id) }
        documents.removeAll { ids.contains($0.id) }
        presentations.removeAll { ids.contains($0.id) }

        if !movingPresentations.isEmpty, let cards {
            cards.move(ids: Array(movingPresentations), to: folderId)
            await cards.sync()
        }

        var failure: String?
        for id in ids.subtracting(movingPresentations) {
            do {
                if movingFolders.contains(id) {
                    try await repository.moveFolder(id: id, toFolder: folderId)
                } else {
                    try await repository.moveDocument(id: id, toFolder: folderId)
                }
            } catch {
                failure = failure ?? error.userMessage
            }
        }
        if let failure {
            actionError = failure
        }
        await load()
    }

    /// Deletes the selection (folders with everything inside).
    func deleteSelected() async {
        let published = selectedIds.intersection(presentationIds)
        let ids = selectedIds.subtracting(published)
        clearSelection()
        folders.removeAll { ids.contains($0.id) }
        documents.removeAll { ids.contains($0.id) }
        // Deleting a published presentation unpublishes it: its link stops working.
        if !published.isEmpty {
            await unpublish(ids: Array(published))
        }
        if !ids.isEmpty {
            await perform { try await self.repository.deleteItems(ids: Array(ids)) }
        }
    }

    /// Takes the presentations' pages down. Needs the network.
    func unpublish(ids: [String]) async {
        guard let cards else { return }
        do {
            try await cards.unpublish(ids: ids)
        } catch {
            actionError = error.localizedDescription
        }
        await loadLocal()
    }

    /// Dropped image files become one note each in this folder, an untitled document with the
    /// image as its only step, like `importImages` of the Compose notes menu.
    func importImages(_ urls: [URL]) async {
        let images = urls.filter { ImageProcessing.supportedExtensions.contains($0.pathExtension.lowercased()) }
        guard canCreateItems, !images.isEmpty else { return }

        for url in images {
            let accessing = url.startAccessingSecurityScopedResource()
            defer { if accessing { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url), let jpeg = ImageProcessing.jpeg(from: data),
                  let file = try? ImageFiles.save(jpeg)
            else {
                actionError = String(localized: "\(url.lastPathComponent) can't be added as an image.")
                continue
            }

            await perform {
                var document = try await self.repository.createDocument(title: "", parentId: self.folderId)
                document.content.append(StoryStep(type: .image, path: file.path(percentEncoded: false), position: Rank.at(1)))
                try await self.repository.save(document)
            }
        }
        await load()
    }

    /// Summarizes the selected documents with the AI into a new document of this folder, like
    /// "AI Summary" of the Compose selection menu. Runs with Apple Intelligence on the device, or
    /// the cloud AI (see `AppSession.aiClient`).
    func summarizeSelected() {
        guard let aiClient, hasSelection else { return }
        let ids = documents.map(\.id).filter { selectedIds.contains($0) }
        clearSelection()
        guard !ids.isEmpty else {
            summaryError = String(localized: "Select at least one document to summarize.")
            return
        }

        summaryTask?.cancel()
        isSummarizing = true
        summaryTask = Task { await summarize(ids: ids, with: aiClient) }
    }

    /// Stops the summary in progress; nothing is saved.
    func cancelSummary() {
        summaryTask?.cancel()
        summaryTask = nil
    }

    private func summarize(ids: [String], with aiClient: AiStreaming) async {
        defer {
            isSummarizing = false
            summaryTask = nil
        }

        do {
            var prompt = ""
            for id in ids {
                let document = try await repository.document(id: id)
                prompt += "====================================================\n"
                prompt += DocumentToMarkdown.parse(document.content)
                prompt += "====================================================\n\n"
            }

            var answer = ""
            for try await partial in aiClient.stream(.summary, prompt: prompt) {
                answer = partial
            }
            // A cancelled stream just ends: don't mistake it for an empty answer.
            try Task.checkCancellation()

            guard let summary = MarkdownToDocument.read(answer, parentId: folderId, workspaceId: "") else {
                summaryError = String(localized: "The AI didn't return a summary.")
                return
            }
            try Task.checkCancellation()
            try await repository.save(summary)
            await load()
        } catch is CancellationError {
            return
        } catch {
            if Task.isCancelled { return }
            summaryError = error.userMessage
        }
    }

    var isEmpty: Bool { folders.isEmpty && documents.isEmpty && presentations.isEmpty }

    /// Folders, documents and published presentations shown together, sorted as one list in the
    /// order chosen in the menu.
    var items: [FolderItem] {
        (folders.map(FolderItem.folder) + documents.map(FolderItem.document) + presentations.map(FolderItem.presentation))
            .sorted(by: settings.order)
    }

    /// The load in progress, so the appearance of the view and the return from a document
    /// don't sync the folder twice.
    @ObservationIgnored private var loadTask: Task<Void, Never>?

    /// Shows what's on this device right away, then syncs the folder with the backend (open
    /// space) and shows the result, like the notes list of the Compose app.
    func load() async {
        if let loadTask {
            await loadTask.value
            return
        }
        let task = Task { await performLoad() }
        loadTask = task
        defer { loadTask = nil }
        await task.value
    }

    private func performLoad() async {
        isLoading = true
        defer { isLoading = false }

        await loadLocal()

        // The published presentations are a backend resource of their own: they sync whether or
        // not the documents can.
        await refreshPresentations()

        guard let syncing = repository as? DocumentSyncing else { return }
        isSyncing = true
        defer { isSyncing = false }
        do {
            // Favorites and tags gather documents from every folder: the whole workspace syncs
            // whatever the scope.
            if isFavorites || isTag || syncScope == .workspace {
                try await syncing.syncWorkspaceChanges()
            } else {
                try await syncing.syncFolder(folderId)
            }
            syncError = nil
            await loadLocal()
        } catch is CancellationError {
            return
        } catch {
            // Offline or the backend failed: what's on the device is still shown.
            syncError = error.userMessage
        }
    }

    func loadLocal() async {
        do {
            let contents: FolderContents
            if let tag {
                contents = FolderContents(documents: try await repository.documents(withTag: tag.id))
            } else if isFavorites {
                contents = try await repository.favorites()
            } else {
                contents = try await repository.folderContents(folderId: folderId)
            }
            folders = contents.folders
            documents = contents.documents
            presentations = await shownPresentations()
            if !isRoot, !isFavorites, !isTag {
                setPath(try await repository.folderPath(to: folderId))
            }
            errorMessage = nil
        } catch is CancellationError {
            return
        } catch {
            errorMessage = error.userMessage
        }
    }

    /// Reads the published presentations again from the backend and shows them, e.g. after this
    /// app published or unpublished one.
    func refreshPresentations() async {
        guard let cards else { return }
        await cards.sync()
        presentations = await shownPresentations()
    }

    /// The published presentations this screen shows, from the local copy.
    private func shownPresentations() async -> [WebPresentation] {
        guard let cards, !isTag else { return [] }
        let all = cards.presentations()
        if isFavorites { return all.filter(\.favorite) }
        let repository = repository
        return await FolderPresentations.of(folderId: folderId, in: all) { id in
            guard let folder = try? await repository.folder(id: id) else { return false }
            return !folder.deleted
        }
    }

    /// Creates a folder here with `icon`, picked in the same sheet that edits folders.
    func createFolder(title: String, icon: IconInfo? = nil) async {
        let created: Folder
        do {
            created = try await repository.createFolder(title: normalized(title, fallback: "New folder"), parentId: folderId)
        } catch {
            actionError = error.userMessage
            return
        }
        analytics.capture("folder_created", properties: ["folder_id": created.id])
        // The folder exists now: a failed icon doesn't make it look like the creation failed.
        if let icon {
            var withIcon = created
            withIcon.icon = icon
            if (try? await repository.updateFolder(withIcon)) == nil {
                actionError = String(localized: "The folder was created, but its icon couldn't be saved.")
            }
        }
        await load()
    }

    /// A new, untitled document in this folder. The title is typed in the editor, like the
    /// Compose app does, so there is nothing to ask before opening it.
    func createDocument() async -> WrDocument? {
        var created: WrDocument?
        await perform {
            created = try await self.repository.createDocument(title: "", parentId: self.folderId)
        }
        if let created {
            analytics.capture("document_created", properties: ["document_id": created.id])
        }
        return created
    }

    /// An item dropped into a folder, kept while the move can be undone, like the snackbar of the
    /// Compose app.
    struct DroppedMove: Identifiable, Equatable {
        let id = UUID()
        let item: FolderItem.Payload
        let itemTitle: String
        let folderTitle: String
        /// The folder the item was in before the drop.
        let previousParentId: String
    }

    /// The last drop into a folder, while it can still be undone.
    private(set) var lastDrop: DroppedMove?

    /// Moves the dragged item into `folder`. The item leaves the grid right away and the folder
    /// is reloaded afterwards, so its item count reflects the move.
    func move(_ payload: String, into folder: Folder) async -> Bool {
        guard let dragged = FolderItem.Payload(payload), dragged.id != folder.id else { return false }

        // Read before the move, for its undo. An item dragged from another window isn't listed
        // here, so it's read from the repository.
        let source = await dropSource(of: dragged)

        let previousFolders = folders
        let previousDocuments = documents
        switch dragged.kind {
        case .folder: folders.removeAll { $0.id == dragged.id }
        case .document: documents.removeAll { $0.id == dragged.id }
        case .presentation: presentations.removeAll { $0.id == dragged.id }
        }

        do {
            switch dragged.kind {
            case .folder: try await repository.moveFolder(id: dragged.id, toFolder: folder.id)
            case .document: try await repository.moveDocument(id: dragged.id, toFolder: folder.id)
            case .presentation: await movePresentation(dragged.id, to: folder.id)
            }
            if let source {
                lastDrop = DroppedMove(
                    item: dragged,
                    itemTitle: source.title,
                    folderTitle: folder.displayTitle,
                    // A document without a parent is at the root.
                    previousParentId: source.parentId ?? Folder.rootId
                )
            }
            await load()
            return true
        } catch let error as MoveError {
            folders = previousFolders
            documents = previousDocuments
            actionError = error.userMessage
        } catch {
            folders = previousFolders
            documents = previousDocuments
            actionError = error.userMessage
        }
        return false
    }

    /// The title and folder of a dragged item, from this folder's list or else the repository.
    private func dropSource(of dragged: FolderItem.Payload) async -> (title: String, parentId: String?)? {
        switch dragged.kind {
        case .folder:
            let found = folders.first { $0.id == dragged.id }
            let folder: Folder? = if let found { found } else { try? await repository.folder(id: dragged.id) }
            return folder.map { ($0.displayTitle, $0.parentId) }
        case .document:
            let found = documents.first { $0.id == dragged.id }
            let document: WrDocument? = if let found { found } else { try? await repository.document(id: dragged.id) }
            return document.map { ($0.displayTitle, $0.parentId) }
        case .presentation:
            let found = presentations.first { $0.id == dragged.id }
                ?? cards?.presentations().first { $0.id == dragged.id }
            return found.map { ($0.title, $0.folderId) }
        }
    }

    /// Moves a published presentation here first, then sends it (later, when offline).
    private func movePresentation(_ id: String, to folderId: String) async {
        guard let cards else { return }
        cards.move(ids: [id], to: folderId)
        await cards.sync()
    }

    /// The drop being undone, so a second tap doesn't move it again.
    @ObservationIgnored private var undoingDropId: UUID?

    /// Puts the item of `drop` back in the folder it was in. Only the current drop is undone;
    /// when the move fails, its banner stays so it can be tried again.
    func undo(_ drop: DroppedMove) async {
        guard lastDrop == drop, undoingDropId != drop.id else { return }
        undoingDropId = drop.id
        defer { undoingDropId = nil }

        do {
            switch drop.item.kind {
            case .folder: try await repository.moveFolder(id: drop.item.id, toFolder: drop.previousParentId)
            case .document: try await repository.moveDocument(id: drop.item.id, toFolder: drop.previousParentId)
            case .presentation: await movePresentation(drop.item.id, to: drop.previousParentId)
            }
            dismiss(drop)
        } catch {
            actionError = error.userMessage
        }
        await load()
    }

    /// Forgets `drop` once it can no longer be undone. A newer drop is kept.
    func dismiss(_ drop: DroppedMove) {
        if lastDrop == drop { lastDrop = nil }
    }

    // MARK: - Edition menu of the folder

    /// Renames the folder and changes its icon. An empty name keeps the current one.
    /// Returns whether the change was saved.
    @discardableResult
    func updateFolder(title: String, icon: IconInfo?) async -> Bool {
        guard var edited = folder else { return false }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { edited.title = trimmed }
        edited.icon = icon

        let previous = folder
        folder = edited
        do {
            folder = try await repository.updateFolder(edited)
            return true
        } catch {
            folder = previous
            actionError = error.userMessage
            return false
        }
    }

    /// Changes the icon of this folder, picked on its title. The name stays.
    @discardableResult
    func changeIcon(_ icon: IconInfo?) async -> Bool {
        await updateFolder(title: "", icon: icon)
    }

    /// Renames a folder of the list and changes its icon, from its card: the icon picker on the
    /// icon and the edition sheet behind its "more" button (or, on the Mac, its context menu),
    /// like the icon and the edition dialog of a folder card in the Compose app. A nil or empty name keeps the current one.
    /// Returns whether the change was saved.
    @discardableResult
    func updateFolder(id: String, title: String? = nil, icon: IconInfo?) async -> Bool {
        if id == folderId { return await updateFolder(title: title ?? "", icon: icon) }
        guard let index = folders.firstIndex(where: { $0.id == id }) else { return false }
        var edited = folders[index]
        if let trimmed = title?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            edited.title = trimmed
        }
        edited.icon = icon

        let previous = folders[index]
        folders[index] = edited
        do {
            let saved = try await repository.updateFolder(edited)
            if let current = folders.firstIndex(where: { $0.id == id }) { folders[current] = saved }
            return true
        } catch {
            if let current = folders.firstIndex(where: { $0.id == id }) { folders[current] = previous }
            actionError = error.userMessage
            return false
        }
    }

    /// Moves this folder into `targetId`. Returns the folders from the root down to this one in
    /// its new place, to rebuild the navigation, or nil when it couldn't be moved.
    func moveFolder(to targetId: String) async -> [Folder]? {
        guard let folder, targetId != folder.parentId else { return nil }
        do {
            try await repository.moveFolder(id: folder.id, toFolder: targetId)
            let path = try await repository.folderPath(to: folder.id)
            setPath(path)
            return path
        } catch let error as MoveError {
            actionError = error.userMessage
        } catch {
            actionError = error.userMessage
        }
        return nil
    }

    /// Deletes this folder with everything inside it. Returns whether it was deleted.
    func deleteFolder() async -> Bool {
        guard !isRoot, !isFavorites else { return false }
        do {
            try await repository.deleteItems(ids: [folderId])
            return true
        } catch {
            actionError = error.userMessage
            return false
        }
    }

    private func setPath(_ path: [Folder]) {
        guard let current = path.last, current.id == folderId else { return }
        folder = current
        ancestors = Array(path.dropLast())
    }

    private func perform(_ operation: () async throws -> Void) async {
        do {
            try await operation()
            await load()
        } catch {
            actionError = error.userMessage
        }
    }

    private func normalized(_ title: String, fallback: String) -> String {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? fallback : trimmed
    }
}

public enum DocumentsRoute: Hashable {
    case folder(Folder)
    /// A document; with `searchQuery`, the words it was found by, which the editor opens
    /// highlighted (the global search found it by its content).
    case document(id: String, title: String, searchQuery: String? = nil)
    /// Every favorite of the workspace, like "Favorites" of the Compose side menu.
    case favorites
    /// The documents of the workspace carrying the tag, shown like a folder.
    case tag(DocumentTag)
    /// The force graph of the workspace, grouped by folders or by tags.
    case graph
}

/// Documents tab: the folders and documents of the current workspace.
public struct DocumentsRootView: View {
    @Environment(AppSession.self) private var session
    private let router: DocumentsRouter

    /// `router` is shared with the side menu of landscape, which navigates this tab too.
    public init(router: DocumentsRouter = DocumentsRouter()) {
        self.router = router
    }

    public var body: some View {
        DocumentsNavigation(session: session, router: router)
            // A different workspace means a different tree: start again from its root.
            .id("\(session.workspace?.id ?? "")-\(session.documentsVersion)")
            .onChange(of: session.workspace?.id) { router.reset() }
            // An icon picked in the editor shows on the cards and in the side menu too.
            .onReceive(NotificationCenter.default.publisher(for: .documentIconChanged)) { _ in
                router.contentsChanged()
            }
    }
}

private struct DocumentsNavigation: View {
    let session: AppSession
    @Bindable var router: DocumentsRouter
    @State private var settings: FolderDisplaySettings

    /// Ties a document card to the editor pushed from it, so the card zooms into the editor,
    /// like the shared element transition of the Compose app.
    @Namespace private var zoomNamespace

    init(session: AppSession, router: DocumentsRouter) {
        self.session = session
        self.router = router
        _settings = State(initialValue: FolderDisplaySettings(preferences: session.preferences))
    }

    var body: some View {
        let rootTitle = session.workspace?.name ?? String(localized: "Documents")
        NavigationStack(path: $router.path) {
            folderView(id: Folder.rootId, title: rootTitle, rootTitle: rootTitle)
                .navigationDestination(for: DocumentsRoute.self) { route in
                    switch route {
                    case .folder(let folder):
                        folderView(id: folder.id, folder: folder, title: folder.displayTitle, rootTitle: rootTitle)
                    case .favorites:
                        folderView(id: FolderContentsViewModel.favoritesId, title: String(localized: "Favorites"), rootTitle: rootTitle)
                    case .tag(let tag):
                        folderView(id: FolderContentsViewModel.tagFolderId(tag.id), tag: tag, title: tag.name, rootTitle: rootTitle)
                    case .graph:
                        DocumentsGraphView(
                            onOpenDocument: { document in router.open(document: document) },
                            onOpenFolder: { folder in Task { await router.open(folder: folder, repository: session.documents) } },
                            onOpenTag: { tag in router.open(tag: tag) }
                        )
                    case .document(let id, let title, let searchQuery):
                        NoteEditorView(
                            documentId: id,
                            title: title,
                            repository: session.documents,
                            aiClient: session.aiClient,
                            publishing: session.publishing,
                            imageUploader: session.imageUploader,
                            isPremium: session.user?.isPremium ?? false,
                            webPresentations: session.webPresentations,
                            writingAgent: session.writingAgent,
                            imageGenerator: session.writingAgent,
                            headerImages: session.headerImages,
                            equations: session.equations,
                            loadActivity: session.contentLoad,
                            searchQuery: searchQuery,
                            rootTitle: rootTitle
                        ) { link in
                            router.path.append(DocumentsRoute.document(id: link.id, title: link.title ?? "Untitled"))
                        }
                        .zoomTransition(sourceID: id, in: zoomNamespace)
                    }
                }
        }
    }

    private func folderView(id: String, folder: Folder? = nil, tag: DocumentTag? = nil, title: String, rootTitle: String) -> some View {
        let isFolder = tag == nil && id != FolderContentsViewModel.favoritesId
        return FolderContentsView(
            folderId: id,
            folder: folder,
            tag: tag,
            title: title,
            rootTitle: rootTitle,
            repository: session.documents,
            aiClient: session.aiClient,
            settings: settings,
            path: $router.path,
            contentsVersion: router.contentsVersion,
            onItemsChange: router.treeChanged,
            transitionNamespace: zoomNamespace,
            presentations: session.presentationCards,
            presentationEditor: session.webPresentations as? WebPresentationEditing,
            aiTasks: session.aiTasks
        )
        // Shown again when the person comes back to it: the last one shown is the one open.
        .onAppear { router.folderShown(id, isFolder: isFolder) }
        // The side menu replaces the path (`open(folder:)`), so a folder can take the place of
        // another at the same depth of the stack. Without its own identity the macOS stack
        // keeps the screen that was there: its view model is never loaded for the new folder
        // and it reads "This folder is empty".
        .id(id)
    }
}

struct FolderContentsView: View {
    @State private var viewModel: FolderContentsViewModel
    /// The published presentation whose unpublishing waits for a confirmation.
    @State private var unpublishing: WebPresentation?
    /// The presentation whose texts are being edited ("Edit" in the menu of its card).
    @State private var editingPresentation: WebPresentation?
    /// Edits the texts of the presentations; nil outside an online workspace.
    private let presentationEditor: WebPresentationEditing?
    /// The AI work running in the background, for the indicator of the toolbar.
    private let aiTasks: AiTasks
    @Environment(\.openURL) private var openURL
    @Binding private var path: [DocumentsRoute]
    /// Set on the Mac, where each window is a tab: Cmd+click and the right-click menu use it.
    @Environment(\.openInNewTab) private var openInNewTab
    @Environment(\.toolbarTabs) private var toolbarTabs
    /// New folders use `FolderEditSheet`, to pick an icon; new documents open right away.
    @State private var showsNewFolder = false
    @State private var showsMoveSelection = false
    /// Folder currently under a drag, highlighted as the drop target.
    @State private var dropTargetId: String?
    @State private var movedCount = 0
    @State private var swipeSelection = SwipeSelectionCoordinator()
    @State private var dragSelection = DragSelection()
    @State private var folderSheet: FolderSheet?
    @State private var confirmsFolderDeletion = false
    /// A folder of the list being edited from the "more" button of its card, or from its
    /// context menu on the Mac.
    @State private var editingFolder: Folder?
    private let title: String
    private let rootTitle: String
    private let contentsVersion: Int
    private let onItemsChange: () -> Void
    /// Namespace of the zoom into the editor; nil where the cards don't push the editor.
    private let transitionNamespace: Namespace.ID?

    private static var minCardWidth: CGFloat { CardSize.minWidth }

    private static let gridSpacing: CGFloat = 12
    private let columns = [GridItem(.adaptive(minimum: FolderContentsView.minCardWidth), spacing: FolderContentsView.gridSpacing)]
    @State private var contentWidth: CGFloat = 0
    /// How deep in the navigation stack this folder is, to notice when it is on top again.
    @State private var depth: Int?

    init(
        folderId: String,
        folder: Folder? = nil,
        tag: DocumentTag? = nil,
        title: String,
        rootTitle: String,
        repository: DocumentsRepository,
        aiClient: AiStreaming? = nil,
        settings: FolderDisplaySettings,
        path: Binding<[DocumentsRoute]>,
        contentsVersion: Int = 0,
        onItemsChange: @escaping () -> Void = {},
        transitionNamespace: Namespace.ID? = nil,
        presentations: WebPresentationsRepository? = nil,
        presentationEditor: WebPresentationEditing? = nil,
        aiTasks: AiTasks = AiTasks()
    ) {
        self.presentationEditor = presentationEditor
        self.aiTasks = aiTasks
        _viewModel = State(
            initialValue: FolderContentsViewModel(
                folderId: folderId, folder: folder, tag: tag, repository: repository, aiClient: aiClient, settings: settings,
                presentations: presentations
            )
        )
        _path = path
        self.title = title
        self.rootTitle = rootTitle
        self.contentsVersion = contentsVersion
        self.onItemsChange = onItemsChange
        self.transitionNamespace = transitionNamespace
    }

    private var settings: FolderDisplaySettings { viewModel.settings }

    var body: some View {
        GeometryReader { geometry in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if let tag = viewModel.tag {
                        TagHeaderView(tag: tag)
                    }
                    // Inside the scroll view, not in a top inset: an inset hides the large title on iOS 26+.
                    if !viewModel.isRoot, !viewModel.isTag {
                        FolderBreadcrumb(
                            rootTitle: rootTitle,
                            ancestors: viewModel.ancestors,
                            current: viewModel.folder?.displayTitle ?? title,
                            onSelect: navigate(toAncestor:)
                        )
                    }
                    arrangedItems
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { contentWidth = $0 }
                        .padding([.horizontal, .bottom])
                        .padding(.top, viewModel.isRoot ? 16 : 4)
                        .background { SwipeSelectionInstaller(coordinator: swipeSelection) }
                        .environment(\.swipeSelection, swipeSelection)
                }
                // The content fills the visible height, so a drag can start anywhere on the
                // empty space and select the items it crosses, like the Compose app.
                .frame(maxWidth: .infinity, minHeight: geometry.size.height, alignment: .top)
                .contentShape(Rectangle())
                .dragSelectionBox(dragSelection)
                // Image files dropped from the Finder become notes, like the Compose app.
                .dropDestination(for: URL.self) { urls, _ in
                    let images = urls.filter { ImageProcessing.supportedExtensions.contains($0.pathExtension.lowercased()) }
                    guard !images.isEmpty else { return false }
                    Task { await viewModel.importImages(images) }
                    return true
                }
                .onAppear {
                    dragSelection.onChange = { [viewModel] id, isInside in viewModel.select(id, isInside) }
                    swipeSelection.onScrollViewFound = { [dragSelection] scrollView in dragSelection.scrollView = scrollView }
                    if let scrollView = swipeSelection.scrollView { dragSelection.scrollView = scrollView }
                }
            }
        }
        // On the scroll view only: applied to the whole screen, the sheets would inherit it and
        // get a pull to refresh of their own.
        .refreshable { await viewModel.load() }
        // Kept in a modifier of its own: one chain this long is more than the CI's Xcode type-checks in time.
        .modifier(presentationSheets)
        .background(WrColors.background)
        .modifier(folderMenuPresentations)
        // A folder of the list, edited from the "more" button of its card, like the edition
        // dialog of a folder card in the Compose app.
        .sheet(item: $editingFolder) { folder in
            FolderEditSheet(folder: folder) { title, icon in
                Task {
                    if await viewModel.updateFolder(id: folder.id, title: title, icon: icon) { onItemsChange() }
                }
            }
            .presentationDetents([.medium, .large])
            .wrSheetSize(width: 440, height: 440)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { bottomBar }
        .animation(.snappy, value: viewModel.hasSelection)
        .animation(.snappy, value: viewModel.isSummarizing)
        .animation(.snappy, value: viewModel.lastDrop)
        .alert(
            "Could not summarize",
            isPresented: Binding(get: { viewModel.summaryError != nil }, set: { if !$0 { viewModel.summaryError = nil } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(viewModel.summaryError ?? "")
        }
        .animation(.snappy, value: viewModel.items.map(\.id))
        // Keeps the folder tree of the side menu in step.
        .onChange(of: viewModel.items.map(\.id)) { onItemsChange() }
        .animation(.snappy, value: settings.arrangement)
        .animation(.snappy, value: dropTargetId)
        .sensoryFeedback(.success, trigger: movedCount)
        .overlay {
            WrStateOverlay(
                isLoading: viewModel.isLoading,
                isEmpty: viewModel.isEmpty,
                errorMessage: viewModel.errorMessage,
                emptyTitle: viewModel.isTag ? "No documents carry this tag yet." : "This folder is empty",
                emptyImage: viewModel.isTag ? "tag" : "folder",
                retry: { Task { await viewModel.load() } }
            )
        }
        .navigationTitle(viewModel.folder?.displayTitle ?? title)
        // A large title can't show an icon, so inside a folder the title is inline, with the icon.
        .toolbarTitleDisplayMode(viewModel.isRoot ? .automatic : .inline)
        .toolbar { toolbarItems }
        .task {
            depth = path.count
            await viewModel.load()
        }
        // Back from a document or a subfolder: show what changed there (the edited preview, the
        // sync state). On macOS the task above doesn't run again when the stack pops.
        .onChange(of: path.count) { previous, current in
            guard let depth, previous > depth, current == depth else { return }
            Task { await viewModel.load() }
        }
        // Something outside the list, like the side menu, changed the folders.
        .onChange(of: contentsVersion) { Task { await viewModel.loadLocal() } }
        .sheet(isPresented: $showsMoveSelection) {
            FolderPickerSheet(
                excludedFolderIds: viewModel.selectedFolderIds,
                currentParentId: viewModel.folderId,
                rootTitle: rootTitle,
                repository: viewModel.repository
            ) { folderId in
                Task { await viewModel.moveSelected(to: folderId) }
            }
            .wrSheetSize(width: 440, height: 520)
        }
        .sheet(isPresented: $showsNewFolder) {
            FolderEditSheet(folder: nil) { title, icon in
                Task { await viewModel.createFolder(title: title, icon: icon) }
            }
            .presentationDetents([.medium, .large])
            .wrSheetSize(width: 440, height: 440)
        }
        .alert(
            "Something went wrong",
            isPresented: Binding(
                get: { viewModel.actionError != nil },
                set: { if !$0 { viewModel.actionError = nil } }
            )
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(viewModel.actionError ?? "")
        }
    }

    /// The title of a folder, the graph, the folder menu, the sync state and the add menu.
    @ToolbarContentBuilder
    private var toolbarItems: some ToolbarContent {
        if let toolbarTabs {
            ToolbarTabsItem(toolbarTabs)
        } else if !viewModel.isRoot, !viewModel.isFavorites, !viewModel.isTag {
            ToolbarItem(placement: .principal) {
                folderTitle
            }
        }
        if viewModel.isRoot {
            ToolbarItem(placement: .primaryAction) {
                Button {
                    path.append(DocumentsRoute.graph)
                } label: {
                    Label("Documents graph", systemImage: "point.3.connected.trianglepath.dotted")
                }
                .accessibilityIdentifier("documents.graph")
            }
        }
        if !viewModel.isTag {
            ToolbarItem(placement: .primaryAction) {
                folderMenu
            }
        }
        ToolbarItem(placement: .wrTrailing) {
            AiTasksIndicator(tasks: aiTasks)
        }
        ToolbarItem(placement: .wrTrailing) {
            if viewModel.isSyncing {
                ProgressView()
                    .controlSize(.small)
                    .accessibilityLabel("Syncing")
            }
        }
        if viewModel.canCreateItems {
            ToolbarItem(placement: .primaryAction) {
                Menu {
                    Button {
                        createDocument()
                    } label: {
                        Label("New document", systemImage: "doc.badge.plus")
                    }
                    Button {
                        showsNewFolder = true
                    } label: {
                        Label("New folder", systemImage: "folder.badge.plus")
                    }
                } label: {
                    Label("Add", systemImage: "plus")
                }
                .accessibilityIdentifier("documents.add")
            }
        }
    }

    /// The bar at the bottom: the selection menu, the summary in progress or the undo of a drop.
    @ViewBuilder
    private var bottomBar: some View {
        if viewModel.hasSelection {
            DocumentsSelectionMenu(
                count: viewModel.selectedIds.count,
                isFavorite: viewModel.selectionIsFavorite,
                showsCopy: !viewModel.selectionHasFolders,
                showsSummary: viewModel.canSummarize && !viewModel.selectionHasFolders,
                onCopy: { Task { await viewModel.copySelected() } },
                onFavorite: { Task { await viewModel.favoriteSelected() } },
                onSummary: { viewModel.summarizeSelected() },
                onMove: { showsMoveSelection = true },
                onDelete: { Task { await viewModel.deleteSelected() } },
                onClose: { withAnimation(.snappy) { viewModel.clearSelection() } }
            )
            .transition(.move(edge: .bottom).combined(with: .opacity))
        } else if viewModel.isSummarizing {
            HStack(spacing: 10) {
                ProgressView()
                    .controlSize(.small)
                Label("Summarizing…", systemImage: "sparkles")
                    .font(.subheadline.weight(.semibold))
                Button {
                    withAnimation(.snappy) { viewModel.cancelSummary() }
                } label: {
                    Image(systemName: "xmark")
                        .font(.footnote.weight(.bold))
                        .frame(width: 28, height: 28)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .foregroundStyle(.secondary)
                .help("Cancel summary")
                .accessibilityLabel("Cancel summary")
                .accessibilityIdentifier("documents.summary.cancel")
            }
            .padding(.leading, 16)
            .padding(.trailing, 6)
            .frame(height: 44)
            .background(.regularMaterial, in: Capsule())
            .padding(.bottom, 8)
            .transition(.move(edge: .bottom).combined(with: .opacity))
        } else if let drop = viewModel.lastDrop {
            DropUndoBanner(
                drop: drop,
                onUndo: { Task { await viewModel.undo(drop) } },
                onTimeout: { withAnimation(.snappy) { viewModel.dismiss(drop) } }
            )
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }

    // MARK: - Layouts

    /// The items as a list, a grid or a staggered grid, like the arrangements of the Compose app.
    @ViewBuilder
    private var arrangedItems: some View {
        switch settings.arrangement {
        case .list:
            // Folders and documents in sections of their own, each in the order chosen.
            LazyVStack(alignment: .leading, spacing: 8) {
                listSection("Folders", items: viewModel.items.filter(\.isFolder))
                listSection("Documents", items: viewModel.items.filter { !$0.isFolder && !$0.isPresentation })
                listSection("Presentations", items: viewModel.items.filter(\.isPresentation))
            }
        case .grid:
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(viewModel.items) { cell($0, style: .grid) }
            }
        case .staggeredGrid:
            HStack(alignment: .top, spacing: 12) {
                ForEach(Array(staggeredColumns.enumerated()), id: \.offset) { _, column in
                    LazyVStack(spacing: 12) {
                        ForEach(column) { cell($0, style: .staggered) }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func listSection(_ title: LocalizedStringKey, items: [FolderItem]) -> some View {
        if !items.isEmpty {
            Section {
                ForEach(items) { cell($0, style: .row) }
            } header: {
                Text(title)
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(WrColors.textLighter)
                    .textCase(.uppercase)
                    .padding(.horizontal, 4)
                    .padding(.top, 8)
                    .accessibilityAddTraits(.isHeader)
            }
        }
    }

    /// Items spread over the columns of the staggered grid, each going to the shortest column so
    /// they stay balanced.
    private var staggeredColumns: [[FolderItem]] {
        // As many columns as cards of the minimum width fit, at least two.
        let fitting = Int((contentWidth + Self.gridSpacing) / (Self.minCardWidth + Self.gridSpacing))
        let count = max(2, fitting)
        var columns = Array(repeating: [FolderItem](), count: count)
        var heights = Array(repeating: 0, count: count)
        for item in viewModel.items {
            let shortest = heights.indices.min { heights[$0] < heights[$1] } ?? 0
            columns[shortest].append(item)
            heights[shortest] += item.estimatedStaggeredHeight
        }
        return columns
    }

    private func cell(_ item: FolderItem, style: ItemCard.Style) -> some View {
        opener(of: item) {
            ItemCard(
                item: item,
                isDropTarget: dropTargetId == item.id,
                isSelected: viewModel.isSelected(item.id),
                style: style,
                showsSyncState: viewModel.showsSyncState,
                onFolderIconPick: item.isFolder ? { icon in changeIcon(of: item.id, to: icon) } : nil,
                onFolderEdit: folderOf(item).map { folder in { editingFolder = folder } },
                presentationActions: presentationActions
            )
        }
        .buttonStyle(.plain)
        .openInNewTabOnCommandClick(item.tabPlace.flatMap { place in openInNewTab.map { open in { open(place) } } })
        .itemContextMenu(
            item,
            openInNewTab: item.tabPlace.flatMap { place in openInNewTab.map { open in { open(place) } } },
            onEdit: { folder in editingFolder = folder }
        )
        .presentationContextMenu(item, actions: presentationActions)
        .zoomTransitionSource(id: item.id, in: transitionNamespace, enabled: !item.isFolder)
        // Slide a card sideways to select it, like the Compose notes list.
        .slideToSelect { viewModel.toggleSelection(item.id) }
        .selectableByDrag(id: item.id)
        .accessibilityAction(named: viewModel.isSelected(item.id) ? "Unselect" : "Select") {
            viewModel.toggleSelection(item.id)
        }
        .draggable(item.payload.rawValue) {
            ItemCard(item: item, isDropTarget: false, isSelected: false)
                .frame(width: 160)
        }
        .folderDropDestination(item) { payload, folder in
            Task {
                if await viewModel.move(payload, into: folder) {
                    movedCount += 1
                }
            }
        } isTargeted: { targeted in
            if targeted {
                dropTargetId = item.id
            } else if dropTargetId == item.id {
                dropTargetId = nil
            }
        }
    }

    /// The icon and the name of the folder shown, in the navigation bar.
    private var folderTitle: some View {
        HStack(spacing: 6) {
            FolderIconButton(icon: viewModel.folder?.icon) { icon in
                Task {
                    // The icon shows in the side menu tree too.
                    if await viewModel.changeIcon(icon) { onItemsChange() }
                }
            }
            Text(viewModel.folder?.displayTitle ?? title)
                .fontWeight(.semibold)
                .lineLimit(1)
        }
        #if os(macOS)
        // The toolbar of macOS draws a capsule around the item, tight on its content.
        .padding(.horizontal, 10)
        #endif
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("documents.folderTitle")
    }

    // MARK: - Edition menu of the folder

    /// Opens the bottom sheet with how the folder is shown and sorted and, inside a folder,
    /// editing, moving and deleting it, like the edition menu of the Compose notes list.
    private var folderMenu: some View {
        Button {
            folderSheet = .options
        } label: {
            Label("Folder options", systemImage: "ellipsis.circle")
        }
        .accessibilityIdentifier("documents.folderMenu")
    }

    /// A folder or a document pushes its screen; a published presentation opens in the browser
    /// (or is selected, while selecting).
    @ViewBuilder
    private func opener<Label: View>(of item: FolderItem, @ViewBuilder label: () -> Label) -> some View {
        if case .presentation(let presentation) = item {
            Button {
                if viewModel.hasSelection {
                    viewModel.toggleSelection(presentation.id)
                } else {
                    openPresentation(presentation)
                }
            } label: {
                label()
            }
        } else if let route = item.route {
            NavigationLink(value: route) { label() }
        }
    }

    /// Unpublishing and editing the presentations, outside of `body` so it type-checks in time.
    private var presentationSheets: PresentationUnpublishing {
        PresentationUnpublishing(
            viewModel: viewModel,
            unpublishing: $unpublishing,
            editing: $editingPresentation,
            editor: presentationEditor,
            aiTasks: aiTasks
        )
    }

    /// The actions of the presentation cards of this folder.
    private var presentationActions: PresentationActions {
        PresentationActions(
            open: openPresentation,
            edit: presentationEditor.map { _ in { presentation in editingPresentation = presentation } },
            unpublish: { unpublishing = $0 }
        )
    }

    private func openPresentation(_ presentation: WebPresentation) {
        if let url = URL(string: presentation.url) { openURL(url) }
    }

    private func folderOf(_ item: FolderItem) -> Folder? {
        if case .folder(let folder) = item { folder } else { nil }
    }

    /// A folder of the list gets the icon picked on its card.
    private func changeIcon(of folderId: String, to icon: IconInfo?) {
        Task {
            if await viewModel.updateFolder(id: folderId, icon: icon) { onItemsChange() }
        }
    }

    private var folderMenuPresentations: FolderMenuPresentations {
        FolderMenuPresentations(
            isFolder: !viewModel.isRoot && !viewModel.isFavorites && !viewModel.isTag,
            folderTitle: viewModel.folder?.displayTitle ?? title,
            folder: viewModel.folder,
            rootTitle: rootTitle,
            settings: settings,
            repository: viewModel.repository,
            sheet: $folderSheet,
            confirmsDeletion: $confirmsFolderDeletion,
            onEdit: { title, icon in
                Task {
                    // The title and icon show in the side menu tree too.
                    if await viewModel.updateFolder(title: title, icon: icon) {
                        onItemsChange()
                    }
                }
            },
            onMove: { targetId in
                Task {
                    if let newPath = await viewModel.moveFolder(to: targetId) {
                        // The back button now goes through the folders it's in after the move.
                        path = newPath.map(DocumentsRoute.folder)
                        // Its place in the side menu tree changed, not the items it shows.
                        onItemsChange()
                    }
                }
            },
            onDelete: {
                Task {
                    if await viewModel.deleteFolder(), !path.isEmpty {
                        path.removeLast()
                    }
                }
            }
        )
    }

    /// Goes back to a folder of the breadcrumb; nil is the root.
    private func navigate(toAncestor folder: Folder?) {
        guard let folder, let index = viewModel.ancestors.firstIndex(where: { $0.id == folder.id }) else {
            path = []
            return
        }
        path = viewModel.ancestors.prefix(through: index).map(DocumentsRoute.folder)
    }

    /// Creates an untitled document and opens it, straight into the editor.
    private func createDocument() {
        Task {
            if let document = await viewModel.createDocument() {
                path.append(DocumentsRoute.document(id: document.id, title: document.displayTitle))
            }
        }
    }
}

enum FolderItem: Identifiable {
    case folder(Folder)
    case document(WrDocument)
    /// A presentation Claude Code published: selected, moved and favorited like a document,
    /// opened in the browser.
    case presentation(WebPresentation)

    /// What a new tab opens on to show this item; nil for a presentation, opened in the browser.
    var tabPlace: TabPlace? {
        switch self {
        case .folder(let folder): .folder(id: folder.id)
        case .document(let document): .document(id: document.id, title: document.displayTitle)
        case .presentation: nil
        }
    }

    var id: String {
        switch self {
        case .folder(let folder): folder.id
        case .document(let document): document.id
        case .presentation(let presentation): presentation.id
        }
    }

    var isPresentation: Bool {
        if case .presentation = self { true } else { false }
    }

    /// What is carried while dragging an item around the grid.
    struct Payload: Equatable {
        enum Kind: String {
            case folder
            case document
            case presentation
        }

        private static let prefix = "writeopia-item"

        let kind: Kind
        let id: String

        init(kind: Kind, id: String) {
            self.kind = kind
            self.id = id
        }

        /// Parses a dropped string. Text dragged from other apps is ignored.
        init?(_ rawValue: String) {
            let parts = rawValue.split(separator: ":", maxSplits: 2).map(String.init)
            guard parts.count == 3, parts[0] == Self.prefix, let kind = Kind(rawValue: parts[1]), !parts[2].isEmpty else {
                return nil
            }
            self.init(kind: kind, id: parts[2])
        }

        var rawValue: String { "\(Self.prefix):\(kind.rawValue):\(id)" }
    }

    var payload: Payload {
        switch self {
        case .folder(let folder): Payload(kind: .folder, id: folder.id)
        case .document(let document): Payload(kind: .document, id: document.id)
        case .presentation(let presentation): Payload(kind: .presentation, id: presentation.id)
        }
    }

    var isFolder: Bool {
        if case .folder = self { true } else { false }
    }

    var isFavorite: Bool {
        switch self {
        case .folder(let folder): folder.favorite
        case .document(let document): document.isFavorite
        case .presentation(let presentation): presentation.favorite
        }
    }

    /// Where opening the item goes; nil for a presentation, opened in the browser.
    var route: DocumentsRoute? {
        switch self {
        case .folder(let folder): .folder(folder)
        case .document(let document): .document(id: document.id, title: document.displayTitle)
        case .presentation: nil
        }
    }
}

/// A folder or a document in the folder grid, the staggered grid or the list.
struct ItemCard: View {
    enum Style {
        case grid
        case staggered
        case row
    }

    let item: FolderItem
    let isDropTarget: Bool
    var isSelected = false
    var style: Style = .grid
    /// Marks the documents changed on this device since their last sync, like the cloud icon
    /// of `NotesCardsScreen` in the Compose app.
    var showsSyncState = false
    /// With it, the icon of a folder opens the icon picker, like the icon of a folder card in
    /// the Compose app. Without it (a drag preview) the icon is just drawn.
    var onFolderIconPick: ((IconInfo?) -> Void)?
    /// With it, a folder card shows the "more" button at its top right that opens the edition
    /// sheet of the folder, like the one of `FolderItem` in the Compose app.
    var onFolderEdit: (() -> Void)?
    /// With it, a presentation card shows the "more" button at its top right with its actions
    /// (open, copy link, edit, unpublish), like the menu of a presentation card in the Compose app.
    var presentationActions: PresentationActions?

    var body: some View {
        Group {
            if style == .row {
                row
            } else {
                card
            }
        }
        .background(
            isDropTarget || isSelected ? WrColors.accent.opacity(0.15) : WrColors.surface,
            in: RoundedRectangle(cornerRadius: cornerRadius)
        )
        .overlay {
            RoundedRectangle(cornerRadius: cornerRadius)
                .strokeBorder(
                    isDropTarget || isSelected ? WrColors.accent : WrColors.divider,
                    lineWidth: isDropTarget || isSelected ? 2 : 1
                )
        }
        .overlay(alignment: style == .row ? .trailing : .topTrailing) {
            if isSelected {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(WrColors.accent)
                    .padding(style == .row ? 12 : 8)
                    .transition(.scale.combined(with: .opacity))
            }
        }
        .animation(.snappy, value: isSelected)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .scaleEffect(isDropTarget ? (style == .row ? 1.02 : 1.04) : 1)
        .contentShape(RoundedRectangle(cornerRadius: cornerRadius))
    }

    private var cornerRadius: CGFloat { style == .row ? 12 : 16 }

    private var card: some View {
        VStack(alignment: .leading, spacing: 0) {
            // A document with a header, a picture or a color, shows it across the top of the
            // card, with the title on it, like `HeaderPreviewDrawer` of the Compose app.
            if let headerImageURL {
                header {
                    HeaderImageView(url: headerImageURL)
                        // A soft fade under the title keeps it readable on any picture.
                        .overlay {
                            LinearGradient(
                                colors: [.clear, WrColors.background.opacity(0.75)],
                                startPoint: .center,
                                endPoint: .bottom
                            )
                        }
                }
            } else if let headerColor {
                header { headerColor }
            }

            VStack(alignment: .leading, spacing: 8) {
                if !hasHeader {
                    HStack(alignment: .top) {
                        iconImage
                            .font(.title2)
                        Spacer()
                        badges
                    }

                    titleText
                }

                if let preview, !preview.isEmpty {
                    Text(preview)
                        .font(.caption)
                        .foregroundStyle(WrColors.textLighter)
                        .lineLimit(style == .staggered ? 10 : 3)
                        .multilineTextAlignment(.leading)
                }

                if style == .grid {
                    Spacer(minLength: 0)
                }

                footer
                    .font(.caption2)
                    .foregroundStyle(WrColors.textLighter)
            }
            .padding(CardSize.padding)
        }
        .frame(maxWidth: .infinity, minHeight: style == .grid ? CardSize.minHeight : nil, alignment: .topLeading)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius))
    }

    private func header<Background: View>(@ViewBuilder background: () -> Background) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            iconImage
                .font(.title3)
            titleText
        }
        .padding(CardSize.padding)
        .frame(
            maxWidth: .infinity,
            minHeight: headerImageURL == nil ? CardSize.colorHeaderHeight : CardSize.pictureHeaderHeight,
            alignment: .bottomLeading
        )
        .background(background())
        .clipped()
        .overlay(alignment: .topTrailing) {
            badges
                .padding(8)
        }
    }

    private var titleText: some View {
        Text(title)
            .font(.headline)
            .foregroundStyle(WrColors.textLight)
            .lineLimit(style == .staggered ? 4 : 2)
            .multilineTextAlignment(.leading)
    }

    /// The favorite star and the sync indicator, at the top right of the card, and the
    /// "more" button of a folder.
    private var badges: some View {
        HStack(spacing: 6) {
            favoriteStar
            syncIndicator
            editButton
            presentationMenu
        }
    }

    /// The actions of a presentation, behind its "more" button. Hidden while the card is selected.
    @ViewBuilder
    private var presentationMenu: some View {
        if case .presentation(let presentation) = item, let presentationActions {
            Menu {
                PresentationActionButtons(presentation: presentation, actions: presentationActions)
            } label: {
                Image(systemName: "ellipsis")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(WrColors.textLighter)
                    .frame(width: 28, height: 24)
                    .contentShape(RoundedRectangle(cornerRadius: 8))
            }
            .menuStyle(.button)
            .menuIndicator(.hidden)
            .buttonStyle(.plain)
            .fixedSize()
            .opacity(isSelected ? 0 : 1)
            .disabled(isSelected)
            .help("Presentation options")
            .accessibilityLabel("Presentation options")
            .accessibilityIdentifier("presentationCard.more")
        }
    }

    /// Opens the edition sheet of a folder (name and icon). Hidden while the card is selected,
    /// where the checkmark takes its place.
    @ViewBuilder
    private var editButton: some View {
        if case .folder = item, let onFolderEdit {
            Button(action: onFolderEdit) {
                Image(systemName: "ellipsis")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(WrColors.textLighter)
                    .frame(width: 28, height: 24)
                    .contentShape(RoundedRectangle(cornerRadius: 8))
            }
            .buttonStyle(.plain)
            .opacity(isSelected ? 0 : 1)
            .disabled(isSelected)
            .help("Edit folder")
            .accessibilityLabel("Edit folder")
            .accessibilityIdentifier("folderCard.edit")
        }
    }

    @ViewBuilder
    private var favoriteStar: some View {
        if isFavorite {
            Image(systemName: "star.fill")
                .font(.caption)
                .foregroundStyle(.yellow)
        }
    }

    /// Shown while the document has changes that were not sent to the backend yet.
    @ViewBuilder
    private var syncIndicator: some View {
        if needsSync {
            Image(systemName: "icloud.and.arrow.up")
                .font(.caption)
                .foregroundStyle(WrColors.textLighter)
                .accessibilityLabel("Not synced")
        }
    }

    private var row: some View {
        HStack(spacing: 12) {
            iconImage
                .font(.title3)
                .frame(width: 28)

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(title)
                        .font(.body.weight(.medium))
                        .foregroundStyle(WrColors.textLight)
                        .lineLimit(1)
                    favoriteStar
                    syncIndicator
                }
                if let preview, !preview.isEmpty {
                    Text(preview)
                        .font(.subheadline)
                        .foregroundStyle(WrColors.textLighter)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 8)

            footer
                .font(.caption)
                .foregroundStyle(WrColors.textLighter)
                .opacity(isSelected ? 0 : 1)

            editButton
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var iconImage: some View {
        switch item {
        case .folder(let folder):
            if let onFolderIconPick {
                FolderIconButton(icon: folder.icon, isDropTarget: isDropTarget, onPick: onFolderIconPick)
            } else {
                FolderIconImage(icon: folder.icon, isDropTarget: isDropTarget)
            }
        case .document(let document):
            DocumentIconImage(icon: document.icon)
        case .presentation:
            Image(systemName: "play.rectangle.fill")
                .foregroundStyle(WrColors.accent)
        }
    }

    private var title: String {
        switch item {
        case .folder(let folder): folder.displayTitle
        case .document(let document): document.displayTitle
        case .presentation(let presentation): presentation.title.isEmpty ? String(localized: "Untitled presentation") : presentation.title
        }
    }

    private var isFavorite: Bool { item.isFavorite }

    /// A document of a synced space with changes made since its last sync.
    var needsSync: Bool {
        guard showsSyncState, case .document(let document) = item else { return false }
        return document.isOutdated
    }

    private var preview: String? {
        switch item {
        case .document(let document): document.preview
        case .presentation: String(localized: "Presentation · on the web")
        case .folder: nil
        }
    }

    private var headerColor: Color? {
        if case .document(let document) = item { document.headerColor.map { Color(argb: $0) } } else { nil }
    }

    private var headerImageURL: URL? {
        if case .document(let document) = item { document.headerImageURL } else { nil }
    }

    private var hasHeader: Bool { headerImageURL != nil || headerColor != nil }

    @ViewBuilder
    private var footer: some View {
        switch item {
        case .folder(let folder):
            if let lastUpdatedAt = folder.lastUpdatedAt {
                Text(lastUpdatedAt, format: .relative(presentation: .named))
            }
        case .document(let document):
            if document.lastUpdatedAt > 0 {
                Text(document.lastUpdatedDate, format: .relative(presentation: .named))
            }
        case .presentation(let presentation):
            if presentation.updatedAt > 0 {
                Text(Date(timeIntervalSince1970: TimeInterval(presentation.updatedAt) / 1000), format: .relative(presentation: .named))
            }
        }
    }
}

extension FolderItem {
    var title: String {
        switch self {
        case .folder(let folder): folder.title
        case .document(let document): document.title
        case .presentation(let presentation): presentation.title
        }
    }

    /// Epoch milliseconds, the way documents keep their dates.
    var createdAtMillis: Int64 {
        switch self {
        case .folder(let folder): folder.createdAt?.millis ?? 0
        case .document(let document): document.createdAt
        case .presentation(let presentation): presentation.createdAt
        }
    }

    var lastUpdatedAtMillis: Int64 {
        switch self {
        case .folder(let folder): folder.lastUpdatedAt?.millis ?? 0
        case .document(let document): document.lastUpdatedAt
        case .presentation(let presentation): presentation.updatedAt
        }
    }
}

extension [FolderItem] {
    /// Folders and documents sorted together, like `sortedWithOrderBy` of the Compose app: the
    /// newest first for dates, alphabetically for names. Ties keep a fixed order by id.
    func sorted(by order: DocumentsOrder) -> [FolderItem] {
        sorted { first, second in
            switch order {
            case .updated where first.lastUpdatedAtMillis != second.lastUpdatedAtMillis:
                return first.lastUpdatedAtMillis > second.lastUpdatedAtMillis
            case .created where first.createdAtMillis != second.createdAtMillis:
                return first.createdAtMillis > second.createdAtMillis
            case .name:
                let comparison = first.title.localizedCaseInsensitiveCompare(second.title)
                if comparison != .orderedSame { return comparison == .orderedAscending }
            default:
                break
            }
            return first.id < second.id
        }
    }
}

extension FolderItem {
    /// Rough height of the card in the staggered grid, to balance its columns.
    var estimatedStaggeredHeight: Int {
        switch self {
        case .folder, .presentation: 100
        case .document(let document): 100 + min(document.preview.count, 400) / 2
        }
    }
}

extension View {
    /// Marks the view as the origin of a zoom into the screen pushed from it, like the shared
    /// element transition of the Compose app. iOS 18 has the transition; the Mac has no zoom for
    /// a pushed screen (`NavigationTransition.zoom` is unavailable there), and older iOS keeps
    /// the default push.
    @ViewBuilder
    func zoomTransitionSource(id: String, in namespace: Namespace.ID?, enabled: Bool) -> some View {
        #if os(iOS)
        if enabled, let namespace, #available(iOS 18, *) {
            matchedTransitionSource(id: id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Zooms the pushed screen out of the view marked with `zoomTransitionSource`.
    @ViewBuilder
    func zoomTransition(sourceID: String, in namespace: Namespace.ID) -> some View {
        #if os(iOS)
        if #available(iOS 18, *) {
            navigationTransition(.zoom(sourceID: sourceID, in: namespace))
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// On the Mac, a right click on a card offers to open it in a new tab, and on a folder to
    /// edit it, like the edition dialog of a folder card in the Compose desktop app. On iOS a long
    /// press starts a drag instead.
    @ViewBuilder
    func itemContextMenu(
        _ item: FolderItem,
        openInNewTab: (() -> Void)?,
        onEdit: ((Folder) -> Void)? = nil
    ) -> some View {
        #if os(macOS)
        if (item.isFolder && onEdit != nil) || openInNewTab != nil {
            contextMenu {
                if let openInNewTab {
                    Button {
                        openInNewTab()
                    } label: {
                        Label("Open in New Tab", systemImage: "plus.square.on.square")
                    }
                }
                if case .folder(let folder) = item, let onEdit {
                    Button {
                        onEdit(folder)
                    } label: {
                        Label("Edit folder…", systemImage: "pencil")
                    }
                }
            }
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Cmd+click opens in a new tab, like a browser, instead of the plain click's navigation.
    @ViewBuilder
    func openInNewTabOnCommandClick(_ openInNewTab: (() -> Void)?) -> some View {
        #if os(macOS)
        if let openInNewTab {
            highPriorityGesture(TapGesture().modifiers(.command).onEnded { openInNewTab() })
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Makes folder cards accept dragged items. Documents are not drop targets.
    @ViewBuilder
    func folderDropDestination(
        _ item: FolderItem,
        onDrop: @escaping (String, Folder) -> Void,
        isTargeted: @escaping (Bool) -> Void
    ) -> some View {
        if case .folder(let folder) = item {
            dropDestination(for: String.self) { payloads, _ in
                guard let payload = payloads.first,
                      let dragged = FolderItem.Payload(payload),
                      dragged.id != folder.id
                else { return false }

                onDrop(payload, folder)
                return true
            } isTargeted: { targeted in
                isTargeted(targeted)
            }
        } else {
            self
        }
    }
}

public struct DocumentRow: View {
    let document: WrDocument

    public init(document: WrDocument) {
        self.document = document
    }

    public var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(document.displayTitle)
                        .font(.body.weight(.medium))
                        .foregroundStyle(WrColors.textLight)
                        .lineLimit(1)
                    if document.isFavorite {
                        Image(systemName: "star.fill")
                            .font(.caption)
                            .foregroundStyle(.yellow)
                    }
                }

                if !document.preview.isEmpty {
                    Text(document.preview)
                        .font(.subheadline)
                        .foregroundStyle(WrColors.textLighter)
                        .lineLimit(2)
                }

                if document.lastUpdatedAt > 0 {
                    Text(document.lastUpdatedDate, format: .relative(presentation: .named))
                        .font(.caption)
                        .foregroundStyle(WrColors.textLighter)
                }
            }
        } icon: {
            Image(systemName: "doc.text")
                .foregroundStyle(WrColors.textLighter)
        }
    }
}

/// Which tag's documents the screen lists: its name and its explanation.
private struct TagHeaderView: View {
    let tag: DocumentTag

    var body: some View {
        HStack(alignment: .center, spacing: 10) {
            Circle()
                .fill(Color(red: 1, green: 0.76, blue: 0.03))
                .frame(width: 12, height: 12)
            VStack(alignment: .leading, spacing: 2) {
                Text("Tag").font(.caption).foregroundStyle(.secondary)
                Text(tag.name).font(.title3.weight(.bold)).lineLimit(1)
                if !tag.description.isEmpty {
                    Text(tag.description).font(.footnote).foregroundStyle(.secondary)
                        .lineLimit(3)
                        .truncationMode(.tail)
                }
            }
            Spacer()
        }
        .padding(.horizontal)
        .padding(.top, 12)
        .accessibilityIdentifier("tagHeader")
    }
}

/// What can be done with a published presentation from its card: its "more" menu and its
/// context menu show the same actions. `edit` is nil where the texts can't be edited (offline).
struct PresentationActions {
    var open: (WebPresentation) -> Void
    var edit: ((WebPresentation) -> Void)?
    var unpublish: (WebPresentation) -> Void
}

/// Open, copy the link, edit and unpublish, in the order of the Compose app's menu.
struct PresentationActionButtons: View {
    let presentation: WebPresentation
    let actions: PresentationActions

    var body: some View {
        Button("Open in the browser", systemImage: "safari") { actions.open(presentation) }
        Button("Copy link", systemImage: "link") {
            #if os(macOS)
            NSPasteboard.general.clearContents()
            NSPasteboard.general.setString(presentation.url, forType: .string)
            #else
            UIPasteboard.general.string = presentation.url
            #endif
        }
        if let edit = actions.edit {
            Button("Edit", systemImage: "pencil") { edit(presentation) }
        }
        Button("Unpublish", systemImage: "trash", role: .destructive) { actions.unpublish(presentation) }
    }
}

extension View {
    /// The actions of a published presentation, on the right-click / long press of its card.
    @ViewBuilder
    func presentationContextMenu(_ item: FolderItem, actions: PresentationActions) -> some View {
        if case .presentation(let presentation) = item {
            contextMenu { PresentationActionButtons(presentation: presentation, actions: actions) }
        } else {
            self
        }
    }
}

/// Follows the presentations published or unpublished from this app (by Claude Code or in a
/// menu), and asks before taking one down.
private struct PresentationUnpublishing: ViewModifier {
    let viewModel: FolderContentsViewModel
    @Binding var unpublishing: WebPresentation?
    /// The presentation whose texts are being edited, with the API that edits them.
    @Binding var editing: WebPresentation?
    let editor: WebPresentationEditing?
    let aiTasks: AiTasks

    func body(content: Content) -> some View {
        content
            .onReceive(NotificationCenter.default.publisher(for: .webPresentationsChanged)) { _ in
                Task { await viewModel.refreshPresentations() }
            }
            .confirmationDialog(
                "Unpublish this presentation?",
                isPresented: Binding(get: { unpublishing != nil }, set: { if !$0 { unpublishing = nil } }),
                titleVisibility: .visible,
                presenting: unpublishing
            ) { presentation in
                Button("Unpublish", role: .destructive) {
                    Task { await viewModel.unpublish(ids: [presentation.id]) }
                }
            } message: { presentation in
                Text("The link of \"\(presentation.title)\" will stop working for everyone who has it.")
            }
            .sheet(item: $editing) { presentation in
                if let editor {
                    PresentationEditView(presentation: presentation, api: editor, aiTasks: aiTasks)
                }
            }
    }
}

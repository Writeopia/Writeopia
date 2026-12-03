import Drawing
import Foundation
import Observation
import Writeopia
import WriteopiaUI
import WrAnalytics
import WrData
import WrModels
import WrNetwork

/// Where copied lines go; the system pasteboard in the app, a fake in tests.
public protocol LineClipboard {
    func copy(_ lines: [StoryStep])
}

public enum ExportFormat: String, CaseIterable, Identifiable {
    case json
    case markdown

    public var id: String { rawValue }

    var fileExtension: String {
        switch self {
        case .json: "json"
        case .markdown: "md"
        }
    }
}

/// What an AI command reads: the whole document or the step with the cursor.
/// Mirrors `AiTargetMode` of the Compose editor (selected lines aren't available on mobile).
public enum AiTargetMode: String, CaseIterable, Identifiable {
    case document
    case cursor
    /// The lines selected by sliding them. Only offered from the selection menu, like the
    /// Compose app does on mobile.
    case selectedLines

    public var id: String { rawValue }

    /// Targets the user can pick in the AI dialog opened from the regular menu.
    public static let pickable: [AiTargetMode] = [.document, .cursor]

    public var title: String {
        switch self {
        case .document: String(localized: "Document")
        case .cursor: String(localized: "Cursor")
        case .selectedLines: String(localized: "Selected lines")
        }
    }
}

/// Loads a document into the editor and runs the AI commands. Counterpart of
/// `NoteEditorKmpViewModel`: changes are kept in memory and not saved yet.
@Observable
public final class NoteEditorViewModel {
    public let writeopiaManager: WriteopiaStateManager
    public private(set) var isLoading = false
    public private(set) var errorMessage: String?
    public private(set) var hasLoaded = false
    public private(set) var isAiRunning = false

    // Menu of the editor (Compose `NoteGlobalActionsMenu`).
    public private(set) var isPublished = false
    public private(set) var isPublishing = false
    public var publishError: String?
    public var linkError: String?
    public var imageError: String?
    /// Why a drawing could not become an equation, or an equation could not be rendered.
    public var equationError: String?
    /// The equation being edited in the LaTeX dialog; nil while it is closed.
    public var equationEdition: EquationEdition?

    let documentId: String
    private let repository: DocumentsRepository
    private let analytics: AnalyticsTracker
    @ObservationIgnored private let aiClient: AiStreaming?
    @ObservationIgnored private let publishing: DocumentPublishing?
    @ObservationIgnored private let imageUploader: ImageUploading?
    /// Holds while the document opens, so the side menu can show it; nil when nothing shows it.
    @ObservationIgnored private let loadActivity: ContentLoadActivity?
    @ObservationIgnored private let isPremium: Bool
    @ObservationIgnored private let tagAgent: WritingAgentServing?
    /// The backend reading equations in drawings and rendering LaTeX; nil outside an online workspace.
    @ObservationIgnored private let equations: EquationServing?
    @ObservationIgnored private var equationTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var aiTask: Task<Void, Never>?
    @ObservationIgnored private var suggestionTask: Task<Void, Never>?
    @ObservationIgnored private var loadedDocument: WrDocument?

    // Persistence and sync, like `registerForSync` of the Compose editor.
    @ObservationIgnored private var syncing: DocumentSyncing? { repository as? DocumentSyncing }
    /// The backend AI that describes link cards; nil in the private space.
    @ObservationIgnored private var linkDescribing: LinkCardDescribing? { repository as? LinkCardDescribing }
    @ObservationIgnored private var linkCardTasks: [String: Task<Void, Never>] = [:]
    /// Steps as last saved on the device, to find what an edit changed.
    @ObservationIgnored private var savedSteps: [String: StoryStep] = [:]
    /// Steps as last sent to the backend.
    @ObservationIgnored private var pushedSteps: [String: StoryStep] = [:]
    @ObservationIgnored private var lastSyncTimestamp: Int64 = 0
    @ObservationIgnored private var changeCountAtLoad = 0
    @ObservationIgnored private var saveTask: Task<Void, Never>?
    @ObservationIgnored private var pushTask: Task<Void, Never>?
    public private(set) var isSyncing = false
    /// The presentation button: the cloud AI publishes a deck of the document as a web page; nil
    /// outside an online workspace.
    public private(set) var presentations: PresentationsViewModel?
    /// The writing agent, which suggests actions while the user writes; nil outside an online
    /// workspace, since only the backend answers it. The text it generates comes from the AI the
    /// user picked, like the other AI commands.
    public private(set) var writingAgent: WritingAgentController?
    /// What only the screen can do for the agent (the image picker, the drawing editor).
    @ObservationIgnored public var writingAgentUI: WritingAgentUI?
    /// Set once the document is deleted: nothing is saved or sent anymore.
    public private(set) var isDeleted = false
    public var deleteError: String?
    public private(set) var lastSyncFailed = false

    /// Delay after the last edit before sending to the backend. Saving on the device happens on
    /// every edit, like the Compose app.
    public var pushDelay: Duration = .seconds(2)

    // Search inside the document (Compose `showSearch`/`searchInDocument`).
    /// Whether the find bar shows. The matches stay highlighted while it does.
    public private(set) var isSearchVisible = false
    /// The words the global search found the document by, searched once it is loaded.
    @ObservationIgnored private var pendingSearchQuery: String?

    static let fontKey = "wr.editor.font"

    /// `aiClient` and `publishing` are nil in the private space, where there's no backend.
    /// `webPresentations` publishes the presentations of the document; nil hides the feature.
    public init(
        documentId: String,
        repository: DocumentsRepository,
        aiClient: AiStreaming? = nil,
        publishing: DocumentPublishing? = nil,
        imageUploader: ImageUploading? = nil,
        isPremium: Bool = false,
        webPresentations: WebPresentationPublishing? = nil,
        writingAgent: WritingAgentServing? = nil,
        imageGenerator: AiImageGenerating? = nil,
        headerImages: HeaderImageServing? = nil,
        equations: EquationServing? = nil,
        loadActivity: ContentLoadActivity? = nil,
        searchQuery: String? = nil,
        defaults: UserDefaults = .standard,
        writeopiaManager: WriteopiaStateManager = WriteopiaStateManager(),
        analytics: AnalyticsTracker = Analytics.shared
    ) {
        self.documentId = documentId
        self.repository = repository
        self.analytics = analytics
        self.pendingSearchQuery = searchQuery.flatMap { $0.isEmpty ? nil : $0 }
        self.aiClient = aiClient
        self.publishing = publishing
        self.imageUploader = imageUploader
        self.loadActivity = loadActivity
        self.isPremium = isPremium
        self.tagAgent = writingAgent
        self.equations = equations
        self.defaults = defaults
        self.writeopiaManager = writeopiaManager
        writeopiaManager.onEquationEdit = { [weak self] step in self?.editEquation(stepId: step.id) }
        writeopiaManager.fontFamily = defaults.string(forKey: Self.fontKey).flatMap(EditorFont.init(rawValue:)) ?? .system
        writeopiaManager.customDrawableTypes = [StoryType.drawing.number]
        writeopiaManager.documentCardPreview = { [repository] id in
            guard let document = try? await repository.document(id: id), !document.deleted else { return nil }
            return document.cardPreview()
        }

        if aiClient != nil {
            writeopiaManager.onGenerateSection = { [weak self] stepId in self?.generateSection(stepId: stepId) }
            writeopiaManager.onListStarted = { [weak self] stepId in self?.suggestListItems(after: stepId) }
        }
        writeopiaManager.onLinkCardCreated = { [weak self] card in self?.describeLinkCard(card) }
        if let headerImages {
            writeopiaManager.headerImages = HeaderImagesModel(
                service: headerImages,
                documentTitle: { [weak writeopiaManager] in writeopiaManager?.title ?? "" },
                documentText: { [weak writeopiaManager] in
                    String((writeopiaManager?.documentTextWithTitle ?? "").prefix(WritingActionExecutor.imageContextLimit))
                },
                onApproved: { [weak writeopiaManager] url in writeopiaManager?.setHeaderImage(url) }
            )
        }
        // The cloud AI writes the presentations and the backend publishes them; the backend
        // reads the document it has, so the pending edits go first.
        if let generator = webPresentations as? WebPresentationGenerating {
            self.presentations = PresentationsViewModel(
                documentId: documentId,
                generator: generator,
                beforeGenerate: { [weak self] in await self?.flush() }
            )
        }

        if let writingAgent {
            let executor = WritingActionExecutor(
                manager: writeopiaManager,
                resolveAi: { aiClient },
                resolveImageAi: { imageGenerator },
                createDocument: { [weak self] title in
                    guard let self else { throw CancellationError() }
                    let page = try await self.repository.createDocument(
                        title: title,
                        parentId: self.loadedDocument?.parentId ?? Folder.rootId
                    )
                    return (page.id, page.displayTitle)
                }
            )
            self.writingAgent = WritingAgentController(
                api: writingAgent,
                manager: writeopiaManager,
                executor: executor,
                folders: RepositoryDocumentFolders(
                    documentId: documentId,
                    parentId: { [weak self] in self?.loadedDocument?.parentId ?? Folder.rootId },
                    repository: repository,
                    resolveAi: { aiClient },
                    onMoved: { [weak self] folderId in self?.documentMoved(to: folderId) }
                ),
                // A document without tags is offered some from the workspace catalogue.
                tags: RepositoryDocumentTags(
                    workspaceId: { [weak self] in self?.loadedDocument?.workspaceId ?? "" },
                    tagIds: { [weak self] in self?.tagIds ?? [] },
                    repository: repository,
                    api: writingAgent,
                    onAdded: { [weak self] ids in self?.tagsAdded(ids) }
                ),
                ui: { [weak self] in self?.writingAgentUI ?? NoWritingAgentUI() },
                isEnabled: { [weak self] in self?.isLocked == false }
            )
        }
    }

    public var showsPresentations: Bool { presentations != nil }

    /// Presentations are published on the backend, which takes them from premium accounts only.
    public var presentationsNeedPremium: Bool { presentations != nil && !isPremium }

    /// The document moved to another folder (by the writing agent), so what's saved next keeps
    /// the new folder.
    func documentMoved(to folderId: String) {
        loadedDocument?.parentId = folderId
    }

    // MARK: - Tags

    /// The ids of the tags of the document, from the workspace catalogue. Saved with the document.
    public private(set) var tagIds: [String] = []

    /// The tag catalogue of the workspace, by name, without the deleted ones.
    public private(set) var workspaceTags: [DocumentTag] = []

    /// The tags of the document with their names and explanations.
    public var documentTags: [DocumentTag] {
        workspaceTags.filter { tagIds.contains($0.id) }
    }

    /// True when the cloud AI can make up a tag: the writing agent of an online workspace.
    public var canSuggestTagWithAi: Bool { tagAgent != nil }

    public func reloadTags() async {
        workspaceTags = (try? await repository.tags()) ?? []
    }

    public func addTag(id: String) {
        guard !isLocked, !id.isEmpty, !tagIds.contains(id) else { return }
        tagIds.append(id)
        documentChanged()
    }

    public func removeTag(id: String) {
        guard !isLocked, tagIds.contains(id) else { return }
        tagIds.removeAll { $0 == id }
        documentChanged()
    }

    /// Makes a tag in the catalogue and adds it to the document.
    @discardableResult
    public func createTag(name: String, description: String) async throws -> DocumentTag {
        let tag = DocumentTag(
            workspaceId: loadedDocument?.workspaceId ?? "",
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            description: description.trimmingCharacters(in: .whitespacesAndNewlines)
        )
        try await repository.saveTag(tag)
        workspaceTags = (workspaceTags + [tag]).sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        addTag(id: tag.id)
        if tag.workspaceId != Workspace.localId {
            analytics.capture("tag_created", properties: ["tag_name": tag.name])
        }
        return tag
    }

    /// Asks the cloud AI for a tag: a name and an explanation for the user to edit and confirm.
    public func suggestTagWithAi() async throws -> (name: String, description: String) {
        guard let tagAgent else { throw WritingAgentError.noAi }
        let answer = try await tagAgent.createTag(
            TagCreateRequest(
                documentTitle: title,
                documentText: String(writeopiaManager.documentTextWithTitle.prefix(WritingAgentController.documentTextLimit)),
                existingTagNames: workspaceTags.map(\.name)
            )
        )
        guard answer.error == nil, !answer.name.isEmpty else { throw WritingAgentError.emptyAnswer }
        return (answer.name, answer.description)
    }

    /// The writing agent added tags (new ones included): the document carries them from now on.
    private func tagsAdded(_ ids: [String]) {
        for id in ids where !tagIds.contains(id) {
            tagIds.append(id)
        }
        documentChanged()
        Task { await reloadTags() }
    }

    /// The editor is closing: nothing is asked or applied anymore.
    public func editorClosed() {
        cancelAi()
        writingAgent?.stop()
    }

    // MARK: - Selected lines

    /// Copies the selected lines, with their formatting, like `copySelection` of the Compose app.
    public func copySelectedLines(to pasteboard: LineClipboard) {
        let lines = writeopiaManager.selectedLines.filter { $0.text != nil }
        guard !lines.isEmpty else { return }
        pasteboard.copy(lines)
    }

    public func cutSelectedLines(to pasteboard: LineClipboard) {
        copySelectedLines(to: pasteboard)
        writeopiaManager.deleteSelectedLines()
    }

    /// Creates a document named after the last selected line and links it right below, like
    /// "Link to page" of the Compose selection menu. With `asCard`, the link is drawn as a card
    /// with the first lines of the new document ("Page card").
    public func linkSelectionToNewPage(asCard: Bool = false) async {
        guard writeopiaManager.isEditable, let last = writeopiaManager.selectedLines.last else { return }
        let title = (last.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)

        do {
            let page = try await repository.createDocument(
                title: title.isEmpty ? "Untitled" : title,
                parentId: loadedDocument?.parentId ?? Folder.rootId
            )
            writeopiaManager.addDocumentLinkAfterSelection(documentId: page.id, title: page.displayTitle, asCard: asCard)
        } catch {
            linkError = error.userMessage
        }
    }

    // MARK: - Images

    /// Adds a picked image: it's saved on the device and shown right away, then uploaded in the
    /// open space so other devices can see it, like `addImage` of the Compose app. When the
    /// upload fails the image stays local.
    public func addImage(_ data: Data) async {
        guard writeopiaManager.isEditable else { return }

        guard let jpeg = ImageProcessing.jpeg(from: data) else {
            imageError = String(localized: "This image can't be added.")
            return
        }

        let file: URL
        do {
            file = try ImageFiles.save(jpeg)
        } catch {
            imageError = String(localized: "The image couldn't be saved on this device.")
            return
        }

        guard let stepId = writeopiaManager.addImage(
            path: file.path(percentEncoded: false),
            uploading: imageUploader != nil
        ) else { return }

        guard let imageUploader else { return }
        let url = try? await imageUploader.uploadImage(jpeg, fileName: file.lastPathComponent, mimeType: "image/jpeg")
        writeopiaManager.imageUploadFinished(stepId: stepId, url: url)
    }

    // MARK: - Drawing

    /// Stores a drawing from the drawing editor: a new `DRAWING` step at the end of the document,
    /// or the updated strokes of the step with `stepId`. Empty new drawings are dropped.
    public func saveDrawing(_ drawing: DrawingData, stepId: String?) {
        if let stepId {
            writeopiaManager.updateText(drawing.toJson(), stepId: stepId)
        } else if !drawing.isEmpty {
            writeopiaManager.addAtTheEnd(StoryStep(type: .drawing, text: drawing.toJson(), position: Rank.first))
        }
    }

    // MARK: - Equations

    /// Whether the cloud can read and render equations right now.
    public var canConvertToEquation: Bool { equations != nil }

    /// Asks the cloud AI to read the equation in the drawing `stepId` and replaces the drawing
    /// with it, at the same position, like `convertDrawingToEquation` of the Compose editor.
    /// Undo brings the drawing back.
    public func convertDrawingToEquation(stepId: String) {
        guard writeopiaManager.isEditable, equationTasks[stepId] == nil,
              let step = writeopiaManager.step(withId: stepId),
              step.type.number == StoryType.drawing.number,
              let drawingJson = step.text, !drawingJson.isEmpty
        else { return }
        guard let equations else {
            equationError = String(localized: "Sign in to an online workspace to use the cloud AI.")
            return
        }

        writeopiaManager.convertingDrawingStepIds.insert(stepId)
        equationTasks[stepId] = Task { [weak self] in
            defer {
                // A cancelled task was replaced by another on the same step: that one owns the state now.
                if !Task.isCancelled {
                    self?.writeopiaManager.convertingDrawingStepIds.remove(stepId)
                    self?.equationTasks[stepId] = nil
                }
            }
            do {
                let equation = try await equations.recognizeEquation(drawingJson: drawingJson)
                guard !Task.isCancelled, let self else { return }
                // The drawing may have left the document while the AI read it.
                guard writeopiaManager.step(withId: stepId)?.type.number == StoryType.drawing.number else { return }
                writeopiaManager.setEquation(stepId: stepId, latex: equation.latex, imageUrl: equation.imageUrl)
            } catch {
                guard !Task.isCancelled else { return }
                self?.equationError = error.userMessage
            }
        }
    }

    /// Opens the dialog that edits the LaTeX of the equation `stepId`.
    public func editEquation(stepId: String) {
        guard writeopiaManager.isEditable, let step = writeopiaManager.step(withId: stepId) else { return }
        equationEdition = EquationEdition(stepId: stepId, latex: step.text ?? "")
    }

    /// Puts the LaTeX of the dialog in its equation, with the picture the backend renders of it.
    /// Without the cloud the step keeps the LaTeX as text and no picture.
    public func saveEquation() {
        guard let edition = equationEdition else { return }
        equationEdition = nil
        let latex = edition.latex.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !latex.isEmpty, writeopiaManager.isEditable else { return }

        guard let equations else {
            writeopiaManager.setEquation(stepId: edition.stepId, latex: latex, imageUrl: nil)
            return
        }

        writeopiaManager.renderingEquationStepIds.insert(edition.stepId)
        equationTasks[edition.stepId]?.cancel()
        equationTasks[edition.stepId] = Task { [weak self] in
            defer {
                // A cancelled task was replaced by another on the same step: that one owns the state now.
                if !Task.isCancelled {
                    self?.writeopiaManager.renderingEquationStepIds.remove(edition.stepId)
                    self?.equationTasks[edition.stepId] = nil
                }
            }
            do {
                let equation = try await equations.renderEquation(latex: latex)
                guard !Task.isCancelled, let self else { return }
                writeopiaManager.setEquation(stepId: edition.stepId, latex: equation.latex, imageUrl: equation.imageUrl)
            } catch {
                guard !Task.isCancelled else { return }
                self?.equationError = error.userMessage
            }
        }
    }

    // MARK: - Delete

    /// Deletes the document, like "Delete" of the Compose editor. Returns true when it's gone so
    /// the editor can close.
    public func deleteDocument() async -> Bool {
        pushTask?.cancel()
        aiTask?.cancel()
        do {
            try await repository.deleteDocument(id: documentId)
            isDeleted = true
            analytics.capture("document_deleted", properties: ["document_id": documentId])
            return true
        } catch {
            deleteError = error.userMessage
            return false
        }
    }

    // MARK: - Menu

    public var isLocked: Bool { !writeopiaManager.isEditable }

    /// Locks the document against edits, like "Lock document" in the Compose menu.
    public func toggleLock() {
        writeopiaManager.isEditable.toggle()
        if isLocked {
            writeopiaManager.clearLineSelection()
        }
        documentChanged()
    }

    /// Whether the document is a favorite, like "Favorite" in the Compose menu.
    public private(set) var isFavorite = false
    /// Why the last favorite or move of the menu failed.
    public var menuActionError: String?

    /// True while a favorite is being saved: the toggle waits for it, so two quick taps can't
    /// both start from the same state.
    public private(set) var isSavingFavorite = false

    /// Favorites the document, or removes it from the favorites. The state changes once saved.
    public func toggleFavorite() async {
        guard !isSavingFavorite else { return }
        isSavingFavorite = true
        defer { isSavingFavorite = false }

        let favorite = !isFavorite
        do {
            try await repository.setFavorite(ids: [documentId], favorite: favorite)
            isFavorite = favorite
            loadedDocument?.isFavorite = favorite
        } catch {
            menuActionError = error.userMessage
        }
    }

    /// The icon next to the title, like "Icon" in the Compose menu.
    public var documentIcon: IconInfo? { writeopiaManager.documentIcon }

    /// Puts `icon` next to the title, or takes it away when nil. Shown right away; the
    /// repository tells the sidebar and the lists, which show it too.
    public func changeIcon(_ icon: IconInfo?) async {
        let previous = documentIcon
        documentIconChanged(id: documentId, icon: icon)
        do {
            try await repository.updateDocumentIcon(id: documentId, icon: icon)
        } catch {
            documentIconChanged(id: documentId, icon: previous)
            menuActionError = error.userMessage
        }
    }

    /// The folder the document is in, where "Move to" starts.
    public var folderId: String { loadedDocument?.parentId ?? Folder.rootId }

    /// The folders "Move to" browses.
    var folderRepository: DocumentsRepository { repository }

    /// Moves the document into `folderId`, like "Move to" in the Compose menu.
    public func move(to folderId: String) async {
        guard folderId != self.folderId else { return }
        do {
            try await repository.moveDocument(id: documentId, toFolder: folderId)
            documentMoved(to: folderId)
        } catch {
            menuActionError = error.userMessage
        }
    }

    public var fontFamily: EditorFont { writeopiaManager.fontFamily }

    /// Changes the font of the editor. It's remembered for every document.
    public func changeFontFamily(_ font: EditorFont) {
        writeopiaManager.fontFamily = font
        defaults.set(font.rawValue, forKey: Self.fontKey)
    }

    /// The document as it is now in the editor.
    public var currentDocument: WrDocument {
        let base = loadedDocument ?? WrDocument(id: documentId, title: "", workspaceId: "")
        return WrDocument(
            id: base.id,
            title: writeopiaManager.title,
            workspaceId: base.workspaceId,
            content: writeopiaManager.documentContent,
            createdAt: base.createdAt,
            lastUpdatedAt: base.lastUpdatedAt,
            isFavorite: base.isFavorite,
            parentId: base.parentId,
            tagIds: tagIds
        )
    }

    /// JSON in the format the Compose app shares: the document wrapped in `{"data": ...}`.
    public func exportJson() throws -> String {
        struct Wrapper: Encodable { let data: WrDocument }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return String(decoding: try encoder.encode(Wrapper(data: currentDocument)), as: UTF8.self)
    }

    public func exportMarkdown() -> String {
        DocumentToMarkdown.parse(writeopiaManager.documentContent)
    }

    /// Writes an export to a temporary file named after the document, ready to be shared.
    public func exportFile(_ format: ExportFormat) throws -> URL {
        let content = switch format {
        case .json: try exportJson()
        case .markdown: exportMarkdown()
        }
        let name = Self.fileName(for: writeopiaManager.title)
        let url = FileManager.default.temporaryDirectory.appending(path: "\(name).\(format.fileExtension)")
        try content.write(to: url, atomically: true, encoding: .utf8)
        analytics.capture("document_exported", properties: ["document_id": documentId, "format": format.rawValue])
        return url
    }

    static func fileName(for title: String) -> String {
        let cleaned = title
            .components(separatedBy: CharacterSet.alphanumerics.union(.whitespaces).inverted)
            .joined()
            .trimmingCharacters(in: .whitespaces)
            .replacingOccurrences(of: " ", with: "_")
        return cleaned.isEmpty ? "Untitled" : cleaned
    }

    // MARK: - Publish

    /// Publishing is for premium users in the open space, as in the Compose app.
    public var canPublish: Bool { publishing != nil && isPremium }

    public var siteURL: URL { PublishingAPI.siteURL(documentId: documentId) }

    public func loadPublishState() async {
        guard canPublish, let publishing else { return }
        do {
            isPublished = try await publishing.isPublished(documentId: documentId)
        } catch {
            publishError = error.userMessage
        }
    }

    public func setPublished(_ published: Bool) async {
        guard canPublish, let publishing else { return }
        isPublishing = true
        defer { isPublishing = false }

        do {
            if published {
                try await publishing.publish(documentId: documentId)
                analytics.capture("document_published", properties: ["document_id": documentId])
            } else {
                try await publishing.unpublish(documentId: documentId)
            }
            isPublished = published
        } catch {
            publishError = error.userMessage
        }
    }

    public var isAiAvailable: Bool { aiClient != nil }

    /// The quick actions offered for each target, like the AI dialog of the Compose editor.
    /// They all work on existing text, so there is none for the cursor: the command tab is the
    /// way there.
    public static func commands(for mode: AiTargetMode) -> [AiCommand] {
        switch mode {
        case .document, .selectedLines: AiCommand.quickActions
        case .cursor: []
        }
    }

    /// The `command` property of the `ai_command_used` event: the quick action's name, or
    /// "custom" for a free command typed in the command tab (`runAiCommand`), which has no
    /// `AiCommand` of its own.
    static func analyticsCommandName(_ command: AiCommand?) -> String {
        command?.rawValue ?? "custom"
    }

    /// Characters of the document sent with a free command. The backend cuts it further for
    /// the judge; a rewrite sends `DocumentRewrite.markdownLimit` at most.
    static let commandContextLimit = 24_000

    /// Runs a free `command` typed by the user, about the document and the lines selected
    /// right now, if any. The AI decides first (with Jev, on the backend) whether the command
    /// asks for new content, which streams in as an answer after the selection or at the end
    /// of the document, or changes the text the user has: the selected lines, replaced, or the
    /// document, rewritten. A skeleton stands in for the text meanwhile. An AI without a judge
    /// always adds.
    public func runAiCommand(_ command: String) {
        let text = command.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let aiClient, !isAiRunning, !text.isEmpty, writeopiaManager.isEditable else { return }

        analytics.capture(
            "ai_command_used",
            properties: ["command": Self.analyticsCommandName(nil), "document_id": documentId]
        )

        let manager = writeopiaManager
        let selectedLines = manager.selectedLines
        let request = AiCommandRequest(
            command: text,
            selectedText: manager.selectedLinesText,
            documentTitle: manager.title,
            documentText: String(manager.documentText.prefix(Self.commandContextLimit))
        )
        // New content goes after the selection, or at the end of the document: the command is
        // typed in its own field, so the cursor is not where the user is looking.
        let answerPosition = selectedLines.isEmpty ? manager.lastPosition : manager.selectedPositions.last

        isAiRunning = true
        aiTask = Task { [weak self] in
            // Adding never loses text, so it is what happens when the judge is unavailable.
            let intent = ((try? await aiClient.commandIntent(request)) ?? nil) ?? .add
            guard let self, !Task.isCancelled else {
                self?.isAiRunning = false
                return
            }

            switch intent {
            case .add:
                var addRequest = request
                addRequest.intent = .add
                let answerId = writeopiaManager.loadingAtPosition(answerPosition)
                await writeAnswer(aiClient.streamCommand(addRequest), answerId: answerId)
            case .replace where !selectedLines.isEmpty:
                await replaceSelectedLines(selectedLines, request: request, ai: aiClient)
            case .replace, .rewrite:
                await rewriteDocument(request, ai: aiClient)
            }
            isAiRunning = false
        }
    }

    /// Replaces `lines` by the answer of the AI about them. A skeleton stands in for them
    /// meanwhile; they come back as they were if the AI fails.
    private func replaceSelectedLines(_ lines: [StoryStep], request: AiCommandRequest, ai: AiStreaming) async {
        let manager = writeopiaManager
        let skeleton = StoryStep(type: .skeleton, text: request.selectedText, position: Rank.first)
        guard manager.beginAiRewrite(of: Set(lines.map(\.id)), with: [skeleton]) else { return }

        var replaceRequest = request
        replaceRequest.intent = .replace
        let (answer, error) = await collect(ai.streamCommand(replaceRequest))
        let steps = MarkdownSteps.parse(answer)

        if error != nil || steps.isEmpty {
            manager.updateAiRewrite(of: [skeleton.id], with: lines)
        } else {
            manager.updateAiRewrite(of: [skeleton.id], with: steps)
        }
    }

    /// Rewrites the document (or the part of it around the cursor that fits) with the answer
    /// of the AI, which gets it as Markdown and returns it whole. The lines take their new
    /// shape as the answer arrives; blocks the AI cannot write stay as they are.
    private func rewriteDocument(_ request: AiCommandRequest, ai: AiStreaming) async {
        let manager = writeopiaManager
        guard let rewrite = DocumentRewrite.build(manager.documentContent, cursorStepId: manager.currentTextStep?.step.id) else { return }

        var rewriteRequest = request
        rewriteRequest.intent = .rewrite
        rewriteRequest.selectedText = ""
        rewriteRequest.documentText = rewrite.markdown

        let skeleton = StoryStep(type: .skeleton, text: rewrite.originalText, position: Rank.first)
        let first = [skeleton] + rewrite.keptBlocksInOrder
        guard manager.beginAiRewrite(of: Set(rewrite.stepIds), with: first) else { return }
        var regionIds = Set(first.map(\.id))

        var answer = ""
        var failure: Error?
        do {
            for try await partial in ai.streamCommand(rewriteRequest) {
                answer = partial
                let parsed = rewrite.parse(answer)
                let next = parsed.steps + [skeleton] + parsed.pendingBlocks
                manager.updateAiRewrite(of: regionIds, with: next)
                regionIds = Set(next.map(\.id))
            }
        } catch {
            failure = error
        }

        let parsed = rewrite.parse(answer)
        if failure != nil || parsed.steps.isEmpty {
            // The document comes back as it was, so nothing is lost when the AI fails.
            manager.updateAiRewrite(of: regionIds, with: rewrite.originalSteps)
        } else {
            manager.updateAiRewrite(of: regionIds, with: parsed.steps + parsed.pendingBlocks)
        }
    }

    /// The whole answer of `stream`, and the error that ended it, if any.
    private func collect(_ stream: AsyncThrowingStream<String, Error>) async -> (String, Error?) {
        var answer = ""
        do {
            for try await partial in stream { answer = partial }
        } catch {
            return (answer, error)
        }
        return (answer, nil)
    }

    /// Sends the text of `mode` to the AI and streams the answer into the document, below the
    /// text it was based on. A loading step shows until the first part of the answer arrives.
    public func runAi(_ command: AiCommand, mode: AiTargetMode) {
        guard let aiClient else { return }

        let input: (text: String, position: String?)?
        switch mode {
        case .document:
            input = (writeopiaManager.documentText, writeopiaManager.lastPosition)
        case .cursor:
            input = writeopiaManager.currentTextStep.map { ($0.step.text ?? "", $0.position) }
        case .selectedLines:
            input = (writeopiaManager.selectedLinesText, writeopiaManager.selectedPositions.last)
        }

        guard let input, !input.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        analytics.capture(
            "ai_command_used",
            properties: ["command": Self.analyticsCommandName(command), "document_id": documentId]
        )
        streamAnswer(command, prompt: input.text, after: input.position)
    }

    /// Characters of the document sent as context of a section or of list suggestions, so the
    /// request fits in the on-device model.
    static let contextLimit = 4000

    /// Writes the content of the heading with `stepId` right below it, like the AI wand of the
    /// Compose app (`aiSection`).
    public func generateSection(stepId: String) {
        guard aiClient != nil, !isAiRunning,
              let heading = writeopiaManager.headingText(stepId: stepId),
              let position = writeopiaManager.position(of: stepId)
        else { return }

        let document = String(writeopiaManager.documentText.prefix(Self.contextLimit))
        let prompt = """
            Create a document section for a document.
            The document is:
            ```
            \(document)
            ```

            Use the language of the text. Do not add titles. Create content for this section: \(heading)
            """
        streamAnswer(.prompt, prompt: prompt, after: position)
    }

    /// Asks the AI for the next items of the list that ends with `stepId` and shows them as
    /// suggestions, like `generateSuggestionsList` of the SDK. Not streamed: the items show up
    /// together.
    public func suggestListItems(after stepId: String) {
        guard let aiClient, !isAiRunning, writeopiaManager.isEditable else { return }

        let context = String(writeopiaManager.documentText.prefix(Self.contextLimit))
        let prompt = "Generate a list of options. Start each options with a line break and \"-\". Generate at most 5 items. Use this context to generate the list: \(context)"

        suggestionTask?.cancel()
        // Shares `isAiRunning` with the answers, so only one AI request runs at a time.
        isAiRunning = true
        suggestionTask = Task { [weak self] in
            var answer = ""
            do {
                for try await partial in aiClient.stream(.prompt, prompt: prompt) {
                    answer = partial
                }
            } catch {
                self?.isAiRunning = false
                return
            }
            guard let self else { return }
            self.isAiRunning = false
            guard !Task.isCancelled else { return }
            let items = MarkdownSteps.listItems(answer, limit: 5)
            self.writeopiaManager.showAiSuggestions(items, after: stepId)
        }
    }

    public func acceptAiSuggestions() {
        writeopiaManager.acceptAiSuggestions()
    }

    public func dismissAiSuggestions() {
        suggestionTask?.cancel()
        writeopiaManager.dismissAiSuggestions()
    }

    /// Loads the model ahead of a request, e.g. when the AI dialog opens.
    public func prewarmAi() {
        aiClient?.prewarm()
    }

    /// Streams the answer of `prompt` into a new AI answer after `position`. A loading step
    /// shows until the first part of the answer arrives.
    private func streamAnswer(_ command: AiCommand, prompt: String, after position: String?) {
        guard let aiClient, !isAiRunning else { return }

        let answerId = writeopiaManager.loadingAtPosition(position)
        isAiRunning = true
        aiTask = Task { [weak self] in
            await self?.writeAnswer(aiClient.stream(command, prompt: prompt), answerId: answerId)
            self?.isAiRunning = false
        }
    }

    /// Writes the answer of `stream` into the loading step `answerId`, as it comes, which
    /// becomes the AI answer with the first part of it.
    private func writeAnswer(_ stream: AsyncThrowingStream<String, Error>, answerId: String) async {
        var receivedAnswer = false
        do {
            for try await answer in stream {
                receivedAnswer = true
                writeopiaManager.showAiAnswer(answer, stepId: answerId)
            }
            if !receivedAnswer {
                writeopiaManager.removeStep(stepId: answerId)
            }
        } catch is CancellationError {
            if !receivedAnswer { writeopiaManager.removeStep(stepId: answerId) }
        } catch let error as AiStreamError {
            writeopiaManager.showAiAnswer(String(localized: "Error. Message: \(error.message)"), stepId: answerId)
        } catch {
            writeopiaManager.showAiAnswer(String(localized: "Error. Message: \(error.userMessage)"), stepId: answerId)
        }
        writeopiaManager.aiAnswerFinished(stepId: answerId)
    }

    public func cancelAi() {
        aiTask?.cancel()
        suggestionTask?.cancel()
        writingAgent?.executor.cancel()
    }

    // MARK: - Link cards

    /// Asks the backend to describe the page of a link card that was just pasted. The card is
    /// already in the editor; this only fills in its description. The pending edits go first,
    /// so the backend has the card, and the described card comes back through the sync.
    func describeLinkCard(_ card: StoryStep) {
        guard let linkDescribing, !isDeleted else {
            writeopiaManager.linkCardDescriptionFailed(stepId: card.id)
            return
        }

        linkCardTasks[card.id]?.cancel()
        linkCardTasks[card.id] = Task { [weak self] in
            guard let self else { return }
            defer { linkCardTasks[card.id] = nil }
            await flush()
            do {
                let described = try await linkDescribing.describeLinkCard(documentId: documentId, step: card)
                guard !Task.isCancelled, let description = described.text, !description.isEmpty else {
                    writeopiaManager.linkCardDescriptionFailed(stepId: card.id)
                    return
                }
                writeopiaManager.linkCardDescribed(stepId: card.id, description: description)
                documentChanged()
            } catch {
                writeopiaManager.linkCardDescriptionFailed(stepId: card.id)
            }
        }
    }

    /// The sidebar gave the document another icon while it's open: it shows by the title now.
    public func documentIconChanged(id: String, icon: IconInfo?) {
        guard id == documentId else { return }
        loadedDocument?.icon = icon
        writeopiaManager.documentIcon = icon
    }

    // MARK: - Search in the document

    /// The words typed in the find bar; the matches follow every change.
    public var searchText: String {
        get { writeopiaManager.searchQuery }
        set { writeopiaManager.search(newValue) }
    }

    public var searchResultCount: Int { writeopiaManager.searchMatches.count }

    public var searchResultIndex: Int { writeopiaManager.currentSearchIndex }

    /// Opens the find bar, searching `query` right away when given (the words the global search
    /// found the document by); otherwise with what was typed before, if anything.
    public func showSearch(query: String? = nil) {
        isSearchVisible = true
        if let query { writeopiaManager.search(query) }
    }

    /// Closes the find bar and removes the highlights.
    public func hideSearch() {
        isSearchVisible = false
        writeopiaManager.clearSearch()
    }

    public func nextSearchResult() { writeopiaManager.nextSearchResult() }

    public func previousSearchResult() { writeopiaManager.previousSearchResult() }

    // MARK: - Persistence and sync

    private func show(_ document: WrDocument) {
        loadedDocument = document
        tagIds = document.tagIds
        isFavorite = document.isFavorite
        writeopiaManager.documentIcon = document.icon
        writeopiaManager.loadDocument(document)
        changeCountAtLoad = writeopiaManager.changeCount
        savedSteps = Dictionary(writeopiaManager.documentContent.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    }

    /// Merges the backend copy into the one shown, like `fetchAndMergeFromBackend`. The merge is
    /// only shown when nothing was typed yet, so no edit is lost; otherwise the local edits win
    /// and are sent with the next sync.
    public func mergeFromBackend() async {
        guard let syncing else { return }
        isSyncing = true
        defer { isSyncing = false }

        do {
            guard let merged = try await syncing.fetchAndMerge(documentId: documentId) else {
                lastSyncFailed = false
                return
            }
            lastSyncFailed = false
            if writeopiaManager.changeCount == changeCountAtLoad {
                show(merged)
                pushedSteps = savedSteps
            }
        } catch {
            lastSyncFailed = true
        }
    }

    /// Called on every change of the document: it's saved on the device right away, and sent to
    /// the backend after a pause in the typing.
    public func documentChanged() {
        guard hasLoaded else { return }

        // While Claude Code writes (AI mode) the writing agent stays quiet.
        if !writeopiaManager.isInputLocked { writingAgent?.storyChanged() }
        saveNow()

        guard syncing != nil else { return }
        pushTask?.cancel()
        pushTask = Task { [weak self, pushDelay] in
            try? await Task.sleep(for: pushDelay)
            guard !Task.isCancelled else { return }
            await self?.pushNow()
        }
    }

    /// Sends what's pending right away, e.g. when leaving the editor.
    public func flush() async {
        pushTask?.cancel()
        saveNow()
        await pushNow()
    }

    /// The document as it is in the editor, with the steps changed since the last save stamped
    /// with the current time (so merges pick the newest copy of each step).
    private func documentToSave() -> (document: WrDocument, changed: Bool) {
        let now = Date.nowMillis
        var changed = false
        let steps = writeopiaManager.documentContent.map { step -> StoryStep in
            var step = step
            // A step that only moved is a change too: its position goes to the backend.
            if let saved = savedSteps[step.id], saved.hasSameContent(as: step), saved.position == step.position {
                step.lastUpdatedAt = saved.lastUpdatedAt
            } else {
                step.lastUpdatedAt = now
                changed = true
            }
            return step
        }
        if Set(steps.map(\.id)) != Set(savedSteps.keys) { changed = true }

        let base = loadedDocument ?? WrDocument(id: documentId, title: "", workspaceId: "")
        let title = writeopiaManager.title
        if title != base.title || isLocked != base.isLocked || tagIds != base.tagIds { changed = true }

        var document = base
        document.title = title
        document.content = steps
        document.isLocked = isLocked
        document.tagIds = tagIds
        if changed { document.lastUpdatedAt = now }
        return (document, changed)
    }

    /// Writes the edit to the device. With a `StepStore` (SQLite) only the changed steps are
    /// written, like `OnUpdateDocumentTracker`; other repositories get the whole document.
    func saveNow() {
        guard hasLoaded, !isDeleted else { return }
        let (document, changed) = documentToSave()
        guard changed else { return }

        let changedSteps = document.content.filter { step in
            guard let saved = savedSteps[step.id] else { return true }
            return saved != step
        }
        let currentIds = Set(document.content.map(\.id))
        let deletedIds = savedSteps.keys.filter { !currentIds.contains($0) }

        do {
            if let store = repository as? StepStore {
                try store.saveEdit(document: document, changedSteps: changedSteps, deletedStepIds: deletedIds)
            } else {
                let repository = repository
                Task { try? await repository.save(document) }
            }
            loadedDocument = document
            savedSteps = Dictionary(document.content.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        } catch {
            errorMessage = String(localized: "The document couldn't be saved on this device.")
        }
    }

    /// Sends the steps changed and deleted since the last push, like `OnUpdateStoryStepSyncTracker`.
    func pushNow() async {
        guard hasLoaded, !isDeleted, let syncing, let document = loadedDocument else { return }

        let current = document.content
        let changes = current.filter { step in
            guard let pushed = pushedSteps[step.id] else { return true }
            return !pushed.hasSameContent(as: step) || pushed.position != step.position
        }
        let currentIds = Set(current.map(\.id))
        let deletions = pushedSteps.keys.filter { !currentIds.contains($0) }
        guard !changes.isEmpty || !deletions.isEmpty else { return }

        isSyncing = true
        defer { isSyncing = false }
        do {
            lastSyncTimestamp = try await syncing.pushSteps(
                document: document,
                changes: changes,
                deletions: deletions,
                lastSyncTimestamp: lastSyncTimestamp
            )
            pushedSteps = Dictionary(current.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            lastSyncFailed = false
        } catch {
            // Kept for the next push, or the next sync of the folder sends the whole document.
            lastSyncFailed = true
        }
    }

    /// Title as it is being typed.
    public var title: String { writeopiaManager.title }

    /// Opens the document the way the side menu expects: the copy on the device is shown right
    /// away, then the backend copy is merged into it. `afterLocalLoad` runs in between, once
    /// the editor shows something. The load activity holds for the whole of it, so the side
    /// menu shows a spinner by its folders until the content is final.
    public func open(afterLocalLoad: () -> Void = {}) async {
        guard let loadActivity else {
            await loadDocument()
            afterLocalLoad()
            await mergeFromBackend()
            return
        }
        await loadActivity.track {
            await loadDocument()
            afterLocalLoad()
            await mergeFromBackend()
        }
    }

    public func loadDocument() async {
        guard !hasLoaded else { return }

        isLoading = true
        defer { isLoading = false }

        do {
            let document = try await repository.document(id: documentId)
            show(document)
            hasLoaded = true
            errorMessage = nil
            lastSyncTimestamp = document.lastSyncedAt ?? 0
            pushedSteps = savedSteps
            if let query = pendingSearchQuery {
                pendingSearchQuery = nil
                showSearch(query: query)
            }
            await reloadTags()
            writingAgent?.documentOpened(id: documentId)
            analytics.capture("document_opened", properties: ["document_id": documentId])
        } catch is CancellationError {
            return
        } catch {
            errorMessage = error.userMessage
        }
    }
}

/// The LaTeX of an equation while the user edits it in the dialog.
public struct EquationEdition: Equatable {
    public let stepId: String
    public var latex: String

    public init(stepId: String, latex: String) {
        self.stepId = stepId
        self.latex = latex
    }
}

/// Claude Code tags the document through its view model, like the tag menu of the editor.
extension NoteEditorViewModel: LiveTagger {
    public var documentTagIds: [String] { tagIds }
}

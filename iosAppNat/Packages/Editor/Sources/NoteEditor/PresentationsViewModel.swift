import Foundation
import Observation
import WrData
import WrModels
import WrNetwork

/// The presentations of a document: the ones made before, and the making of a new one. Who
/// makes and keeps them depends on the AI in use (`PresentationsSource`): the backend with the
/// cloud AI, this device with the local AI. Either way the app only shows what it gets back.
@Observable
public final class PresentationsViewModel {
    public private(set) var presentations: [Presentation] = []
    /// The presentations written as web pages (by the cloud AI or Claude Code) and published,
    /// newest first.
    public private(set) var published: [WebPresentation] = []
    public private(set) var isLoading = false
    public private(set) var isGenerating = false
    public var error: String?
    /// Whether `error` comes from making a presentation (else from loading or deleting them).
    public private(set) var lastActionWasGenerate = false

    public let documentId: String
    @ObservationIgnored private let repository: PresentationsRepository
    @ObservationIgnored private let generator: PresentationGenerating
    /// Runs before asking for a presentation, e.g. to send the pending edits to the backend so
    /// the slides come from the latest text.
    @ObservationIgnored private let beforeGenerate: () async -> Void
    @ObservationIgnored private var generationTask: Task<Presentation?, Never>?
    /// Where Claude Code's pages are published; nil outside an online workspace.
    @ObservationIgnored private let webPresentations: WebPresentationPublishing?
    /// With the cloud AI, "Create new presentation" publishes a web page made by the backend;
    /// nil with the local AI, which makes slides of the app.
    @ObservationIgnored private let webGenerator: WebPresentationGenerating?
    @ObservationIgnored private var webGenerationTask: Task<WebPresentation?, Never>?

    /// Whether a new presentation is a published web page (else slides of the app).
    public var publishesOnWeb: Bool { webGenerator != nil }
    /// The pages unpublished from here: ids are never reused, so a later list leaves them out.
    @ObservationIgnored private var unpublished = Set<String>()

    public init(
        documentId: String,
        repository: PresentationsRepository,
        generator: PresentationGenerating,
        beforeGenerate: @escaping () async -> Void = {},
        webPresentations: WebPresentationPublishing? = nil,
        webGenerator: WebPresentationGenerating? = nil
    ) {
        self.webPresentations = webPresentations
        self.webGenerator = webGenerator
        self.documentId = documentId
        self.repository = repository
        self.generator = generator
        self.beforeGenerate = beforeGenerate
    }

    public func load() async {
        await loadPublished()
        isLoading = true
        defer { isLoading = false }
        do {
            presentations = try await repository.presentations(ofDocument: documentId)
        } catch {
            lastActionWasGenerate = false
            self.error = error.userMessage
        }
    }

    /// Makes a new presentation of the document and returns it; nil when it failed or was
    /// cancelled, with the reason in `error`.
    @discardableResult
    public func generate() async -> Presentation? {
        guard !isGenerating else { return nil }
        isGenerating = true
        lastActionWasGenerate = true
        defer {
            isGenerating = false
            generationTask = nil
        }
        let task = Task { await generatePresentation() }
        generationTask = task
        return await task.value
    }

    private func generatePresentation() async -> Presentation? {
        do {
            await beforeGenerate()
            try Task.checkCancellation()
            let presentation = try await generator.generatePresentation(documentId: documentId)
            await load()
            return presentation
        } catch is CancellationError {
            return nil
        } catch let error as PresentationError {
            self.error = error.message
            return nil
        } catch let error as AiStreamError {
            self.error = error.message
            return nil
        } catch {
            if Task.isCancelled { return nil }
            self.error = error.userMessage
            return nil
        }
    }

    /// Has the cloud AI write a deck of the document as a web page and publish it; the page is
    /// added to `published` (and the documents menu shows its card). Nil when it failed or was
    /// cancelled, with the reason in `error`.
    @discardableResult
    public func generateWebPage() async -> WebPresentation? {
        guard let webGenerator, !isGenerating else { return nil }
        isGenerating = true
        lastActionWasGenerate = true
        defer {
            isGenerating = false
            webGenerationTask = nil
        }
        let task = Task { () -> WebPresentation? in
            do {
                // The backend reads the document it has: the pending edits go first.
                await beforeGenerate()
                try Task.checkCancellation()
                let page = try await webGenerator.generatePresentation(documentId: documentId)
                published.removeAll { $0.id == page.id }
                published.insert(page, at: 0)
                return page
            } catch is CancellationError {
                return nil
            } catch let error as WebPresentationError {
                self.error = error.message
                return nil
            } catch {
                if Task.isCancelled { return nil }
                self.error = error.userMessage
                return nil
            }
        }
        webGenerationTask = task
        return await task.value
    }

    /// Stops the generation in progress. A page the backend already started writing may still be
    /// published: it shows in the documents menu at the next sync.
    public func cancel() {
        generationTask?.cancel()
        webGenerationTask?.cancel()
    }

    /// Quiet on failure: the list of the AI presentations is what the sheet is about.
    private func loadPublished() async {
        guard let webPresentations else { return }
        if let found = try? await webPresentations.presentations(ofDocument: documentId) {
            // A page unpublished while the list was on its way stays out of it.
            published = found.filter { !unpublished.contains($0.id) }
        }
    }

    /// Takes the page down: its link stops working for everyone.
    public func unpublish(_ presentation: WebPresentation) async {
        guard let webPresentations else { return }
        do {
            try await webPresentations.unpublish(id: presentation.id)
            unpublished.insert(presentation.id)
            published.removeAll { $0.id == presentation.id }
        } catch {
            lastActionWasGenerate = false
            self.error = error.localizedDescription
        }
    }

    public func delete(_ presentation: Presentation) async {
        do {
            try await repository.deletePresentation(id: presentation.id)
            presentations.removeAll { $0.id == presentation.id }
        } catch {
            lastActionWasGenerate = false
            self.error = error.userMessage
        }
    }
}

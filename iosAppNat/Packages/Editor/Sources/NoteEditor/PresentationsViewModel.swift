import Foundation
import Observation
import WrData
import WrModels
import WrNetwork

/// The presentation button of the editor: the cloud AI writes a slide deck of the document as a
/// web page and the backend publishes it. The presentation then lives in the documents menu, as a
/// card in the folder of the document; this only shows the one just made.
@Observable
public final class PresentationsViewModel {
    /// The page made last from here, opened in the browser and shown in the sheet with its link.
    public private(set) var created: WebPresentation?
    public private(set) var isGenerating = false
    /// What the backend is doing while it makes the presentation ("Writing the page…"); nil when
    /// nothing is being made.
    public private(set) var stage: String?
    public var error: String?

    public let documentId: String
    @ObservationIgnored private let generator: WebPresentationGenerating
    /// Runs before asking for a presentation: sends the pending edits to the backend, so the
    /// slides come from the latest text.
    @ObservationIgnored private let beforeGenerate: () async -> Void
    @ObservationIgnored private var generationTask: Task<WebPresentation?, Never>?
    /// The backend's job, once it took it, so Cancel stops it there too.
    @ObservationIgnored private var jobId: String?
    /// Cancel was pressed: a job the backend takes afterwards is stopped as soon as it is known.
    @ObservationIgnored private var cancelRequested = false

    public init(
        documentId: String,
        generator: WebPresentationGenerating,
        beforeGenerate: @escaping () async -> Void = {}
    ) {
        self.documentId = documentId
        self.generator = generator
        self.beforeGenerate = beforeGenerate
    }

    /// Has the cloud AI write and publish a presentation of the document. Nil when it failed or
    /// was cancelled, with the reason in `error`.
    @discardableResult
    public func generate() async -> WebPresentation? {
        guard !isGenerating else { return nil }
        isGenerating = true
        error = nil
        stage = WebPresentationJob.stageText(WebPresentationJob.Status.queued)
        jobId = nil
        cancelRequested = false
        // On iOS 26 the system keeps the app running when the person leaves it, and shows the
        // progress; if it stops that, the following stops, not the job: the backend still makes
        // it and its card comes with the documents menu.
        let continued = ContinuedPresentationWork.begin { [weak self] in self?.stopFollowing() }
        var published = false
        defer {
            continued?.finish(success: published)
            isGenerating = false
            stage = nil
            generationTask = nil
        }
        let task = Task { () -> WebPresentation? in
            do {
                await beforeGenerate()
                try Task.checkCancellation()
                let page = try await generator.generatePresentation(
                    documentId: documentId,
                    onStarted: { [weak self] id in self?.started(id) },
                    onStage: { [weak self] status in
                        self?.stage = WebPresentationJob.stageText(status)
                        continued?.update(status)
                    }
                )
                created = page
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
        generationTask = task
        let page = await task.value
        published = page != nil
        return page
    }

    /// Stops the presentation: the backend stops making it too. A page it was already publishing
    /// still ends published: it shows in the documents menu.
    public func cancel() {
        cancelRequested = true
        generationTask?.cancel()
        if let jobId { stopOnBackend(jobId) }
    }

    /// Stops only waiting for it (the system ended the background work): the backend goes on.
    func stopFollowing() {
        generationTask?.cancel()
    }

    private func started(_ id: String) {
        jobId = id
        if cancelRequested { stopOnBackend(id) }
    }

    private func stopOnBackend(_ id: String) {
        let generator = generator
        Task { try? await generator.cancelPresentationJob(id: id) }
    }
}

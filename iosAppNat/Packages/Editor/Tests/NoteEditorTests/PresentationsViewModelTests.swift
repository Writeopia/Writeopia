import Foundation
import Testing
@testable import NoteEditor
import WrData
import WrModels
import WrNetwork
import WrStorage

private let document = WrDocument(id: "d", title: "Sky", workspaceId: "w", content: [
    StoryStep(id: "t", type: .title, text: "Sky", position: Rank.at(0)),
    StoryStep(id: "a", type: .text, text: "Why is it blue?", position: Rank.at(1)),
])

/// The backend's generate route: has the AI write a page and publishes it.
final class FakeWebGenerator: WebPresentationGenerating {
    var error: Error?
    /// The stages the job goes through before it ends.
    var stages: [String] = []
    /// Called after each stage is reported, to look at the view model meanwhile.
    var afterStage: () -> Void = {}
    private(set) var generatedFor: [String] = []

    func generatePresentation(documentId: String, onStage: @escaping (String) -> Void) async throws -> WebPresentation {
        generatedFor.append(documentId)
        for stage in stages {
            onStage(stage)
            afterStage()
        }
        if let error { throw error }
        return WebPresentation(id: "wp2", documentId: documentId, title: "Sky", url: "https://pages.test/wp2", updatedAt: 5)
    }
}

/// A job the backend took that goes on until cancelled; `release` lets the backend answer the
/// start request (the job is told only then).
final class HoldingGenerator: WebPresentationGenerating {
    private(set) var cancelled: [String] = []
    private(set) var started = false
    /// The start request is on its way.
    private(set) var requested = false
    var release = true

    func generatePresentation(documentId: String, onStage: @escaping (String) -> Void) async throws -> WebPresentation {
        try await generatePresentation(documentId: documentId, onStarted: { _ in }, onStage: onStage)
    }

    func generatePresentation(
        documentId: String,
        onStarted: @escaping (String) -> Void,
        onStage: @escaping (String) -> Void
    ) async throws -> WebPresentation {
        requested = true
        // Like the API: the start request isn't cancelled with the caller.
        while !release { try? await Task.sleep(for: .milliseconds(5)) }
        started = true
        onStarted("j9")
        try await Task.sleep(for: .seconds(60))
        throw CancellationError()
    }

    func cancelPresentationJob(id: String) async throws {
        cancelled.append(id)
    }
}

private func eventually(_ condition: () -> Bool) async {
    for _ in 0..<200 where !condition() {
        try? await Task.sleep(for: .milliseconds(10))
    }
}

/// Publishes and generates, like `WebPresentationsAPI` in an online workspace.
final class FakeWebPresentations: WebPresentationPublishing, WebPresentationGenerating {
    let generator = FakeWebGenerator()

    func publish(documentId: String, title: String, html: String, presentationId: String?, folderId: String?) async throws -> WebPresentation {
        WebPresentation(id: presentationId ?? "wp", documentId: documentId, title: title, url: "https://pages.test/wp", updatedAt: 1)
    }

    func presentations(ofDocument documentId: String) async throws -> [WebPresentation] { [] }
    func workspacePresentations() async throws -> [WebPresentation] { [] }
    func update(id: String, folderId: String?, favorite: Bool?) async throws -> WebPresentation { throw APIError.notFound }
    func unpublish(id: String) async throws {}

    func generatePresentation(documentId: String, onStage: @escaping (String) -> Void) async throws -> WebPresentation {
        try await generator.generatePresentation(documentId: documentId, onStage: onStage)
    }
}

@Suite struct PresentationsViewModelTests {
    @Test func theCloudPublishesThePresentationOfTheDocument() async {
        let generator = FakeWebGenerator()
        var flushed = false
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator, beforeGenerate: { flushed = true })

        let page = await viewModel.generate()

        #expect(page?.url == "https://pages.test/wp2")
        #expect(viewModel.created?.id == "wp2")
        #expect(generator.generatedFor == ["d1"])
        #expect(flushed, "the pending edits go to the backend first")
        #expect(!viewModel.isGenerating)
        #expect(viewModel.error == nil)
    }

    @Test func theSheetShowsWhatTheBackendIsDoing() async {
        let generator = FakeWebGenerator()
        generator.stages = ["queued", "planning", "writing", "checking", "fixing", "publishing", "thinking"]
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)
        var shown: [String?] = []
        generator.afterStage = { shown.append(viewModel.stage) }

        #expect(viewModel.stage == nil)
        await viewModel.generate()

        #expect(shown == [
            "Starting…", "Planning the presentation…", "Writing the page…", "Checking how it looks…",
            "Fixing what didn't look right…", "Publishing…", "Working…",
        ])
        #expect(viewModel.stage == nil, "no stage once it is made")
    }

    @Test func aFailureShowsTheReason() async {
        let generator = FakeWebGenerator()
        generator.error = WebPresentationError("The document was not found on the server. Sync it and try again.")
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)

        #expect(await viewModel.generate() == nil)
        #expect(viewModel.error == "The document was not found on the server. Sync it and try again.")
        #expect(viewModel.created == nil)
        #expect(!viewModel.isGenerating)
    }

    @Test func cancelStopsTheJobOnTheBackend() async {
        let generator = HoldingGenerator()
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)
        let run = Task { await viewModel.generate() }
        await eventually { generator.started }

        viewModel.cancel()

        #expect(await run.value == nil)
        await eventually { !generator.cancelled.isEmpty }
        #expect(generator.cancelled == ["j9"])
        #expect(viewModel.error == nil)
    }

    @Test func aCancelBeforeTheBackendAnsweredStopsTheJobItTook() async {
        let generator = HoldingGenerator()
        generator.release = false
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)
        let run = Task { await viewModel.generate() }
        await eventually { generator.requested }

        viewModel.cancel()
        generator.release = true

        #expect(await run.value == nil)
        await eventually { !generator.cancelled.isEmpty }
        #expect(generator.cancelled == ["j9"])
    }

    @Test func theSystemEndingTheBackgroundWorkOnlyStopsFollowing() async {
        let generator = HoldingGenerator()
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)
        let run = Task { await viewModel.generate() }
        await eventually { generator.started }

        viewModel.stopFollowing()

        #expect(await run.value == nil)
        try? await Task.sleep(for: .milliseconds(100))
        #expect(generator.cancelled.isEmpty, "the backend goes on making it")
    }

    @Test func aNewAttemptClearsTheLastError() async {
        let generator = FakeWebGenerator()
        generator.error = WebPresentationError("The cloud AI is not available right now.")
        let viewModel = PresentationsViewModel(documentId: "d1", generator: generator)
        await viewModel.generate()

        generator.error = nil
        await viewModel.generate()

        #expect(viewModel.error == nil)
        #expect(viewModel.created?.id == "wp2")
    }
}

@Suite struct EditorPresentationsTests {
    @Test func theEditorOffersPresentationsInAnOnlineWorkspace() {
        let online = NoteEditorViewModel(
            documentId: "d",
            repository: OneDocumentRepository(document),
            isPremium: true,
            webPresentations: FakeWebPresentations()
        )
        #expect(online.showsPresentations)
        #expect(online.presentations?.documentId == "d")
        #expect(!online.presentationsNeedPremium)

        let free = NoteEditorViewModel(documentId: "d", repository: OneDocumentRepository(document), webPresentations: FakeWebPresentations())
        #expect(free.showsPresentations)
        #expect(free.presentationsNeedPremium)

        // The private space has nowhere to publish: no button, whatever the AI.
        let offline = NoteEditorViewModel(documentId: "d", repository: OneDocumentRepository(document), aiClient: FakeAi())
        #expect(!offline.showsPresentations)
        #expect(!offline.presentationsNeedPremium)
    }
}

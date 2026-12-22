import Foundation
import Testing
import WrData
import WrModels
@testable import DocumentsFeature

/// Answers like the backend: the texts of the presentation, or nothing (not editable), and keeps
/// what was sent.
final class FakePresentationEditing: WebPresentationEditing {
    var content: WebPresentationContent?
    var readError: Error?
    var updateError: Error?
    var slidesError: Error?
    /// The texts once the AI changed the slides.
    var contentAfterSlides: WebPresentationContent?
    private(set) var sent: [WebPresentationContent] = []
    /// What was asked of the AI, in the order sent, and what was sent before it.
    private(set) var calls: [String] = []

    init(content: WebPresentationContent?) { self.content = content }

    func content(id: String) async throws -> WebPresentationContent? {
        if let readError { throw readError }
        return content
    }

    /// The lists of slides sent with `editSlides`.
    private(set) var sentSlides: [[EditedSlide]] = []
    /// Awaited before `editSlides` answers, to look at the app while the AI works.
    var beforeSlidesAnswer: (() async -> Void)?

    func editSlides(
        id: String,
        slides: [EditedSlide],
        onStage: @escaping (String) -> Void
    ) async throws -> WebPresentation {
        calls.append("slides")
        sentSlides.append(slides)
        await beforeSlidesAnswer?()
        if let slidesError { throw slidesError }
        onStage(WebPresentationJob.Status.checking)
        if let contentAfterSlides { content = contentAfterSlides }
        return WebPresentation(id: id, documentId: "d1", title: "Sky", url: "https://pages.test/\(id)?v=3", updatedAt: 10)
    }

    func updateContent(id: String, content: WebPresentationContent) async throws -> WebPresentation {
        calls.append("texts")
        sent.append(content)
        if let updateError { throw updateError }
        return WebPresentation(id: id, documentId: "d1", title: "Sky", url: "https://pages.test/\(id)?v=2", updatedAt: 9)
    }
}

@Suite struct PresentationEditTests {
    private let presentation = WebPresentation(id: "p1", documentId: "d1", title: "Sky", url: "https://pages.test/p1", updatedAt: 1)
    private let content = WebPresentationContent(slides: [
        WebPresentationSlide(id: "s1", fields: [
            WebPresentationField(key: "title", text: "Create your fight club!"),
            WebPresentationField(key: "point1", text: "Every Friday at 15:00!"),
        ]),
        WebPresentationSlide(id: "s2", fields: [WebPresentationField(key: "title", text: "Rules")]),
    ])

    @Test func loadsTheTextsAndUpdatesOnlyWhenChanged() async {
        let api = FakePresentationEditing(content: content)
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: AiTasks())

        await viewModel.load()
        #expect(viewModel.phase == .editing)
        #expect(viewModel.slides.count == 2)
        #expect(!viewModel.canUpdate)
        #expect(await viewModel.update() == false)
        #expect(api.sent.isEmpty)

        viewModel.slides[0].fields[0].text = "Start your club"
        #expect(viewModel.canUpdate)
        #expect(await viewModel.update())

        #expect(api.sent.single?.slides[0].fields[0].text == "Start your club")
        #expect(api.sent.single?.slides[1] == content.slides[1])
        #expect(viewModel.updated?.updatedAt == 9)
        #expect(viewModel.url?.absoluteString == "https://pages.test/p1?v=2")
        // What was sent is now the reference: nothing left to update.
        #expect(!viewModel.hasChanges)
        #expect(!viewModel.canUpdate)
    }

    @Test func aPageWithoutContentIsNotEditable() async {
        let viewModel = PresentationEditViewModel(presentation: presentation, api: FakePresentationEditing(content: nil), aiTasks: AiTasks())

        await viewModel.load()

        #expect(viewModel.phase == .notEditable)
        #expect(!viewModel.canUpdate)
    }

    @Test func aFailedReadCanBeTriedAgain() async {
        let api = FakePresentationEditing(content: content)
        api.readError = WebPresentationError("The presentation was not found. It may have been unpublished.")
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: AiTasks())

        await viewModel.load()
        #expect(viewModel.phase == .failed)
        #expect(viewModel.error == "The presentation was not found. It may have been unpublished.")

        api.readError = nil
        await viewModel.load()
        #expect(viewModel.phase == .editing)
        #expect(viewModel.error == nil)
    }

    @Test func aFailedUpdateKeepsTheEditsAndShowsTheReason() async {
        let api = FakePresentationEditing(content: content)
        api.updateError = WebPresentationError("A text is longer than 2000 characters.")
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: AiTasks())
        await viewModel.load()
        viewModel.slides[1].fields[0].text = "New rules"

        #expect(await viewModel.update() == false)

        #expect(viewModel.error == "A text is longer than 2000 characters.")
        #expect(viewModel.hasChanges)
        #expect(viewModel.canUpdate)
        #expect(viewModel.updated == nil)
    }

    @Test func slidesAddedAndRemovedAreSentWithUpdateAsAnAiTaskWithoutBlocking() async {
        let api = FakePresentationEditing(content: content)
        api.contentAfterSlides = WebPresentationContent(slides: [
            WebPresentationSlide(id: "s3", fields: [WebPresentationField(key: "title", text: "Who comes")]),
            WebPresentationSlide(id: "s1", fields: [
                WebPresentationField(key: "title", text: "Start a book club"),
                WebPresentationField(key: "point1", text: "Every Friday at 15:00!"),
            ]),
        ])
        let (gate, release) = AsyncStream<Void>.makeStream()
        api.beforeSlidesAnswer = { for await _ in gate { break } }
        let tasks = AiTasks()
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: tasks)
        await viewModel.load()
        viewModel.slides[0].fields[0].text = "Start a book club"

        viewModel.askAddSlide(after: -1)
        #expect(viewModel.addingAfter == -1)
        viewModel.addSlide(instruction: "  who comes, as a big list ")
        viewModel.removeSlide(2)

        // Nothing sent yet: the new slide waits in the list, the removed one is gone from it.
        #expect(api.calls.isEmpty)
        #expect(viewModel.slides.map(\.isNew) == [true, false])
        #expect(viewModel.slides[0].instruction == "who comes, as a big list")
        #expect(viewModel.changesSlides)
        #expect(viewModel.showsBackgroundHint)

        #expect(await viewModel.update())

        // The sheet closes at once; the change is an AI task.
        #expect(viewModel.sentInBackground)
        #expect(viewModel.progress == nil)
        // A second press before the sheet closes doesn't start the change again.
        #expect(!viewModel.canUpdate)
        #expect(await viewModel.update() == false)
        let task = try? #require(tasks.tasks.first)
        #expect(tasks.tasks.count == 1)
        #expect(task?.description.hasPrefix("Changing the slides of Sky") == true)
        #expect(task?.id.hasPrefix("presentation-slides-p1-") == true)

        // Opened again while the AI works: nothing to edit until it is done, then the new slides.
        let reopened = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: tasks)
        let loading = Task { await reopened.load() }
        while api.sentSlides.isEmpty { await Task.yield() }
        #expect(reopened.phase == .aiWorking)
        release.yield()
        await loading.value

        #expect(api.sentSlides.single == [
            .new(instruction: "who comes, as a big list"),
            .kept(WebPresentationSlide(id: "s1", fields: [
                WebPresentationField(key: "title", text: "Start a book club"),
                WebPresentationField(key: "point1", text: "Every Friday at 15:00!"),
            ])),
        ])
        #expect(reopened.phase == .editing)
        #expect(reopened.slides.map(\.id) == ["s3", "s1"])
        #expect(tasks.tasks.first?.status == .completed)
        #expect(tasks.tasks.first?.description == "Changing the slides of Sky")
    }

    @Test func aRefusedChangeFailsItsAiTaskWithTheReasonAndTheLastSlideStays() async {
        let api = FakePresentationEditing(content: content)
        api.slidesError = WebPresentationError("The slides of this presentation are being changed. Wait until that is done.")
        let tasks = AiTasks()
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: tasks)
        await viewModel.load()

        viewModel.removeSlide(1)
        viewModel.removeSlide(0)
        #expect(viewModel.slides.map(\.id) == ["s1"])
        #expect(!viewModel.canRemoveSlides)

        #expect(await viewModel.update())
        await tasks.waitUntilDone(prefix: "presentation-slides-p1-")

        #expect(api.sentSlides.single == [.kept(content.slides[0])])
        #expect(tasks.tasks.first?.status == .failed)
        #expect(tasks.tasks.first?.errorMessage == "The slides of this presentation are being changed. Wait until that is done.")
    }

    @Test func onlyTextsChangedAreSentWithoutTheAI() async {
        let api = FakePresentationEditing(content: content)
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: AiTasks())
        await viewModel.load()
        viewModel.slides[1].fields[0].text = "New rules"

        #expect(!viewModel.changesSlides)
        #expect(await viewModel.update())

        #expect(api.calls == ["texts"])
        #expect(api.sentSlides.isEmpty)
    }

    @Test func anUnknownErrorReadsLikeTheComposeApp() async {
        let api = FakePresentationEditing(content: content)
        api.updateError = URLError(.unknown)
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api, aiTasks: AiTasks())
        await viewModel.load()
        viewModel.slides[0].fields[1].text = "Saturdays"

        await viewModel.update()

        #expect(viewModel.error == "The presentation could not be updated. Please try again.")
    }
}

private extension Array {
    var single: Element? { count == 1 ? first : nil }
}

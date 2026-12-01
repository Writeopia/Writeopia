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

    func editSlides(
        id: String,
        action: SlideEditAction,
        slideId: String?,
        instruction: String?,
        onStage: @escaping (String) -> Void
    ) async throws -> WebPresentation {
        calls.append("\(action.rawValue) \(slideId ?? "-") \(instruction ?? "-")")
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
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)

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
        let viewModel = PresentationEditViewModel(presentation: presentation, api: FakePresentationEditing(content: nil))

        await viewModel.load()

        #expect(viewModel.phase == .notEditable)
        #expect(!viewModel.canUpdate)
    }

    @Test func aFailedReadCanBeTriedAgain() async {
        let api = FakePresentationEditing(content: content)
        api.readError = WebPresentationError("The presentation was not found. It may have been unpublished.")
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)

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
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)
        await viewModel.load()
        viewModel.slides[1].fields[0].text = "New rules"

        #expect(await viewModel.update() == false)

        #expect(viewModel.error == "A text is longer than 2000 characters.")
        #expect(viewModel.hasChanges)
        #expect(viewModel.canUpdate)
        #expect(viewModel.updated == nil)
    }

    @Test func aSlideIsAddedAfterTheTypedTextsAreSentAndTheNewTextsAreRead() async {
        let api = FakePresentationEditing(content: content)
        var after = content
        after.slides.insert(WebPresentationSlide(id: "s3", fields: [WebPresentationField(key: "title", text: "Who comes")]), at: 1)
        after.slides[0].fields[0].text = "Start a book club"
        api.contentAfterSlides = after
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)
        await viewModel.load()
        viewModel.slides[0].fields[0].text = "Start a book club"

        viewModel.askAddSlide(after: 0)
        #expect(viewModel.addingAfter == 0)
        await viewModel.addSlide(instruction: "  who comes ")

        #expect(api.calls == ["texts", "add s1 who comes"])
        #expect(api.sent.single?.slides[0].fields[0].text == "Start a book club")
        #expect(viewModel.slides.map(\.id) == ["s1", "s3", "s2"])
        #expect(!viewModel.hasChanges)
        #expect(viewModel.slideChange == nil)
        #expect(viewModel.addingAfter == nil)
        #expect(viewModel.updated?.updatedAt == 10)
        #expect(viewModel.error == nil)
    }

    @Test func aSlideIsRemovedAfterAConfirmationAndARefusalIsShown() async {
        let api = FakePresentationEditing(content: content)
        api.slidesError = WebPresentationError("The slides of this presentation are being changed. Wait until that is done.")
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)
        await viewModel.load()

        viewModel.askRemoveSlide(1)
        #expect(viewModel.removing == 1)
        await viewModel.removeSlide()

        #expect(api.calls == ["remove s2 -"])
        #expect(viewModel.error == "The slides of this presentation are being changed. Wait until that is done.")
        #expect(viewModel.removing == nil)
        #expect(viewModel.slideChange == nil)
        #expect(viewModel.slides == content.slides)
    }

    @Test func theLastSlideCantBeRemoved() async {
        let single = WebPresentationContent(slides: [content.slides[0]])
        let viewModel = PresentationEditViewModel(presentation: presentation, api: FakePresentationEditing(content: single))
        await viewModel.load()

        viewModel.askRemoveSlide(0)

        #expect(viewModel.removing == nil)
        #expect(!viewModel.canRemoveSlides)
    }

    @Test func anUnknownErrorReadsLikeTheComposeApp() async {
        let api = FakePresentationEditing(content: content)
        api.updateError = URLError(.unknown)
        let viewModel = PresentationEditViewModel(presentation: presentation, api: api)
        await viewModel.load()
        viewModel.slides[0].fields[1].text = "Saturdays"

        await viewModel.update()

        #expect(viewModel.error == "The presentation could not be updated. Please try again.")
    }
}

private extension Array {
    var single: Element? { count == 1 ? first : nil }
}

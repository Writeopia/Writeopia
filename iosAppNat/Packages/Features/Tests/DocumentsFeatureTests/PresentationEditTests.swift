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
    private(set) var sent: [WebPresentationContent] = []

    init(content: WebPresentationContent?) { self.content = content }

    func content(id: String) async throws -> WebPresentationContent? {
        if let readError { throw readError }
        return content
    }

    func updateContent(id: String, content: WebPresentationContent) async throws -> WebPresentation {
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

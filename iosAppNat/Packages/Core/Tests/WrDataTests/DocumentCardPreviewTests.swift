import Foundation
import Testing
import WrModels

/// The same cases as `DocumentCardPreviewTest.kt`: both apps show the same lines on a card.
struct DocumentCardPreviewTests {
    @Test func itTakesTheFirstTwoLinesOfTextAfterTheTitle() {
        let document = WrDocument(id: "d", title: "Trip", workspaceId: "w", content: [
            StoryStep(type: .title, text: "Trip", position: Rank.at(0), decoration: Decoration(backgroundColor: 42)),
            StoryStep(type: .text, text: "", position: Rank.at(1)),
            StoryStep(type: .image, url: "https://image", position: Rank.at(2)),
            StoryStep(type: .text, text: "  Pack the bags  ", position: Rank.at(3)),
            StoryStep(type: .checkItem, text: "Passport\nTickets", position: Rank.at(4)),
            StoryStep(type: .text, text: "Not shown", position: Rank.at(5)),
        ])

        let preview = document.cardPreview()

        #expect(preview.title == "Trip")
        #expect(preview.lines == ["Pack the bags", "Passport"])
        #expect(preview.headerColor == 42)
    }

    @Test func withoutADocumentTitleTheTitleStepIsUsed() {
        let document = WrDocument(id: "d", title: "", workspaceId: "w", content: [
            StoryStep(type: .title, text: "From the step", position: Rank.at(0)),
        ])

        #expect(document.cardPreview().title == "From the step")
        #expect(document.cardPreview().lines.isEmpty)
    }

    @Test func aHeaderPictureLeavesTheColorOut() {
        let document = WrDocument(id: "d", title: "T", workspaceId: "w", content: [
            StoryStep(
                type: .title,
                text: "T",
                url: "https://cdn/header.png",
                position: Rank.at(0),
                decoration: Decoration(backgroundColor: 42)
            ),
        ])

        #expect(document.cardPreview().headerColor == nil)
        #expect(document.cardPreview().headerImageURL == URL(string: "https://cdn/header.png"))
    }

    @Test func stepsAreReadInTheOrderOfTheirPositions() {
        let document = WrDocument(id: "d", title: "T", workspaceId: "w", content: [
            StoryStep(type: .text, text: "second", position: Rank.at(2)),
            StoryStep(type: .text, text: "first", position: Rank.at(1)),
        ])

        #expect(document.cardPreview().lines == ["first", "second"])
    }
}

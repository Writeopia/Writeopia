import Foundation
import Testing
import WrModels
import WrNetwork
import WrStorage
@testable import WrData

private let contentJSON =
    #"{"slides":[{"id":"s1","fields":[{"key":"title","text":"Create your fight club!"},{"key":"point1","text":"Every Friday at 15:00!"}]},{"id":"s2","fields":[{"key":"title","text":"Rules"}]}]}"#

private let presentationJSON =
    #"{"id":"p1","documentId":"d1","folderId":"f1","title":"Sky","url":"https://pages.test/p1","sizeBytes":1,"createdAt":1,"updatedAt":3}"#

@Suite struct WebPresentationContentTests {
    private func api(_ transport: ScriptedTransport) -> WebPresentationsAPI {
        let client = APIClient(transport: transport, tokenStore: InMemoryTokenStore(accessToken: "a"), baseURL: URL(string: "https://x.io")!)
        return WebPresentationsAPI(client: client, workspaceId: "w1")
    }

    @Test func theContentDecodesInOrder() throws {
        let content = try JSONDecoder().decode(WebPresentationContent.self, from: Data(contentJSON.utf8))

        #expect(content.slides.map(\.id) == ["s1", "s2"])
        #expect(content.slides[0].fields.map(\.key) == ["title", "point1"])
        #expect(content.slides[0].fields[1].text == "Every Friday at 15:00!")
    }

    @Test func fieldsHaveReadableLabels() {
        #expect(WebPresentationField(key: "title", text: "").label == "Title")
        #expect(WebPresentationField(key: "point1", text: "").label == "Point 1")
        #expect(WebPresentationField(key: "sub_title", text: "").label == "Sub title")
        #expect(WebPresentationField(key: "callToAction", text: "").label == "Call to action")
    }

    @Test func readsTheTextsOfAnEditablePresentation() async throws {
        let transport = ScriptedTransport([.json(200, #"{"editable":true,"content":\#(contentJSON)}"#)])

        let content = try await api(transport).content(id: "p1")

        #expect(content?.slides.count == 2)
        #expect(transport.requests.first?.url?.path == "/api/docs/workspace/w1/web-presentation/p1/content")
        #expect(transport.requests.first?.httpMethod == "GET")
    }

    @Test func aPageWithoutContentIsNotEditable() async throws {
        let transport = ScriptedTransport([.json(200, #"{"editable":false}"#)])

        #expect(try await api(transport).content(id: "p1") == nil)
    }

    @Test func aPresentationGoneIsSaidSo() async {
        let transport = ScriptedTransport([.json(404, "")])

        await #expect(throws: WebPresentationError("The presentation was not found. It may have been unpublished.")) {
            try await api(transport).content(id: "p1")
        }
    }

    @Test func updatesTheTextsAndAnswersThePresentation() async throws {
        let transport = ScriptedTransport([.json(200, #"{"editable":true,"content":\#(contentJSON),"presentation":\#(presentationJSON)}"#)])
        var content = try JSONDecoder().decode(WebPresentationContent.self, from: Data(contentJSON.utf8))
        content.slides[0].fields[0].text = "Start your club"

        let presentation = try await api(transport).updateContent(id: "p1", content: content)

        #expect(presentation.updatedAt == 3)
        let request = try #require(transport.requests.first)
        #expect(request.httpMethod == "PUT")
        let body = try JSONDecoder().decode([String: WebPresentationContent].self, from: try #require(request.httpBody))
        #expect(body["content"]?.slides[0].fields[0].text == "Start your club")
    }

    @Test func theBackendsReasonIsShownAsIs() async {
        let transport = ScriptedTransport([.json(400, #"{"error":"The slides of the presentation changed."}"#)])

        await #expect(throws: WebPresentationError("The slides of the presentation changed.")) {
            try await api(transport).updateContent(id: "p1", content: WebPresentationContent(slides: []))
        }
    }
}

import Foundation
import Testing
import WrModels
import WrNetwork
import WrStorage
@testable import WrData

/// Answers the requests in order: a status and a JSON body, or an error the network threw.
final class ScriptedTransport: HTTPTransport {
    enum Answer {
        case json(Int, String)
        case failure(Error)
    }

    var answers: [Answer]
    private(set) var requests: [URLRequest] = []

    init(_ answers: [Answer]) { self.answers = answers }

    func data(for request: URLRequest) async throws -> (Data, URLResponse) {
        requests.append(request)
        guard !answers.isEmpty else { throw URLError(.badServerResponse) }
        switch answers.removeFirst() {
        case .json(let status, let body):
            return (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
        case .failure(let error):
            throw error
        }
    }
}

/// A clock that only moves when the API waits, so the tests don't wait.
final class FakeClock {
    var time = Date(timeIntervalSince1970: 0)
    private(set) var waits = 0

    func sleep(_ duration: Duration) async throws {
        waits += 1
        time += TimeInterval(duration.components.seconds)
    }
}

private func job(_ status: String, presentation: Bool = false, error: String? = nil) -> String {
    let page = presentation
        ? #","presentation":{"id":"p1","documentId":"d1","folderId":"f1","title":"Sky","url":"https://pages.test/p1","sizeBytes":1,"createdAt":1,"updatedAt":2}"#
        : ""
    let failure = error.map { #","error":"\#($0)""# } ?? ""
    return #"{"id":"j1","documentId":"d1","status":"\#(status)"\#(page)\#(failure)}"#
}

@Suite struct WebPresentationJobTests {
    private func api(_ transport: ScriptedTransport, clock: FakeClock = FakeClock()) -> WebPresentationsAPI {
        let client = APIClient(transport: transport, tokenStore: InMemoryTokenStore(accessToken: "a"), baseURL: URL(string: "https://x.io")!)
        return WebPresentationsAPI(client: client, workspaceId: "w1", sleep: { try await clock.sleep($0) }, now: { clock.time })
    }

    @Test func aJobDecodesFromTheBackend() throws {
        let decoded = try JSONDecoder().decode(WebPresentationJob.self, from: Data(job("done", presentation: true).utf8))

        #expect(decoded.id == "j1")
        #expect(decoded.isFinal)
        #expect(decoded.presentation?.url == "https://pages.test/p1")
        #expect(try !JSONDecoder().decode(WebPresentationJob.self, from: Data(job("thinking").utf8)).isFinal)
    }

    @Test func startsTheJobAndReadsItUntilThePageIsPublished() async throws {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .json(200, job("planning")),
            .json(200, job("writing")),
            .json(200, job("writing")),
            .json(200, job("done", presentation: true)),
        ])
        let clock = FakeClock()
        var stages: [String] = []

        let page = try await api(transport, clock: clock).generatePresentation(documentId: "d1") { stages.append($0) }

        #expect(page.url == "https://pages.test/p1")
        #expect(stages == ["queued", "planning", "writing", "done"], "each stage once")
        #expect(transport.requests.map { "\($0.httpMethod!) \($0.url!.path())" } == [
            "POST /api/docs/workspace/w1/document/d1/web-presentations/generate",
            "GET /api/docs/workspace/w1/web-presentation-job/j1",
            "GET /api/docs/workspace/w1/web-presentation-job/j1",
            "GET /api/docs/workspace/w1/web-presentation-job/j1",
            "GET /api/docs/workspace/w1/web-presentation-job/j1",
        ])
        #expect(clock.waits == 4)
    }

    @Test func cancellingAJobAsksTheBackendToStopIt() async throws {
        let transport = ScriptedTransport([
            .json(200, job("failed", error: "The presentation was cancelled.")),
        ])

        try await api(transport).cancelPresentationJob(id: "j1")

        #expect(transport.requests.map { "\($0.httpMethod!) \($0.url!.path())" } == [
            "POST /api/docs/workspace/w1/web-presentation-job/j1/cancel",
        ])
    }

    @Test func theJobIsToldOnceTheBackendTookIt() async throws {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .json(200, job("done", presentation: true)),
        ])
        var started: [String] = []

        _ = try await api(transport).generatePresentation(documentId: "d1", onStarted: { started.append($0) }, onStage: { _ in })

        #expect(started == ["j1"])
    }

    @Test func aFailedJobGivesItsReason() async {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .json(200, job("failed", error: "The AI could not make a page that works. Please try again.")),
        ])

        await #expect(throws: WebPresentationError("The AI could not make a page that works. Please try again.")) {
            try await api(transport).generatePresentation(documentId: "d1")
        }
    }

    @Test func aJobTheBackendDoesNotKnowIsAnError() async {
        let transport = ScriptedTransport([.json(202, job("queued")), .json(404, "")])

        await #expect(throws: WebPresentationError("The presentation could not be found. Please try again.")) {
            try await api(transport).generatePresentation(documentId: "d1")
        }
    }

    @Test func aReadThatFailsOnceIsTriedAgain() async throws {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .failure(URLError(.notConnectedToInternet)),
            .json(503, ""),
            .json(200, job("done", presentation: true)),
        ])

        let page = try await api(transport).generatePresentation(documentId: "d1")

        #expect(page.id == "p1")
    }

    @Test func threeReadsThatFailInARowStopIt() async {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .json(500, ""),
            .json(502, ""),
            .json(503, ""),
            .json(200, job("done", presentation: true)),
        ])

        // The same text as the Compose apps.
        await #expect(throws: WebPresentationError("The connection was lost. Please try again.")) {
            try await api(transport).generatePresentation(documentId: "d1")
        }
        #expect(transport.requests.count == 4)
    }

    @Test func aJobThatTakesTooLongIsLeftToTheBackend() async {
        // Never ends: the backend keeps answering "writing".
        let transport = ScriptedTransport([.json(202, job("queued"))] + Array(repeating: .json(200, job("writing")), count: 400))

        await #expect(throws: WebPresentationError("The presentation is taking too long. It will show in the documents menu if it finishes.")) {
            try await api(transport).generatePresentation(documentId: "d1")
        }
        // Every 2 s for 6 minutes.
        #expect(transport.requests.count == 1 + 180)
    }

    @Test func theStartKeepsTheErrorsOfTheBackend() async {
        let transport = ScriptedTransport([.json(404, "")])

        await #expect(throws: WebPresentationError("The document was not found on the server. Sync it and try again.")) {
            try await api(transport).generatePresentation(documentId: "d1")
        }
    }

    @Test func theStagesReadLikeTheComposeApp() {
        #expect(WebPresentationJob.stageText("queued") == "Starting…")
        #expect(WebPresentationJob.stageText("planning") == "Planning the presentation…")
        #expect(WebPresentationJob.stageText("writing") == "Writing the page…")
        #expect(WebPresentationJob.stageText("checking") == "Checking how it looks…")
        #expect(WebPresentationJob.stageText("fixing") == "Fixing what didn't look right…")
        #expect(WebPresentationJob.stageText("publishing") == "Publishing…")
        #expect(WebPresentationJob.stageText("something new") == "Working…")
    }
}

/// "Update" with slides added or removed: the same job, started at the slides path with the whole list.
@Suite struct WebPresentationSlidesTests {
    private func api(_ transport: ScriptedTransport) -> WebPresentationsAPI {
        let clock = FakeClock()
        let client = APIClient(transport: transport, tokenStore: InMemoryTokenStore(accessToken: "a"), baseURL: URL(string: "https://x.io")!)
        return WebPresentationsAPI(client: client, workspaceId: "w1", sleep: { try await clock.sleep($0) }, now: { clock.time })
    }

    private let kept = EditedSlide.kept(WebPresentationSlide(id: "s1", fields: [WebPresentationField(key: "title", text: "Book club")]))

    @Test func sendsTheWholeListAndFollowsTheJob() async throws {
        let transport = ScriptedTransport([
            .json(202, job("queued")),
            .json(200, job("checking")),
            .json(200, job("done", presentation: true)),
        ])
        var stages: [String] = []

        let page = try await api(transport).editSlides(id: "p1", slides: [.new(instruction: "who comes"), kept]) { stages.append($0) }

        #expect(page.id == "p1")
        #expect(stages == ["queued", "checking", "done"])
        let start = transport.requests[0]
        #expect(start.httpMethod == "POST")
        #expect(start.url?.path() == "/api/docs/workspace/w1/web-presentation/p1/slides")
        // Like the Compose app: a new slide is only its instruction, a kept one its id and texts.
        let body = try JSONSerialization.jsonObject(with: start.httpBody ?? Data()) as? [String: Any]
        let slides = try #require(body?["slides"] as? [[String: Any]])
        #expect(slides.count == 2)
        #expect(slides[0].keys.sorted() == ["instruction"])
        #expect(slides[0]["instruction"] as? String == "who comes")
        #expect(slides[1].keys.sorted() == ["fields", "id"])
        #expect(slides[1]["id"] as? String == "s1")
        let fields = try #require(slides[1]["fields"] as? [[String: String]])
        #expect(fields == [["key": "title", "text": "Book club"]])
    }

    @Test func theRefusalsReadLikeTheComposeApp() async {
        func refusal(_ status: Int, _ body: String = "{}") async -> String? {
            do {
                _ = try await api(ScriptedTransport([.json(status, body)])).editSlides(
                    id: "p1", slides: [kept], onStage: { _ in }
                )
                return nil
            } catch {
                return error.localizedDescription
            }
        }

        #expect(await refusal(409, #"{"error":"The slides of this presentation are being changed. Wait until that is done."}"#)
            == "The slides of this presentation are being changed. Wait until that is done.")
        #expect(await refusal(400, #"{"error":"A presentation needs at least one slide."}"#) == "A presentation needs at least one slide.")
        #expect(await refusal(429) == "You reached today's limit of slide changes. Try again tomorrow.")
        #expect(await refusal(503) == "The cloud AI is not available right now.")
        #expect(await refusal(404) == "The presentation was not found. It may have been unpublished.")
    }

    @Test func aFailedJobSaysWhy() async {
        let transport = ScriptedTransport([.json(202, job("failed", error: "The AI could not remove the slide. Please try again."))])

        await #expect(throws: WebPresentationError.self) {
            _ = try await api(transport).editSlides(id: "p1", slides: [kept], onStage: { _ in })
        }
    }
}

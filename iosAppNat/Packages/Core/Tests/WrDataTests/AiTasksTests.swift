import Testing
@testable import WrData

@Suite struct AiTasksTests {
    @Test func tasksRunOneAtATimeAndEndWithTheirState() async {
        let tasks = AiTasks(autoRemoveDelay: .seconds(60))
        var order: [String] = []
        let (gate, release) = AsyncStream<Void>.makeStream()

        tasks.enqueue(id: "a-1", description: "First") {
            order.append("a start")
            for await _ in gate { break }
            order.append("a end")
            return nil
        }
        tasks.enqueue(id: "b-1", description: "Second") {
            order.append("b")
            return "It failed"
        }
        while tasks.tasks.first?.status != .running { await Task.yield() }

        #expect(tasks.activeCount == 2)
        #expect(tasks.tasks.last?.status == .queued)
        #expect(tasks.isActive(prefix: "a-"))
        release.yield()
        await tasks.waitUntilDone(prefix: "b-")

        #expect(order == ["a start", "a end", "b"])
        #expect(tasks.tasks.map(\.status) == [.completed, .failed])
        #expect(tasks.tasks.last?.errorMessage == "It failed")
        #expect(!tasks.isActive(prefix: "a-"))

        tasks.clearFinished()
        #expect(tasks.tasks.isEmpty)
    }

    @Test func aCancelledTaskStaysCancelledAndTheDescriptionCanChange() async {
        let tasks = AiTasks(autoRemoveDelay: .seconds(60))
        let (gate, release) = AsyncStream<Void>.makeStream()
        tasks.enqueue(id: "a", description: "Working") {
            for await _ in gate { break }
            return nil
        }
        while tasks.tasks.first?.status != .running { await Task.yield() }
        tasks.updateDescription("a", "Working: step 2")
        #expect(tasks.tasks.first?.description == "Working: step 2")

        tasks.cancel("a")
        release.yield()
        await tasks.waitUntilDone(prefix: "a")
        #expect(tasks.tasks.first?.status == .cancelled)
    }

    @Test func finishedTasksLeaveTheListAfterAWhile() async {
        let tasks = AiTasks(autoRemoveDelay: .milliseconds(10))
        tasks.enqueue(id: "a", description: "Quick") { nil }
        await tasks.waitUntilDone(prefix: "a")
        try? await Task.sleep(for: .milliseconds(300))
        #expect(tasks.tasks.isEmpty)
    }

    @Test func cancellingAllStopsTheTasksAndEmptiesTheList() async {
        let tasks = AiTasks(autoRemoveDelay: .seconds(60))
        let (gate, release) = AsyncStream<Void>.makeStream()
        var ranSecond = false
        tasks.enqueue(id: "a", description: "Running") {
            for await _ in gate { break }
            return nil
        }
        tasks.enqueue(id: "b", description: "Queued") {
            ranSecond = true
            return nil
        }
        while tasks.tasks.first?.status != .running { await Task.yield() }

        tasks.cancelAll()
        #expect(tasks.tasks.isEmpty)
        release.yield()
        try? await Task.sleep(for: .milliseconds(100))
        #expect(tasks.tasks.isEmpty)
        #expect(!ranSecond)
    }
}

import Foundation
import Observation

/// The AI work that runs in the background while the person goes on (a presentation's slides
/// being changed…), shown by the AI tasks indicator of the documents menu. Tasks run one at a
/// time, in the order they came, and a finished one leaves the list after `autoRemoveDelay`.
/// Counterpart of `AiTaskManager` of the Compose app.
@MainActor
@Observable
public final class AiTasks {
    public enum Status: Equatable, Sendable {
        case queued, running, completed, failed, cancelled

        public var isActive: Bool { self == .queued || self == .running }
    }

    public struct Item: Identifiable, Equatable, Sendable {
        public let id: String
        public var description: String
        public var status: Status
        /// Why it failed, for the person.
        public var errorMessage: String?
    }

    /// What a task's work answers: nil when done, else why it failed.
    public typealias Work = () async -> String?

    public private(set) var tasks: [Item] = []

    @ObservationIgnored private let autoRemoveDelay: Duration
    @ObservationIgnored private var running: [String: Task<Void, Never>] = [:]
    /// The last task enqueued: the next one waits for it, so they run one at a time.
    @ObservationIgnored private var last: Task<Void, Never>?

    nonisolated public init(autoRemoveDelay: Duration = .seconds(5)) {
        self.autoRemoveDelay = autoRemoveDelay
    }

    public var activeCount: Int { tasks.filter { $0.status.isActive }.count }

    /// Whether a task whose id starts with `prefix` is queued or running.
    public func isActive(prefix: String) -> Bool {
        tasks.contains { $0.id.hasPrefix(prefix) && $0.status.isActive }
    }

    /// Queues `work`; it runs after the tasks queued before it.
    public func enqueue(id: String, description: String, work: @escaping Work) {
        tasks.append(Item(id: id, description: description, status: .queued))
        let previous = last
        let task = Task { [weak self] in
            await previous?.value
            guard let self, self.status(of: id) == .queued else { return }
            self.set(id, status: .running)
            let failure = await work()
            // Cancelled meanwhile: it stays cancelled.
            guard self.status(of: id) == .running else { return }
            self.set(id, status: failure == nil ? .completed : .failed, error: failure)
            self.removeLater(id)
        }
        running[id] = task
        last = task
    }

    public func updateDescription(_ id: String, _ description: String) {
        guard let index = tasks.firstIndex(where: { $0.id == id }) else { return }
        tasks[index].description = description
    }

    /// Stops a queued or running task. Work the backend already started may still finish there.
    public func cancel(_ id: String) {
        guard status(of: id)?.isActive == true else { return }
        set(id, status: .cancelled)
        running[id]?.cancel()
        removeLater(id)
    }

    /// Stops every task and empties the list, e.g. on signing out: the tasks belong to the account
    /// that started them.
    public func cancelAll() {
        for (_, task) in running { task.cancel() }
        running = [:]
        last = nil
        tasks = []
    }

    public func clearFinished() {
        tasks.removeAll { !$0.status.isActive }
    }

    /// Waits until no task whose id starts with `prefix` is queued or running.
    public func waitUntilDone(prefix: String) async {
        while isActive(prefix: prefix), !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(200))
        }
    }

    private func status(of id: String) -> Status? {
        tasks.first { $0.id == id }?.status
    }

    private func set(_ id: String, status: Status, error: String? = nil) {
        guard let index = tasks.firstIndex(where: { $0.id == id }) else { return }
        tasks[index].status = status
        tasks[index].errorMessage = error
    }

    private func removeLater(_ id: String) {
        running[id] = nil
        let delay = autoRemoveDelay
        Task { [weak self] in
            try? await Task.sleep(for: delay)
            self?.tasks.removeAll { $0.id == id && !$0.status.isActive }
        }
    }
}

import Foundation
import WrData
#if os(iOS)
import BackgroundTasks
#endif

/// Keeps the app running while a presentation is made after the person leaves it ("Do in
/// background", the Home screen, the lock button). On iOS and iPadOS 26 it is a
/// `BGContinuedProcessingTask`: the system keeps the app going and shows the progress, stage by
/// stage. Before 26, and on the Mac (which doesn't suspend the app), it does nothing.
///
/// The work itself stays in `PresentationsViewModel`: this only asks the system to let it finish.
final class ContinuedPresentationWork {
    /// Called when the system or the person stops the task: the following must stop too.
    private let onExpire: () -> Void
    /// The system's task, once it launched (`BGContinuedProcessingTask` on iOS 26).
    private var task: AnyObject?
    private var stage = WebPresentationJob.Status.queued
    /// Set when the work ended before the system launched the task.
    private var result: Bool?

    private init(onExpire: @escaping () -> Void) {
        self.onExpire = onExpire
    }

    /// Asks the system to keep the app running for this work; nil where there is no such thing.
    static func begin(onExpire: @escaping () -> Void) -> ContinuedPresentationWork? {
        #if os(iOS)
        if #available(iOS 26, *) {
            let work = ContinuedPresentationWork(onExpire: onExpire)
            return work.submit() ? work : nil
        }
        #endif
        return nil
    }

    /// The job moved to `status` (`WebPresentationJob.Status`).
    func update(_ status: String) {
        stage = status
        #if os(iOS)
        if #available(iOS 26, *), let task = task as? BGContinuedProcessingTask {
            show(status, on: task)
        }
        #endif
    }

    /// The work ended: the system's progress goes away.
    func finish(success: Bool) {
        guard result == nil else { return }
        result = success
        #if os(iOS)
        if #available(iOS 26, *), let task = task as? BGContinuedProcessingTask {
            task.setTaskCompleted(success: success)
        }
        #endif
        task = nil
    }

    #if os(iOS)
    /// The stages in order, for the system's progress bar.
    private static let stages = [
        WebPresentationJob.Status.queued,
        WebPresentationJob.Status.planning,
        WebPresentationJob.Status.writing,
        WebPresentationJob.Status.checking,
        WebPresentationJob.Status.fixing,
        WebPresentationJob.Status.publishing,
    ]

    private static let title = "Creating a presentation"

    /// The identifier is new for each presentation (two may run at once); its prefix is the one
    /// `BGTaskSchedulerPermittedIdentifiers` allows in the app's Info.plist (`iOS-Info.plist`).
    @available(iOS 26, *)
    private func submit() -> Bool {
        let prefix = Bundle.main.bundleIdentifier ?? "io.writeopia.WriteopiaNative"
        let identifier = "\(prefix).presentation.\(UUID().uuidString)"

        let registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: .main) { [weak self] task in
            MainActor.assumeIsolated {
                guard let task = task as? BGContinuedProcessingTask, let self else {
                    task.setTaskCompleted(success: false)
                    return
                }
                self.launched(task)
            }
        }
        guard registered else { return false }

        let request = BGContinuedProcessingTaskRequest(
            identifier: identifier,
            title: Self.title,
            subtitle: WebPresentationJob.stageText(stage)
        )
        // Starts now or not at all: a presentation the person waits for is no use queued for later.
        request.strategy = .fail
        do {
            try BGTaskScheduler.shared.submit(request)
            return true
        } catch {
            // Not allowed right now (too many tasks, Low Power Mode…): the app follows the job
            // as before, while it is open.
            return false
        }
    }

    @available(iOS 26, *)
    private func launched(_ task: BGContinuedProcessingTask) {
        // The work may have ended before the system got to it.
        if let result {
            task.setTaskCompleted(success: result)
            return
        }
        self.task = task
        task.progress.totalUnitCount = Int64(Self.stages.count)
        task.expirationHandler = { [weak self] in
            DispatchQueue.main.async {
                guard let self, self.result == nil else { return }
                self.onExpire()
                self.finish(success: false)
            }
        }
        show(stage, on: task)
    }

    @available(iOS 26, *)
    private func show(_ status: String, on task: BGContinuedProcessingTask) {
        let index = Self.stages.firstIndex(of: status) ?? 0
        task.progress.completedUnitCount = Int64(index)
        task.updateTitle(Self.title, subtitle: WebPresentationJob.stageText(status))
    }
    #endif
}

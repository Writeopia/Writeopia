import SwiftUI
import WrData
import WrDesign

/// The AI work running in the background, in the toolbar of the documents menu: a spinner with
/// the count while there are tasks, and the list of them in a popover (each with its state, its
/// error, and a way to stop it). Hidden when there is none. Counterpart of `AiTaskIndicator` of
/// the Compose app.
struct AiTasksIndicator: View {
    let tasks: AiTasks
    @State private var showsList = false

    var body: some View {
        if !tasks.tasks.isEmpty {
            Button {
                showsList = true
            } label: {
                AiTasksBadge(active: tasks.activeCount, total: tasks.tasks.count)
            }
            .accessibilityLabel("AI tasks")
            .accessibilityIdentifier("documents.aiTasks")
            .popover(isPresented: $showsList) {
                AiTasksList(tasks: tasks)
            }
        }
    }
}

/// A spinner and how many tasks run, or a check once all are finished.
private struct AiTasksBadge: View {
    let active: Int
    let total: Int

    var body: some View {
        HStack(spacing: 6) {
            if active > 0 {
                ProgressView().controlSize(.small)
                Text("\(active)").font(.callout.monospacedDigit())
            } else {
                Image(systemName: "sparkles")
                Text("\(total)").font(.callout.monospacedDigit())
            }
        }
        .foregroundStyle(WrColors.textLight)
    }
}

private struct AiTasksList: View {
    let tasks: AiTasks

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("AI tasks").font(.headline)
                Spacer()
                if tasks.tasks.contains(where: { !$0.status.isActive }) {
                    Button("Clear finished") { tasks.clearFinished() }
                        .buttonStyle(.borderless)
                        .font(.callout)
                }
            }
            if tasks.tasks.isEmpty {
                Text("Nothing is running.")
                    .font(.callout)
                    .foregroundStyle(WrColors.textLighter)
            }
            ForEach(tasks.tasks) { task in
                AiTaskRow(task: task) { tasks.cancel(task.id) }
            }
        }
        .padding()
        .frame(minWidth: 300, maxWidth: 380, alignment: .leading)
        .background(WrColors.background)
    }
}

private struct AiTaskRow: View {
    let task: AiTasks.Item
    let cancel: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            AiTaskStatusIcon(status: task.status)
            VStack(alignment: .leading, spacing: 2) {
                Text(task.description)
                    .font(.callout)
                    .foregroundStyle(WrColors.textLight)
                Text(statusText)
                    .font(.caption)
                    .foregroundStyle(task.status == .failed ? .red : WrColors.textLighter)
            }
            Spacer(minLength: 0)
            if task.status.isActive {
                Button(action: cancel) {
                    Image(systemName: "xmark.circle")
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Cancel")
            }
        }
    }

    private var statusText: String {
        switch task.status {
        case .queued: "Waiting…"
        case .running: "Running…"
        case .completed: "Done"
        case .failed: task.errorMessage ?? "Failed"
        case .cancelled: "Cancelled"
        }
    }
}

private struct AiTaskStatusIcon: View {
    let status: AiTasks.Status

    var body: some View {
        switch status {
        case .queued, .running:
            ProgressView().controlSize(.small)
        case .completed:
            Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
        case .failed:
            Image(systemName: "exclamationmark.circle.fill").foregroundStyle(.red)
        case .cancelled:
            Image(systemName: "minus.circle").foregroundStyle(WrColors.textLighter)
        }
    }
}

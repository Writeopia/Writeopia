import Foundation
import Observation
import WrData
import WrModels
import WrNetwork

/// One slide of the edit screen. A slide of the presentation has its `fields`; a slide the person
/// added has none yet, only its `instruction` (how it should look), and the AI writes it on
/// "Update". Mirrors `EditableSlide` of the Compose app.
struct EditableSlide: Identifiable, Equatable {
    let id: String
    var fields: [WebPresentationField]
    var instruction: String?

    var isNew: Bool { instruction != nil }

    init(id: String, fields: [WebPresentationField], instruction: String? = nil) {
        self.id = id
        self.fields = fields
        self.instruction = instruction
    }

    init(_ slide: WebPresentationSlide) {
        self.init(id: slide.id, fields: slide.fields)
    }

    /// As the backend takes it: a kept slide by id with its texts, a new one by how it should look.
    var edited: EditedSlide {
        if let instruction { return .new(instruction: instruction) }
        return .kept(WebPresentationSlide(id: id, fields: fields))
    }
}

/// Edits a presentation made by the cloud AI: its texts, and its slides (added with a description
/// of how they should look, or removed). Everything stays on the screen until "Update", which
/// sends it all at once: texts alone go into the page without the AI, while the screen waits a
/// moment; with slides added or removed, the AI changes the page as one of the `AiTasks` (shown by
/// the AI tasks indicator, the person goes on working) and the backend checks it before
/// republishing it at the same link. A presentation opened while its task runs can't be edited
/// until the task ends. Mirrors the presentation editor of the Compose app (same texts).
@Observable
final class PresentationEditViewModel {
    enum Phase: Equatable {
        case loading
        /// The page has no content block: made by Claude Code, or before editing existed.
        case notEditable
        case editing
        /// Reading the texts failed; the reason is in `error`.
        case failed
        /// An AI task is changing the slides: nothing can be edited until it is done.
        case aiWorking
    }

    static let aiWorkingMessage =
        "The AI is changing the slides of this presentation (see the AI tasks). You can edit it again once it is done."
    static let backgroundHint =
        "Slides were added or removed: the AI changes the page in the background when you press Update, " +
        "and the AI tasks show how it goes."
    static let taskPrefix = "presentation-slides-"

    static let notEditableMessage =
        "This presentation can't be edited in the app. Only presentations made with the Presentation button of the editor can."
    static let updatedMessage = "Updated. The page shows the changes within a minute."
    static let updateFailedMessage = "The presentation could not be updated. Please try again."
    static let loadFailedMessage = "The texts of the presentation could not be read. Please try again."
    static let updatingTexts = "Updating the texts…"
    /// The backend's limits (`SlideChanges.MAX_INSTRUCTION_LENGTH`, `PresentationContent.MAX_SLIDES`).
    static let maxInstructionLength = 1_000
    static let maxSlides = 40

    let presentation: WebPresentation
    private(set) var phase: Phase = .loading
    /// The slides as the person is leaving them.
    var slides: [EditableSlide] = []
    /// The slides as the backend has them, for the "changed" check.
    private(set) var original: [EditableSlide] = []
    /// While "Update" runs: what it is doing, shown in a modal.
    private(set) var progress: String?
    var error: String?
    /// The presentation as republished by the last update; nil until one succeeds.
    private(set) var updated: WebPresentation?
    /// The box to describe a new slide, open after a "+": the slide goes after this one (-1: first).
    var addingAfter: Int?

    /// Set once "Update" handed the slides to an AI task: the screen closes.
    private(set) var sentInBackground = false

    @ObservationIgnored private let api: WebPresentationEditing
    @ObservationIgnored private let aiTasks: AiTasks
    @ObservationIgnored private var newSlides = 0

    init(presentation: WebPresentation, api: WebPresentationEditing, aiTasks: AiTasks) {
        self.presentation = presentation
        self.api = api
        self.aiTasks = aiTasks
    }

    private var taskPrefix: String { "\(Self.taskPrefix)\(presentation.id)-" }

    /// Slides added or removed and not sent yet: the hint says the AI will work in the background.
    var showsBackgroundHint: Bool { phase == .editing && hasChanges && changesSlides && !isBusy }

    var hasChanges: Bool { slides != original }

    var isBusy: Bool { progress != nil }

    /// Not again once the slides went to an AI task: a second press before the screen closes
    /// would start the same change twice (the backend refuses the second one with a 409).
    var canUpdate: Bool { phase == .editing && hasChanges && !isBusy && !sentInBackground }

    /// A presentation keeps at least one slide.
    var canRemoveSlides: Bool { slides.count > 1 && !isBusy }

    /// Slides added or removed: the AI changes the page. Otherwise only texts, put in without the AI.
    var changesSlides: Bool { slides.map(\.id) != original.map(\.id) }

    /// The link to open after an update: the republished one, else the one shown.
    var url: URL? { URL(string: (updated ?? presentation).url) }

    func load() async {
        error = nil
        // The page is read once the AI is done with it.
        if aiTasks.isActive(prefix: taskPrefix) {
            phase = .aiWorking
            await aiTasks.waitUntilDone(prefix: taskPrefix)
        }
        phase = .loading
        do {
            if let content = try await api.content(id: presentation.id) {
                show(content)
            } else {
                phase = .notEditable
            }
        } catch {
            self.error = Self.message(of: error)
            phase = .failed
        }
    }

    private func show(_ content: WebPresentationContent) {
        slides = content.slides.map(EditableSlide.init)
        original = slides
        phase = slides.isEmpty ? .notEditable : .editing
    }

    /// The "+" after the slide `afterIndex` (-1: before the first): opens the box to describe the new slide.
    func askAddSlide(after afterIndex: Int) {
        guard !isBusy else { return }
        addingAfter = afterIndex
    }

    func cancelAddSlide() {
        addingAfter = nil
    }

    /// "Add slide" in the box: a new slide joins the list where the "+" was; the AI writes it on "Update".
    func addSlide(instruction: String) {
        guard let after = addingAfter, !isBusy, slides.count < Self.maxSlides else { return }
        newSlides += 1
        let text = String(instruction.trimmingCharacters(in: .whitespacesAndNewlines).prefix(Self.maxInstructionLength))
        let at = min(max(after + 1, 0), slides.count)
        slides.insert(EditableSlide(id: "new-\(newSlides)", fields: [], instruction: text), at: at)
        addingAfter = nil
        updated = nil
    }

    /// The "−": the slide leaves the list; the AI takes it out of the page on "Update". The last one stays.
    func removeSlide(_ index: Int) {
        guard canRemoveSlides, slides.indices.contains(index) else { return }
        slides.remove(at: index)
        if let after = addingAfter, after >= index { addingAfter = after - 1 }
        updated = nil
    }

    /// Sends every change at once. True when the page was updated.
    @discardableResult
    func update() async -> Bool {
        guard canUpdate else { return false }
        let sent = slides
        error = nil
        updated = nil
        addingAfter = nil
        if changesSlides {
            // Sent: the screen closes and the person goes on; the AI tasks show how it goes.
            changeSlidesInBackground(sent)
            return true
        }
        progress = Self.updatingTexts
        defer { progress = nil }
        do {
            let content = WebPresentationContent(slides: sent.map { WebPresentationSlide(id: $0.id, fields: $0.fields) })
            updated = try await api.updateContent(id: presentation.id, content: content)
            // What was sent is the new original; edits made meanwhile stay as changes.
            original = sent
        } catch {
            self.error = Self.message(of: error)
            return false
        }
        return true
    }

    /// The AI changes the slides as an AI task: the list says what it is doing, and its error when
    /// it fails. Once done, the menu reads the presentations again (`webPresentationsChanged`).
    private func changeSlidesInBackground(_ sent: [EditableSlide]) {
        let id = "\(taskPrefix)\(UInt64.random(in: 0...UInt64.max))"
        let description = "Changing the slides of \(presentation.title.isEmpty ? "the presentation" : presentation.title)"
        let api = api
        let presentationId = presentation.id
        let slides = sent.map(\.edited)
        aiTasks.enqueue(id: id, description: description) { [aiTasks] in
            // A stage told after the end must not show again over the plain description.
            let stages = StageReport()
            defer {
                stages.isOver = true
                aiTasks.updateDescription(id, description)
            }
            do {
                _ = try await api.editSlides(id: presentationId, slides: slides) { status in
                    Task { @MainActor in
                        guard !stages.isOver else { return }
                        aiTasks.updateDescription(id, "\(description): \(WebPresentationJob.stageText(status))")
                    }
                }
                return nil
            } catch {
                return Self.message(of: error)
            }
        }
        sentInBackground = true
    }

    /// Clears the confirmation of the last update once the person edits again.
    func textChanged() {
        if hasChanges { updated = nil }
    }

    private static func message(of error: Error, fallback: String = updateFailedMessage) -> String {
        if let error = error as? WebPresentationError { return error.message }
        if let error = error as? APIError { return error.userMessage }
        return fallback
    }
}

/// Whether the stages of a change of the slides may still show in its AI task.
private final class StageReport {
    var isOver = false
}

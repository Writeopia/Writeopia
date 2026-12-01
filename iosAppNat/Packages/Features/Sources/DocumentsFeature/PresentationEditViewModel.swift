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
/// sends it all at once: texts alone go into the page without the AI; with slides added or removed
/// the AI changes the page, and the backend checks it before republishing it at the same link.
/// Mirrors the presentation editor of the Compose app (same texts).
@Observable
final class PresentationEditViewModel {
    enum Phase: Equatable {
        case loading
        /// The page has no content block: made by Claude Code, or before editing existed.
        case notEditable
        case editing
        /// Reading the texts failed; the reason is in `error`.
        case failed
    }

    static let notEditableMessage =
        "This presentation can't be edited in the app. Only presentations made with the Presentation button of the editor can."
    static let updatedMessage = "Updated. The page shows the changes within a minute."
    static let updateFailedMessage = "The presentation could not be updated. Please try again."
    static let loadFailedMessage = "The texts of the presentation could not be read. Please try again."
    static let reloadFailedMessage =
        "The presentation was updated, but its texts could not be read again. Open it again to edit."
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

    @ObservationIgnored private let api: WebPresentationEditing
    @ObservationIgnored private var newSlides = 0

    init(presentation: WebPresentation, api: WebPresentationEditing) {
        self.presentation = presentation
        self.api = api
    }

    var hasChanges: Bool { slides != original }

    var isBusy: Bool { progress != nil }

    var canUpdate: Bool { phase == .editing && hasChanges && !isBusy }

    /// A presentation keeps at least one slide.
    var canRemoveSlides: Bool { slides.count > 1 && !isBusy }

    /// Slides added or removed: the AI changes the page. Otherwise only texts, put in without the AI.
    var changesSlides: Bool { slides.map(\.id) != original.map(\.id) }

    /// The link to open after an update: the republished one, else the one shown.
    var url: URL? { URL(string: (updated ?? presentation).url) }

    func load() async {
        phase = .loading
        error = nil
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
        let withAi = changesSlides
        error = nil
        updated = nil
        addingAfter = nil
        progress = withAi ? WebPresentationJob.stageText(WebPresentationJob.Status.queued) : Self.updatingTexts
        defer { progress = nil }

        guard withAi else {
            do {
                let content = WebPresentationContent(slides: sent.map { WebPresentationSlide(id: $0.id, fields: $0.fields) })
                updated = try await api.updateContent(id: presentation.id, content: content)
                // What was sent is the new original; edits made meanwhile stay as changes.
                original = sent
                return true
            } catch {
                self.error = Self.message(of: error)
                return false
            }
        }

        let republished: WebPresentation
        do {
            republished = try await api.editSlides(id: presentation.id, slides: sent.map(\.edited)) { [weak self] status in
                self?.progress = WebPresentationJob.stageText(status)
            }
        } catch {
            // The changes stay on the screen, to try again.
            self.error = Self.message(of: error)
            return false
        }

        // The page changed: its slides and texts are read again, as the AI left them.
        updated = republished
        do {
            if let content = try await api.content(id: presentation.id) {
                show(content)
            } else {
                error = Self.reloadFailedMessage
            }
        } catch {
            self.error = Self.reloadFailedMessage
        }
        return true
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

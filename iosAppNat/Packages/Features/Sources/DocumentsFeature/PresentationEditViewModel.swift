import Foundation
import Observation
import WrData
import WrModels
import WrNetwork

/// The texts of a presentation made by the cloud AI, edited in the app: the slides with their
/// fields, and the update that republishes the page at the same link. Mirrors the presentation
/// editor of the Compose app (same texts).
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
    static let updatedMessage = "Updated. The page shows the new texts within a minute."
    static let updateFailedMessage = "The presentation could not be updated. Please try again."
    static let slidesFailedMessage = "The slides could not be changed. Please try again."
    static let loadFailedMessage = "The texts of the presentation could not be read. Please try again."
    /// The backend's limit (`SlideChanges.MAX_INSTRUCTION_LENGTH`).
    static let maxInstructionLength = 1_000

    /// A slide the AI is adding or removing, and the stage it is at.
    struct SlideChangeProgress: Equatable {
        var adding: Bool
        var stage: String

        var text: String { (adding ? "Adding the slide. " : "Removing the slide. ") + stage }
    }

    let presentation: WebPresentation
    private(set) var phase: Phase = .loading
    /// The texts as they are being edited.
    var slides: [WebPresentationSlide] = []
    /// The texts as the backend has them, for the "changed" check.
    private(set) var original: [WebPresentationSlide] = []
    private(set) var isSending = false
    var error: String?
    /// The presentation as republished by the last update; nil until one succeeds.
    private(set) var updated: WebPresentation?
    /// The dialog asking what the new slide says, open after a "+": it goes after this slide (-1: first).
    var addingAfter: Int?
    /// The slide whose removal waits for a confirmation, after a "−".
    var removing: Int?
    /// While the AI adds or removes a slide.
    private(set) var slideChange: SlideChangeProgress?

    @ObservationIgnored private let api: WebPresentationEditing

    init(presentation: WebPresentation, api: WebPresentationEditing) {
        self.presentation = presentation
        self.api = api
    }

    var hasChanges: Bool { slides != original }

    /// Nothing can be typed or sent while texts are sent or slides change.
    var isBusy: Bool { isSending || slideChange != nil }

    var canUpdate: Bool { phase == .editing && hasChanges && !isBusy }

    /// A presentation keeps at least one slide.
    var canRemoveSlides: Bool { slides.count > 1 && !isBusy }

    /// The link to open after an update: the republished one, else the one shown.
    var url: URL? { URL(string: (updated ?? presentation).url) }

    func load() async {
        phase = .loading
        error = nil
        do {
            if let content = try await api.content(id: presentation.id) {
                slides = content.slides
                original = content.slides
                phase = .editing
            } else {
                phase = .notEditable
            }
        } catch {
            self.error = Self.message(of: error)
            phase = .failed
        }
    }

    /// Sends the texts, only when something changed. True when the page was updated.
    @discardableResult
    func update() async -> Bool {
        guard canUpdate else { return false }
        isSending = true
        error = nil
        defer { isSending = false }
        let sent = slides
        do {
            updated = try await api.updateContent(id: presentation.id, content: WebPresentationContent(slides: sent))
            original = sent
            return true
        } catch {
            self.error = Self.message(of: error)
            return false
        }
    }

    /// The "+" after the slide `afterIndex` (-1: before the first): asks what the new slide says.
    func askAddSlide(after afterIndex: Int) {
        guard !isBusy else { return }
        removing = nil
        addingAfter = afterIndex
    }

    /// The "−" of the slide `index`: asks for a confirmation.
    func askRemoveSlide(_ index: Int) {
        guard canRemoveSlides else { return }
        addingAfter = nil
        removing = index
    }

    func cancelSlideChange() {
        addingAfter = nil
        removing = nil
    }

    /// The AI adds a slide where `askAddSlide` said, saying `instruction` (blank: the AI chooses).
    /// Texts typed and not sent are sent first, since the AI changes the page they are in.
    func addSlide(instruction: String) async {
        guard let after = addingAfter else { return }
        let afterId: String?
        if after < 0 {
            afterId = nil
        } else {
            guard slides.indices.contains(after) else { return }
            afterId = slides[after].id
        }
        let text = instruction.trimmingCharacters(in: .whitespacesAndNewlines)
        await changeSlides(action: .add, slideId: afterId, instruction: text)
    }

    /// The AI removes the slide `askRemoveSlide` asked about.
    func removeSlide() async {
        guard let index = removing, slides.indices.contains(index) else { return }
        await changeSlides(action: .remove, slideId: slides[index].id, instruction: nil)
    }

    private func changeSlides(action: SlideEditAction, slideId: String?, instruction: String?) async {
        guard !isBusy else { return }
        addingAfter = nil
        removing = nil
        error = nil
        updated = nil
        let adding = action == .add
        slideChange = SlideChangeProgress(adding: adding, stage: WebPresentationJob.stageText(WebPresentationJob.Status.queued))
        defer { slideChange = nil }

        if hasChanges {
            let sent = slides
            do {
                _ = try await api.updateContent(id: presentation.id, content: WebPresentationContent(slides: sent))
                original = sent
            } catch {
                self.error = Self.message(of: error)
                return
            }
        }

        let republished: WebPresentation
        do {
            republished = try await api.editSlides(
                id: presentation.id,
                action: action,
                slideId: slideId,
                instruction: instruction
            ) { [weak self] status in
                self?.slideChange?.stage = WebPresentationJob.stageText(status)
            }
        } catch {
            self.error = Self.message(of: error, fallback: Self.slidesFailedMessage)
            return
        }

        // The page changed: its texts are read again, as the AI left them.
        do {
            let content = try await api.content(id: presentation.id)
            slides = content?.slides ?? []
            original = slides
            phase = slides.isEmpty ? .notEditable : .editing
            updated = republished
        } catch {
            self.error = Self.loadFailedMessage
            phase = .failed
        }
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

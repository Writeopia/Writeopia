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

    @ObservationIgnored private let api: WebPresentationEditing

    init(presentation: WebPresentation, api: WebPresentationEditing) {
        self.presentation = presentation
        self.api = api
    }

    var hasChanges: Bool { slides != original }

    var canUpdate: Bool { phase == .editing && hasChanges && !isSending }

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

    /// Clears the confirmation of the last update once the person edits again.
    func textChanged() {
        if hasChanges { updated = nil }
    }

    private static func message(of error: Error) -> String {
        if let error = error as? WebPresentationError { return error.message }
        if let error = error as? APIError { return error.userMessage }
        return updateFailedMessage
    }
}

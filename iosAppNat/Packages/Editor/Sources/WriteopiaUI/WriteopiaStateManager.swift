import Foundation
import Observation
import Writeopia
import WrModels

/// Asks the text view of a step to take the keyboard and put the cursor at `cursor`.
public struct FocusRequest: Equatable {
    public let id = UUID()
    public let stepId: String
    public let cursor: Int
}

/// Asks the editor to bring a step into view, without taking the keyboard from where it is.
public struct ScrollRequest: Equatable {
    public let id = UUID()
    public let stepId: String
}

/// Text selected (or the cursor, when `start == end`) inside a step. Offsets are UTF-16.
public struct StepSelection: Equatable {
    public let stepId: String
    public let start: Int
    public let end: Int

    public var isEmpty: Bool { start == end }
}

/// Holds the document being edited and turns UI events into `WriteopiaManager` calls.
/// Mirrors `WriteopiaStateManager` of the Kotlin SDK.
@Observable
public final class WriteopiaStateManager {
    public static let dragPayloadPrefix = "writeopia-step:"

    public internal(set) var currentStory: StoryState = .empty
    /// False while the document is locked: text, checkboxes, dragging and selection are disabled.
    public var isEditable = true
    /// True while Claude Code writes (AI mode): the person can't type, click into the text nor
    /// undo, but the content still changes, written by `LiveWriter`. Unlike `isEditable`, it
    /// doesn't stop the changes that come from the code.
    public var isInputLocked = false
    public var fontFamily: EditorFont = .system
    /// Position after which a dragged step would be dropped.
    public private(set) var dragPosition: String?
    public private(set) var isDragging = false
    public private(set) var focusRequest: FocusRequest?
    /// Lines selected by sliding them sideways. Kept by id, which is stable across edits.
    public private(set) var selectedStepIds: Set<String> = []
    /// Current selection of the focused text step. Drives the formatting buttons.
    public private(set) var textSelection: StepSelection?
    /// Where the selected text is, in the coordinates of its text view, when the view reports
    /// it (the Mac). The formatting popup floats above it.
    public private(set) var textSelectionRect: CGRect?
    /// Where the cursor of the focused step is, in the coordinates of its text view, when the
    /// view reports it. The popup of commands floats under it.
    public private(set) var caretRect: CGRect?
    /// The "/" command being typed, which opens the popup of commands; nil when there is none.
    public private(set) var slashCommand: SlashCommandInput?
    /// The command Return runs, moved with the arrows and the pointer on the Mac. An index in
    /// `filteredSlashCommands`.
    public private(set) var slashCommandHighlight = 0
    /// The commands the popup offers, `SlashCommand.defaults` unless the app sets others.
    @ObservationIgnored public var slashCommands: [SlashCommand] = SlashCommand.defaults
    /// Increases on every change of the document, handy to observe edits.
    public internal(set) var changeCount = 0
    /// Whether `undo()` and `redo()` have something to go back or forward to. Drive the undo
    /// and redo buttons, like `BackstackInform` of the Kotlin SDK.
    public private(set) var canUndo = false
    public private(set) var canRedo = false

    @ObservationIgnored public var onDocumentLinkClick: ((DocumentLink) -> Void)?
    /// The preview a document card shows of the document with this id, or nil when it is not
    /// available (not on this device, or deleted); the card then shows the title of the link.
    @ObservationIgnored public var documentCardPreview: ((String) async -> DocumentCardPreview?)?
    /// Asks the AI to write the content of the heading with this step id, like the AI wand of
    /// the Compose app. Nil when no AI is available, which hides the wand.
    @ObservationIgnored public var onGenerateSection: ((String) -> Void)?
    /// Called with the id of the last line that just became a list item or a checkbox, so the AI
    /// can suggest the next items, like `generateSuggestionsList` of the SDK.
    @ObservationIgnored public var onListStarted: ((String) -> Void)?
    /// Called with a link card just made from a pasted address, so the app can ask the backend
    /// for a description of the page.
    @ObservationIgnored public var onLinkCardCreated: ((StoryStep) -> Void)?
    /// Link cards whose description is being written; their drawer says so.
    public private(set) var describingLinkStepIds: Set<String> = []
    /// Drawings the cloud AI is reading into equations; their preview shows a progress.
    public var convertingDrawingStepIds: Set<String> = []
    /// Equations whose picture the backend is rendering; their drawer shows a progress.
    public var renderingEquationStepIds: Set<String> = []
    /// The pencil of an equation (its context menu): the app opens the dialog that edits the LaTeX.
    @ObservationIgnored public var onEquationEdit: ((StoryStep) -> Void)?
    @ObservationIgnored let writeopiaManager: WriteopiaManager
    @ObservationIgnored private let focusHandler = FocusHandler()
    @ObservationIgnored private let backstack = SnapshotBackstackManager()
    /// Copy and Cut of the selected lines, when the app has a clipboard for them. Called from
    /// the text views on the Mac, where the Edit menu sends Copy and Cut to the focused text.
    @ObservationIgnored public var onCopySelectedLines: (() -> Void)?
    @ObservationIgnored public var onCutSelectedLines: (() -> Void)?
    /// A click on the empty space of the editor, outside every step. The app closes its menus.
    @ObservationIgnored public var onBackgroundClick: (() -> Void)?
    /// The link button of the formatting popup; the app asks for the URL.
    @ObservationIgnored public var onLinkRequested: (() -> Void)?

    public init(writeopiaManager: WriteopiaManager = WriteopiaManager()) {
        self.writeopiaManager = writeopiaManager
    }

    /// Step types drawn by the app through `CustomStepDrawers` (drawings, for instance).
    public var customDrawableTypes: Set<Int> = []

    /// What the editor draws, spaces included. While a search is open, the steps holding its
    /// words carry highlight spans over them: yellow, green on the active match. The spans are
    /// only drawn, never part of the document.
    public var toDraw: [DrawStory] {
        let drawn = StepsModifier.modify(currentStory, dragPosition: dragPosition, extraTypes: customDrawableTypes)
        guard !searchTerms.isEmpty else { return drawn }

        let active = activeSearchStepId
        return drawn.map { draw in
            guard let text = draw.storyStep.text, searchTerms.occurs(in: text) else { return draw }
            let span = draw.id == active ? Span.highlightGreen : Span.highlightYellow
            var step = draw.storyStep
            step.spans += searchTerms.ranges(in: text).map { range in
                SpanInfo(start: range.location, end: range.location + range.length, span: span.rawValue)
            }
            return DrawStory(id: draw.id, storyStep: step, position: draw.position, block: draw.block, insideBlock: draw.insideBlock)
        }
    }

    // MARK: - Search in the document

    /// The words searched in the document, as typed; empty when no search is open.
    public private(set) var searchQuery = ""
    /// `searchQuery` as the matches are found: its words, every one required, inside other
    /// words too, ignoring case (`SearchTerms.occurs`).
    public private(set) var searchTerms = SearchTerms("")
    /// Which of `searchMatches` is the active one (drawn green, scrolled to).
    public private(set) var searchIndex = 0
    /// Set when the editor should bring a step into view; see `scrollRequestHandled`.
    public private(set) var scrollRequest: ScrollRequest?

    /// The steps holding the words of the search, in the order of the document.
    public var searchMatches: [String] {
        guard !searchTerms.isEmpty else { return [] }
        return currentStory.sortedStories
            .filter { step in step.text.map(searchTerms.occurs(in:)) == true }
            .map(\.id)
    }

    /// `searchIndex` within the matches there are now: an edit, an undo or a redo can take
    /// matches away under it. Zero without matches.
    public var currentSearchIndex: Int {
        let count = searchMatches.count
        return count == 0 ? 0 : min(searchIndex, count - 1)
    }

    /// The step of the active match, when there is one.
    public var activeSearchStepId: String? {
        let matches = searchMatches
        return matches.isEmpty ? nil : matches[currentSearchIndex]
    }

    /// Searches `query` in the document. The active match is the first one at or after the
    /// cursor, so a search continues from where the user is; the first one without a cursor.
    public func search(_ query: String) {
        searchQuery = query
        searchTerms = SearchTerms(query)
        let matches = searchMatches
        guard !matches.isEmpty else {
            searchIndex = 0
            return
        }

        let cursorPosition = textSelection.flatMap { find($0.stepId)?.0 } ?? ""
        let positions = Dictionary(currentStory.stories.map { ($0.value.id, $0.key) }, uniquingKeysWith: { first, _ in first })
        searchIndex = matches.firstIndex { id in (positions[id] ?? "") >= cursorPosition } ?? 0
        scrollToActiveMatch()
    }

    public func nextSearchResult() {
        let total = searchMatches.count
        guard total > 0 else { return }
        searchIndex = (currentSearchIndex + 1) % total
        scrollToActiveMatch()
    }

    public func previousSearchResult() {
        let total = searchMatches.count
        guard total > 0 else { return }
        searchIndex = (currentSearchIndex - 1 + total) % total
        scrollToActiveMatch()
    }

    /// Ends the search: no more highlights.
    public func clearSearch() {
        searchQuery = ""
        searchTerms = SearchTerms("")
        searchIndex = 0
    }

    public func scrollRequestHandled(_ request: ScrollRequest) {
        if scrollRequest?.id == request.id {
            scrollRequest = nil
        }
    }

    private func scrollToActiveMatch() {
        guard let stepId = activeSearchStepId else { return }
        scrollRequest = ScrollRequest(stepId: stepId)
    }

    /// Brings the step with `stepId` into view, like the text Claude Code is writing.
    public func scroll(toStepId stepId: String) {
        scrollRequest = ScrollRequest(stepId: stepId)
    }

    public var title: String { writeopiaManager.title(currentStory) }

    /// The document content, ready to be stored.
    /// The steps that make the document content, to save and send. An AI answer still being
    /// written is left out: nothing of it is saved nor sent until the stream ends, then once.
    public var documentContent: [StoryStep] {
        writeopiaManager.documentContent(currentStory).filter { $0.id != streamingAnswerId }
    }

    // MARK: - Document

    public func loadDocument(_ document: WrDocument) {
        currentStory = writeopiaManager.loadDocument(document)
        focusRequest = nil
        scrollRequest = nil
        // The matches of a search left open follow the new content.
        if !searchTerms.isEmpty { search(searchQuery) }
        dismissSlashCommands()
        clearHistory()
    }

    public func newDocument() {
        apply(writeopiaManager.newDocument())
        dismissSlashCommands()
        clearHistory()
    }

    /// Puts the cursor in the title, like a document that was just created.
    public func focusTitle() {
        guard isEditable, let title = currentStory.sortedStories.first(where: \.isTitle) else { return }
        focusRequest = FocusRequest(stepId: title.id, cursor: (title.text ?? "").utf16.count)
    }

    // MARK: - Text edition

    /// Called by the text view of a step on every edit. Line breaks split the step.
    public func handleTextInput(_ text: String, cursor: Int, stepId: String) {
        guard isEditable, let (position, step) = find(stepId) else { return }

        var newStep = step
        newStep.spans = SpansHandler.adjust(step.spans, from: step.text ?? "", to: text)
        newStep.text = text
        trackSlashCommand(stepId: stepId, step: step, newText: text, cursor: cursor)

        if text.contains("\n") {
            dismissAiSuggestions()
            guard let (position, _) = find(stepId) else { return }
            apply(writeopiaManager.onLineBreak(
                Action.LineBreak(storyStep: newStep, position: position, cursor: cursor),
                state: currentStory
            ))
        } else if step.type.number == StoryType.text.number, LinkDetector.isPastedLink(previous: step.text, new: text) {
            createLinkCard(url: text.trimmingCharacters(in: .whitespacesAndNewlines), stepId: stepId, at: position)
        } else if !step.isTitle, let (command, rest) = TextCommands.command(in: text) {
            applyCommand(command, rest: rest, to: newStep, at: position, cursor: cursor)
        } else {
            apply(
                writeopiaManager.changeStoryState(
                    Action.StoryStateChange(storyStep: newStep, position: position, selectionStart: cursor, selectionEnd: cursor),
                    state: currentStory
                ),
                textEditAt: position
            )
        }
    }

    /// A whole address pasted in an empty line becomes a link card, with the cursor on the line
    /// below it. The description comes later, from the backend, through `onLinkCardCreated`.
    private func createLinkCard(url: String, stepId: String, at position: String) {
        dismissAiSuggestions()
        apply(writeopiaManager.createLinkCard(url: url, at: position, state: currentStory))
        guard let card = step(withId: stepId), card.type.number == StoryType.linkCard.number else { return }
        describingLinkStepIds.insert(card.id)
        onLinkCardCreated?(card)
    }

    /// The backend wrote the description of the page of a link card. Nothing happens when the
    /// card left the document meanwhile.
    public func linkCardDescribed(stepId: String, description: String) {
        describingLinkStepIds.remove(stepId)
        guard var card = step(withId: stepId), card.type.number == StoryType.linkCard.number else { return }
        card.text = description
        currentStory = writeopiaManager.replaceStep(card, state: currentStory)
        changeCount += 1
    }

    /// The description of a link card could not be written; the card stays as it is.
    public func linkCardDescriptionFailed(stepId: String) {
        describingLinkStepIds.remove(stepId)
    }

    /// A command typed at the start of the line changes the type of the step and disappears
    /// from its text, like `changeStoryType` with a written command in the Compose app.
    private func applyCommand(_ command: TextCommands.Command, rest: String, to step: StoryStep, at position: String, cursor: Int) {
        var changed = step
        changed.spans = SpansHandler.adjust(step.spans, from: step.text ?? "", to: rest)
        changed.text = rest

        switch command {
        case .checkItem, .checkItem2:
            changed.type = .checkItem
            changed.checked = changed.checked ?? false
        case .list:
            changed.type = .unorderedListItem
            changed.checked = nil
        case .codeBlock:
            changed.type = .codeBlock
            changed.checked = nil
            changed.decoration = nil
        case .divider:
            changed.type = .divider
            changed.checked = nil
            changed.decoration = nil
        case .h1, .h2, .h3, .h4:
            let tag: BlockTag = switch command {
            case .h1: .h1
            case .h2: .h2
            case .h3: .h3
            default: .h4
            }
            changed.type = .text
            changed.checked = nil
            changed.decoration = nil
            changed.tags.removeAll { BlockTag(rawValue: $0.tag)?.isHeading == true }
            changed.tags.append(TagInfo(tag: tag.rawValue))
        case .box, .card:
            let tag: BlockTag = command == .box ? .box : .card
            if changed.hasTag(tag.rawValue) {
                changed.tags.removeAll { $0.tag == tag.rawValue }
            } else {
                changed.tags.append(TagInfo(tag: tag.rawValue))
            }
        }

        var stories = currentStory.stories
        stories[position] = changed
        let newCursor = max(0, min(cursor - ((step.text ?? "").utf16.count - rest.utf16.count), rest.utf16.count))
        apply(StoryState(
            stories: stories,
            lastEdit: .lineEdition(position: position, storyStep: changed),
            focus: position,
            selection: .cursor(newCursor, at: position)
        ))
        // The step is drawn by another drawer now; its new text view takes the keyboard.
        focusRequest = FocusRequest(stepId: changed.id, cursor: newCursor)
    }

    // MARK: - Slash commands

    /// Follows the "/" command through the edit, like the slash detection of the Compose
    /// `TextDrawer`. The title has no commands, and a line break ends one.
    private func trackSlashCommand(stepId: String, step: StoryStep, newText: String, cursor: Int) {
        let input: SlashCommandInput? = if step.isTitle || newText.contains("\n") {
            nil
        } else {
            SlashCommandDetector.update(slashCommand, stepId: stepId, oldText: step.text ?? "", newText: newText, cursor: cursor)
        }
        guard input != slashCommand else { return }
        slashCommand = input
        slashCommandHighlight = 0
    }

    /// The commands matching what was typed after the "/", in the order of `slashCommands`.
    /// Empty when no command is being typed.
    public var filteredSlashCommands: [SlashCommand] {
        guard let slashCommand else { return [] }
        return slashCommands.filter { $0.matches(slashCommand.filter) }
    }

    /// Whether the popup of commands shows under the step with `stepId`: a command is being
    /// typed in it and some command matches.
    public func showsSlashCommands(stepId: String) -> Bool {
        isEditable && slashCommand?.stepId == stepId && !filteredSlashCommands.isEmpty
    }

    /// Closes the popup of commands; the typed text stays as it is.
    public func dismissSlashCommands() {
        guard slashCommand != nil else { return }
        slashCommand = nil
        slashCommandHighlight = 0
    }

    /// Moves the highlight by `offset` commands, around the ends.
    public func moveSlashCommandHighlight(by offset: Int) {
        let count = filteredSlashCommands.count
        guard count > 0 else { return }
        slashCommandHighlight = ((slashCommandHighlight + offset) % count + count) % count
    }

    public func highlightSlashCommand(at index: Int) {
        guard filteredSlashCommands.indices.contains(index), slashCommandHighlight != index else { return }
        slashCommandHighlight = index
    }

    /// Runs the highlighted command, when the popup shows for the step with `stepId`. False
    /// otherwise, so Return makes its line break.
    @discardableResult
    public func selectHighlightedSlashCommand(stepId: String) -> Bool {
        guard showsSlashCommands(stepId: stepId) else { return false }
        let commands = filteredSlashCommands
        selectSlashCommand(commands[min(slashCommandHighlight, commands.count - 1)])
        return true
    }

    /// Runs `command` on the step where the "/" was typed: the slash and the filter leave the
    /// text, then the command inserts its text or changes the line, like `onCommandSelected`
    /// of the Compose `TextDrawer`.
    public func selectSlashCommand(_ command: SlashCommand) {
        guard isEditable, let input = slashCommand, let (position, step) = find(input.stepId) else { return }
        dismissSlashCommands()

        let text = (step.text ?? "") as NSString
        guard input.slashIndex >= 0, input.slashIndex < text.length else { return }
        let range = NSRange(location: input.slashIndex, length: min(input.range.length, text.length - input.slashIndex))
        let cursor = range.location + range.length

        switch command.action {
        case .insertText(let make):
            let inserted = make()
            let newText = text.replacingCharacters(in: range, with: inserted)
            var changed = step
            changed.spans = SpansHandler.adjust(step.spans, from: step.text ?? "", to: newText)
            changed.text = newText
            let newCursor = input.slashIndex + (inserted as NSString).length
            apply(
                writeopiaManager.changeStoryState(
                    Action.StoryStateChange(storyStep: changed, position: position, selectionStart: newCursor, selectionEnd: newCursor),
                    state: currentStory
                ),
                textEditAt: position
            )
            // The text view puts the cursor back where it was; it belongs after the inserted text.
            focusRequest = FocusRequest(stepId: changed.id, cursor: newCursor)

        case .changeType(let type):
            let textCommand: TextCommands.Command? = switch type.number {
            case StoryType.checkItem.number: .checkItem
            case StoryType.unorderedListItem.number: .list
            case StoryType.codeBlock.number: .codeBlock
            case StoryType.divider.number: .divider
            default: nil
            }
            guard let textCommand else { return }
            applyCommand(textCommand, rest: text.replacingCharacters(in: range, with: ""), to: step, at: position, cursor: cursor)

        case .toggleTag(let tag):
            let textCommand: TextCommands.Command = switch tag {
            case .box: .box
            case .card: .card
            case .h1: .h1
            case .h2: .h2
            case .h3: .h3
            case .h4: .h4
            }
            applyCommand(textCommand, rest: text.replacingCharacters(in: range, with: ""), to: step, at: position, cursor: cursor)
        }
    }

    /// The colors of the document header, `ColorUtils.headerColors()` of the Compose app, as
    /// the ARGB `Int` the document stores.
    public static let headerColors: [Int] = [
        Int(Int32(bitPattern: 0xFFFF_FFFF)), // White
        Int(Int32(bitPattern: 0xFF00_0000)), // Black
        Int(Int32(bitPattern: 0xFF00_00FF)), // Blue
        Int(Int32(bitPattern: 0xFF88_8888)), // Gray
        Int(Int32(bitPattern: 0xFFFF_FF00)), // Yellow
        Int(Int32(bitPattern: 0xFFFF_0000)), // Red
        Int(Int32(bitPattern: 0xFF00_FF00)), // Green
        Int(Int32(bitPattern: 0xFFFF_00FF)), // Magenta
        Int(Int32(bitPattern: 0xFF44_4444)), // DarkGray
        Int(Int32(bitPattern: 0xFF00_FFFF)), // Cyan
    ]

    /// The background color of the header (the title), nil for none.
    public var headerColor: Int? {
        titleKey.flatMap { currentStory.stories[$0]?.decoration?.backgroundColor }
    }

    /// Colors the header, like `onHeaderColorSelection` of the Compose app. The cursor stays
    /// where it is.
    public func setHeaderColor(_ argb: Int?) {
        guard isEditable, let titleKey, var title = currentStory.stories[titleKey], title.isTitle else { return }
        title.decoration = argb.map { Decoration(backgroundColor: $0) }
        // A color, or none, takes the place of the picture of the header.
        title.url = nil
        var stories = currentStory.stories
        stories[titleKey] = title
        var state = currentStory
        state.stories = stories
        state.lastEdit = .lineEdition(position: titleKey, storyStep: title)
        apply(state)
    }

    /// The picture of the header (the `url` of the title), nil for none.
    public var headerImageUrl: String? {
        titleKey.flatMap { currentStory.stories[$0]?.url }.flatMap { $0.isEmpty ? nil : $0 }
    }

    /// The key of the first step, where the title is.
    private var titleKey: String? { currentStory.stories.keys.min() }

    /// Puts a picture in the header, like `onHeaderImageSelection` of the Compose app. The
    /// header has a picture or a color, so the color goes away.
    public func setHeaderImage(_ url: String?) {
        guard isEditable, let titleKey, var title = currentStory.stories[titleKey], title.isTitle else { return }
        title.url = url
        if url != nil { title.decoration = nil }
        var stories = currentStory.stories
        stories[titleKey] = title
        var state = currentStory
        state.stories = stories
        state.lastEdit = .lineEdition(position: titleKey, storyStep: title)
        apply(state)
    }

    /// The header pictures of the workspace; nil where the cloud can't draw them.
    public var headerImages: HeaderImagesModel?

    /// The icon of the document, shown on the left of the title like `HeaderDrawer` of the
    /// Compose app. It's chosen in the sidebar, not in the editor.
    public var documentIcon: IconInfo?

    /// Backspace with the cursor at the start of a step.
    public func onErase(stepId: String) {
        dismissAiSuggestions()
        guard isEditable, let (position, step) = find(stepId) else { return }
        apply(writeopiaManager.onErase(Action.EraseStory(storyStep: step, position: position), state: currentStory))
    }

    /// Tab (`delta` 1) and Shift+Tab (`delta` -1) in the step `stepId`: the selected lines when
    /// there are some, otherwise that step, move one level of indentation to the right or the
    /// left. An edit like any other: it can be undone and the steps changed are saved and sent.
    /// The cursor stays where it is.
    public func changeDepth(by delta: Int, stepId: String) {
        guard isEditable, !isInputLocked else { return }
        let positions = hasSelectedLines ? selectedPositions : (find(stepId).map { [$0.0] } ?? [])
        guard !positions.isEmpty else { return }
        commit(writeopiaManager.changeDepth(by: delta, positions: positions, state: currentStory))
    }

    /// The indent and outdent buttons of the menus: the selected lines, or the line with the
    /// cursor (see `blockPositions`).
    public func changeDepthOfBlocks(by delta: Int) {
        guard !isInputLocked else { return }
        applyToBlocks { writeopiaManager.changeDepth(by: delta, positions: $0, state: $1) }
    }

    /// Whether some block can still move `delta` levels: drives the indent and outdent buttons.
    public func canChangeDepthOfBlocks(by delta: Int) -> Bool {
        blockPositions.contains { position in
            guard let step = currentStory.stories[position], !step.isTitle else { return false }
            return StoryStep.clampedDepth(step.depth + delta) != step.depth
        }
    }

    public func onFocusChange(stepId: String, hasFocus: Bool) {
        guard let (position, _) = find(stepId) else { return }
        if hasFocus {
            currentStory.focus = position
            // The command being typed belongs to the step that had the keyboard.
            if slashCommand?.stepId != stepId {
                dismissSlashCommands()
            }
        } else if currentStory.focus == position {
            currentStory.focus = nil
            if textSelection?.stepId == stepId {
                textSelection = nil
                textSelectionRect = nil
            }
        }
    }

    /// `rect` is where the selected text is and `caret` where the cursor is, both in the
    /// coordinates of the text view, when the view reports them.
    public func onSelectionChange(stepId: String, start: Int, end: Int, rect: CGRect? = nil, caret: CGRect? = nil) {
        let selection = StepSelection(stepId: stepId, start: min(start, end), end: max(start, end))
        if textSelection != selection {
            textSelection = selection
        }
        // The popup of commands belongs to the cursor right after what was typed: a selection,
        // or the cursor moved elsewhere, ends it. One character of slack, because a text view
        // may report the selection before the text change that goes with it.
        if let slashCommand, slashCommand.stepId == stepId {
            let start = slashCommand.slashIndex + 1
            let end = start + slashCommand.filter.utf16.count + 1
            if !selection.isEmpty || selection.start < start || selection.start > end {
                dismissSlashCommands()
            }
        }
        let rect = selection.isEmpty ? nil : rect
        if textSelectionRect != rect {
            textSelectionRect = rect
        }
        onCaretChange(stepId: stepId, rect: caret)
    }

    /// The cursor of the step with `stepId` moved to `rect`, in the coordinates of its text view.
    public func onCaretChange(stepId: String, rect: CGRect?) {
        guard let rect, caretRect != rect else { return }
        caretRect = rect
    }

    /// Toggles `span` on the selected lines when there are any, otherwise on the selected text.
    public func toggleSpan(_ span: Span) {
        if !selectedPositions.isEmpty {
            guard isEditable else { return }
            commit(writeopiaManager.toggleSpanOnSteps(span, positions: selectedPositions, state: currentStory))
            return
        }

        guard let selection = textSelection else { return }
        updateSelection(selection) { position, state in
            writeopiaManager.toggleSpan(span, at: position, start: selection.start, end: selection.end, state: state)
        }
    }

    /// Links `selection` to `url`, or removes its link when `url` is nil. The selection is passed
    /// in because asking for the URL takes the focus away from the text.
    public func setLink(_ url: String?, for selection: StepSelection) {
        updateSelection(selection) { position, state in
            writeopiaManager.setLink(url, at: position, start: selection.start, end: selection.end, state: state)
        }
    }

    /// Whether the selected lines, or else the selected text, already have `span`, to show its
    /// button as active.
    public func isSpanActive(_ span: Span) -> Bool {
        if !selectedPositions.isEmpty {
            return writeopiaManager.isSpanOnSteps(span, positions: selectedPositions, state: currentStory)
        }
        guard let selection = textSelection, !selection.isEmpty, let step = step(withId: selection.stepId) else {
            return false
        }
        return SpansHandler.isFullyCovered(step.spans, span: span.rawValue, start: selection.start, end: selection.end)
    }

    /// Whether any highlight color covers the whole selection.
    public var isHighlightActive: Bool {
        Span.highlights.contains(where: isSpanActive)
    }

    private func updateSelection(_ selection: StepSelection, change: (String, StoryState) -> StoryState) {
        guard isEditable, !selection.isEmpty, let (position, _) = find(selection.stepId) else { return }
        commit(change(position, currentStory))
    }

    // MARK: - Line selection

    public var hasSelectedLines: Bool { !selectedPositions.isEmpty }

    /// Positions of the selected lines still in the document, in order.
    public var selectedPositions: [String] {
        guard !selectedStepIds.isEmpty else { return [] }
        return currentStory.sortedPositions.filter { position in
            currentStory.stories[position].map { selectedStepIds.contains($0.id) } == true
        }
    }

    public func isSelected(stepId: String) -> Bool {
        selectedStepIds.contains(stepId)
    }

    /// Selects or unselects a line, like `onSelected` of the SDK. The title can't be selected.
    public func onSelected(stepId: String, isSelected: Bool) {
        guard isEditable, let step = step(withId: stepId), !step.isTitle else { return }
        if isSelected {
            selectedStepIds.insert(stepId)
        } else {
            selectedStepIds.remove(stepId)
        }
    }

    public func toggleLineSelection(stepId: String) {
        onSelected(stepId: stepId, isSelected: !isSelected(stepId: stepId))
    }

    public func clearLineSelection() {
        selectedStepIds.removeAll()
    }

    /// Selects every line but the title, like Cmd+A of the Compose desktop app.
    public func selectAllLines() {
        guard isEditable else { return }
        selectedStepIds = Set(currentStory.sortedStories.filter(Self.isSelectable).map(\.id))
    }

    /// Grows the selection by one line above (Shift+Up) or below (Shift+Down), like the
    /// Compose desktop app. Does nothing without a selection.
    public func extendLineSelection(up: Bool) {
        let selected = selectedPositions
        guard let edge = up ? selected.first : selected.last else { return }
        let positions = currentStory.sortedPositions
        guard var index = positions.firstIndex(of: edge) else { return }
        index += up ? -1 : 1
        while positions.indices.contains(index) {
            if let step = currentStory.stories[positions[index]], Self.isSelectable(step) {
                selectedStepIds.insert(step.id)
                return
            }
            index += up ? -1 : 1
        }
    }

    private static func isSelectable(_ step: StoryStep) -> Bool {
        !step.isTitle && StoryTypes.supported.contains(step.type.number)
    }

    // MARK: - Keyboard focus

    /// Up at the first line of a step moves the cursor to the step above, at the same column
    /// when it has one.
    public func focusPrevious(stepId: String, cursor: Int) {
        guard let (position, _) = find(stepId),
              let target = focusHandler.findPreviousFocus(before: position, in: currentStory.stories),
              let step = currentStory.stories[target]
        else { return }
        focusRequest = FocusRequest(stepId: step.id, cursor: min(cursor, (step.text ?? "").utf16.count))
    }

    /// Down at the last line of a step moves the cursor to the step below.
    public func focusNext(stepId: String, cursor: Int) {
        guard let (position, _) = find(stepId),
              let target = focusHandler.findNextFocus(after: position, in: currentStory.stories),
              let step = currentStory.stories[target]
        else { return }
        focusRequest = FocusRequest(stepId: step.id, cursor: min(cursor, (step.text ?? "").utf16.count))
    }

    /// Checkbox, list item and code block buttons of the selection menu.
    public func toggleTypeOfSelectedLines(_ type: StoryType) {
        let lastId = selectedPositions.last.flatMap { currentStory.stories[$0]?.id }
        applyToSelectedLines { writeopiaManager.toggleType(type, positions: $0, state: $1) }

        let isList = type.number == StoryType.checkItem.number || type.number == StoryType.unorderedListItem.number
        if isList, let lastId, step(withId: lastId)?.type.number == type.number {
            onListStarted?(lastId)
        }
    }

    /// Box and card buttons of the selection menu.
    public func toggleTagOfSelectedLines(_ tag: BlockTag) {
        applyToSelectedLines { writeopiaManager.toggleTag(tag, positions: $0, state: $1) }
    }

    /// Title, subtitle and header buttons of the selection menu.
    public func toggleHeadingOfSelectedLines(_ tag: BlockTag) {
        applyToSelectedLines { writeopiaManager.toggleHeading(tag, positions: $0, state: $1) }
    }

    /// Whether every selected line is of `type`, to show the button as active.
    public func selectedLinesAre(_ type: StoryType) -> Bool {
        let steps = selectedPositions.compactMap { currentStory.stories[$0] }
        return !steps.isEmpty && steps.allSatisfy { $0.type.number == type.number }
    }

    /// Whether every selected line has `tag`, to show the button as active.
    public func selectedLinesHave(_ tag: BlockTag) -> Bool {
        let steps = selectedPositions.compactMap { currentStory.stories[$0] }
        return !steps.isEmpty && steps.allSatisfy { $0.hasTag(tag.rawValue) }
    }

    // MARK: - Blocks: the selected lines, or else the focused line

    /// Where the block buttons of the side menu act: the selected lines when there are any,
    /// otherwise the line with the cursor, like the text options of the desktop app.
    public var blockPositions: [String] {
        if !selectedPositions.isEmpty { return selectedPositions }
        guard let focus = currentStory.focus, let step = currentStory.stories[focus], !step.isTitle else { return [] }
        return [focus]
    }

    /// Checkbox, list item and code block buttons of the side menu.
    public func toggleType(_ type: StoryType) {
        applyToBlocks { writeopiaManager.toggleType(type, positions: $0, state: $1) }
    }

    /// Box and card buttons of the side menu.
    public func toggleTag(_ tag: BlockTag) {
        applyToBlocks { writeopiaManager.toggleTag(tag, positions: $0, state: $1) }
    }

    /// Title, subtitle and header buttons of the side menu.
    public func toggleHeading(_ tag: BlockTag) {
        applyToBlocks { writeopiaManager.toggleHeading(tag, positions: $0, state: $1) }
    }

    /// Whether every block is of `type`, to show the button as active.
    public func blocksAre(_ type: StoryType) -> Bool {
        let steps = blockPositions.compactMap { currentStory.stories[$0] }
        return !steps.isEmpty && steps.allSatisfy { $0.type.number == type.number }
    }

    /// Whether every block has `tag`, to show the button as active.
    public func blocksHave(_ tag: BlockTag) -> Bool {
        let steps = blockPositions.compactMap { currentStory.stories[$0] }
        return !steps.isEmpty && steps.allSatisfy { $0.hasTag(tag.rawValue) }
    }

    /// Text of the selected lines, one per line.
    public var selectedLinesText: String {
        writeopiaManager.text(of: selectedPositions, state: currentStory)
    }

    /// The selected lines with their text and spans, for the clipboard.
    public var selectedLines: [StoryStep] {
        selectedPositions.compactMap { currentStory.stories[$0] }
    }

    /// Deletes the selected lines and clears the selection, like `deleteSelection` of the SDK.
    public func deleteSelectedLines() {
        guard isEditable else { return }
        let newState = writeopiaManager.deleteSteps(selectedPositions, state: currentStory)
        selectedStepIds.removeAll()
        commit(newState)
    }

    /// Adds a link to another document right after the last selected line; with `asCard`, drawn
    /// as a card with the first lines of the document.
    public func addDocumentLinkAfterSelection(documentId: String, title: String, asCard: Bool = false) {
        guard isEditable, let position = selectedPositions.last else { return }
        commit(writeopiaManager.addDocumentLink(
            after: position,
            documentId: documentId,
            title: title,
            asCard: asCard,
            state: currentStory
        ))
    }

    private func applyToSelectedLines(_ change: ([String], StoryState) -> StoryState) {
        apply(change, to: selectedPositions)
    }

    private func applyToBlocks(_ change: ([String], StoryState) -> StoryState) {
        apply(change, to: blockPositions)
    }

    private func apply(_ change: ([String], StoryState) -> StoryState, to positions: [String]) {
        guard isEditable, !positions.isEmpty else { return }
        commit(change(positions, currentStory))
    }

    public func onCheckedChange(stepId: String, checked: Bool) {
        guard isEditable, let (position, _) = find(stepId) else { return }
        commit(writeopiaManager.checkItem(at: position, checked: checked, state: currentStory))
    }

    /// Tap below the last step.
    public func clickAtTheEnd() {
        guard isEditable else { return }
        apply(writeopiaManager.clickAtTheEnd(state: currentStory))
    }

    public func focusRequestHandled(_ request: FocusRequest) {
        if focusRequest?.id == request.id {
            focusRequest = nil
        }
    }

    // MARK: - Content added by the app (AI answers)

    /// Text of the whole document, used by AI commands on the document.
    public var documentText: String { writeopiaManager.documentText(currentStory) }

    /// Position of the last step.
    public var lastPosition: String? { currentStory.sortedPositions.last }

    /// The step with the cursor, or the last text step when nothing has the focus.
    public var currentTextStep: (position: String, step: StoryStep)? {
        if let focus = currentStory.focus, let step = currentStory.stories[focus], step.isTextStep {
            return (focus, step)
        }
        return currentStory.sortedPositions.reversed()
            .compactMap { position in currentStory.stories[position].map { (position, $0) } }
            .first { $0.1.isTextStep && !$0.1.isTitle && !($0.1.text ?? "").isEmpty }
    }

    /// Adds a loading step after `position` and returns its id, so it can later become the
    /// answer. Mirrors `loadingAtPosition` of the SDK.
    @discardableResult
    public func loadingAtPosition(_ position: String?) -> String {
        let loading = StoryStep(type: .loading, position: Rank.first)
        var state = writeopiaManager.addAtPosition(loading, after: position, state: currentStory)
        state.focus = nil
        commit(state)
        streamingAnswerId = loading.id
        return loading.id
    }

    /// The AI answer still being written; it can't be accepted yet.
    public private(set) var streamingAnswerId: String?

    /// The answer with `stepId` is complete (or failed): it becomes part of the content, so
    /// the final text is saved and sent now, once.
    public func aiAnswerFinished(stepId: String) {
        guard streamingAnswerId == stepId else { return }
        streamingAnswerId = nil
        changeCount += 1
    }

    /// Shows `text` as an AI answer in the step with `stepId` (the loading step at first).
    public func showAiAnswer(_ text: String, stepId: String) {
        guard var step = step(withId: stepId) else { return }
        step.type = .aiAnswer
        step.text = text
        step.spans = []
        currentStory = writeopiaManager.replaceStep(step, state: currentStory)
        changeCount += 1
    }

    /// Turns the AI answer with `stepId` into regular lines, reading its Markdown (headings,
    /// lists, checkboxes), like the accept button of `AiAnswerDrawer` of the SDK.
    public func acceptAiAnswer(stepId: String) {
        guard isEditable, stepId != streamingAnswerId,
              let step = step(withId: stepId), step.type.number == StoryType.aiAnswer.number
        else { return }
        var lines = MarkdownSteps.parse(step.text ?? "")
        if lines.isEmpty {
            lines = [StoryStep(type: .text, text: step.text ?? "", position: Rank.first)]
        }
        currentStory = writeopiaManager.replaceStep(id: stepId, with: lines, state: currentStory)
        changeCount += 1
    }

    // MARK: - AI rewrites

    /// Starts a rewrite by the AI: the steps with `stepIds` go away and `steps` (a skeleton,
    /// and the blocks the rewrite keeps) take their place. The document before is kept in the
    /// history, so the rewrite can be undone; the steps that went away are deleted when saved.
    /// Returns false when none of the steps is in the document.
    @discardableResult
    public func beginAiRewrite(of stepIds: Set<String>, with steps: [StoryStep]) -> Bool {
        guard isEditable, currentStory.stories.values.contains(where: { stepIds.contains($0.id) }) else { return false }
        selectedStepIds.removeAll()
        textSelection = nil
        textSelectionRect = nil
        commit(writeopiaManager.replaceSteps(ids: stepIds, with: steps, state: currentStory))
        return true
    }

    /// Shows the next shape of a rewrite: `steps` take the place of the steps with `stepIds`.
    /// No history entry, so an undo goes back to before the rewrite began.
    public func updateAiRewrite(of stepIds: Set<String>, with steps: [StoryStep]) {
        guard isEditable else { return }
        currentStory = writeopiaManager.replaceSteps(ids: stepIds, with: steps, state: currentStory)
        changeCount += 1
    }

    // MARK: - AI list suggestions

    public var hasAiSuggestions: Bool {
        currentStory.stories.values.contains(where: \.isAiSuggestion)
    }

    /// Shows `items` as suggestions right after the list item with `stepId`, of the same type.
    /// They are gray and not saved until accepted. Replaces suggestions shown before.
    public func showAiSuggestions(_ items: [String], after stepId: String) {
        guard isEditable, !items.isEmpty else { return }
        dismissAiSuggestions()
        guard let (position, listStep) = find(stepId) else { return }

        let suggestions = items.enumerated().map { index, item in
            StoryStep(
                type: listStep.type,
                text: item,
                checked: listStep.type.number == StoryType.checkItem.number ? false : nil,
                tags: [TagInfo(tag: AiTag.suggestion)] + (index == 0 ? [TagInfo(tag: AiTag.firstSuggestion)] : []),
                position: Rank.first
            )
        }
        currentStory = writeopiaManager.addSteps(suggestions, after: position, state: currentStory)
        changeCount += 1
    }

    /// Keeps the suggestions as regular list items, like `acceptSuggestions` of the SDK.
    public func acceptAiSuggestions() {
        guard hasAiSuggestions else { return }
        var state = currentStory
        for (position, step) in state.stories where step.isAiSuggestion {
            var accepted = step
            accepted.tags.removeAll { $0.tag == AiTag.suggestion || $0.tag == AiTag.firstSuggestion }
            state.stories[position] = accepted
        }
        state.lastEdit = .whole
        commit(state)
    }

    /// Removes the suggestions, like `cancelSuggestions` of the SDK.
    public func dismissAiSuggestions() {
        guard hasAiSuggestions else { return }
        currentStory = writeopiaManager.removeSteps(where: \.isAiSuggestion, state: currentStory)
        changeCount += 1
    }

    /// Text of the heading with `stepId`, when it's a heading the AI can write a section for.
    public func headingText(stepId: String) -> String? {
        guard let step = step(withId: stepId), step.headingLevel != nil, !step.isTitle else { return nil }
        let text = (step.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty ? nil : text
    }

    /// Position of the step with `stepId`.
    public func position(of stepId: String) -> String? {
        find(stepId)?.0
    }

    // MARK: - Images

    /// Image steps whose upload is still running; their drawer shows a progress indicator.
    public private(set) var uploadingStepIds: Set<String> = []

    /// Adds an image where the cursor is, like `addImage` of the SDK: after the title, in place
    /// of an empty line, after any other line, or at the end when nothing has the focus.
    /// Returns the id of the image step.
    @discardableResult
    public func addImage(path: String?, url: String? = nil, uploading: Bool = false) -> String? {
        guard isEditable else { return nil }
        let image = StoryStep(type: .image, url: url, path: path, position: Rank.first)

        var state = currentStory
        if let focus = state.focus, let current = state.stories[focus] {
            if !current.isTitle, current.type.number == StoryType.text.number, (current.text ?? "").isEmpty {
                var replaced = image
                replaced.position = focus
                state.stories[focus] = replaced
                state.lastEdit = .whole
            } else {
                state = writeopiaManager.addAtPosition(image, after: focus, state: state)
            }
        } else {
            state = writeopiaManager.addAtPosition(image, after: lastPosition, state: state)
        }

        state.focus = nil
        if uploading {
            uploadingStepIds.insert(image.id)
        }
        commit(state)
        return image.id
    }

    /// The upload of an image finished: it now points to `url` instead of the local file.
    /// With a nil `url` (upload failed) the image keeps its local path, like the SDK.
    public func imageUploadFinished(stepId: String, url: String?) {
        uploadingStepIds.remove(stepId)
        guard let url, var step = step(withId: stepId) else { return }
        step.url = url
        step.path = nil
        currentStory = writeopiaManager.replaceStep(step, state: currentStory)
        changeCount += 1
    }

    /// Adds `step` at the end of the document, like new drawings in the SDK.
    public func addAtTheEnd(_ step: StoryStep) {
        guard isEditable else { return }
        var state = writeopiaManager.addAtPosition(step, after: lastPosition, state: currentStory)
        state.focus = nil
        commit(state)
    }

    /// Makes the step with `stepId` the equation `latex`, shown as the picture at `imageUrl` (nil
    /// while there is none), like `setEquation` of the SDK manager. A drawing converted to an
    /// equation goes through here, so undo brings the drawing back.
    public func setEquation(stepId: String, latex: String, imageUrl: String?) {
        guard isEditable, var step = step(withId: stepId) else { return }
        step.type = .equation
        step.text = latex
        step.url = imageUrl
        step.path = nil
        commit(writeopiaManager.replaceStep(step, state: currentStory))
    }

    /// Replaces the text of a step, keeping its type and position (e.g. an edited drawing).
    public func updateText(_ text: String, stepId: String) {
        guard isEditable, var step = step(withId: stepId) else { return }
        step.text = text
        commit(writeopiaManager.replaceStep(step, state: currentStory))
    }

    public func removeStep(stepId: String) {
        aiAnswerFinished(stepId: stepId)
        currentStory = writeopiaManager.removeStep(id: stepId, state: currentStory)
        changeCount += 1
    }

    // MARK: - Drag and drop

    public func dragPayload(for step: StoryStep) -> String {
        Self.dragPayloadPrefix + step.id
    }

    public func onDragHover(_ position: String?) {
        dragPosition = position
        isDragging = position != nil
    }

    public func onDragStop() {
        dragPosition = nil
        isDragging = false
    }

    /// Moves the step with `stepId` right after the step at `position`, from the reorder drag.
    public func moveStep(stepId: String, after position: String) {
        _ = moveRequest(payload: dragPayload(for: StoryStep(id: stepId, type: .text, position: Rank.first)), after: position)
    }

    /// Moves the dragged step right after the step at `position`. Returns false for payloads
    /// that aren't steps of this document.
    @discardableResult
    public func moveRequest(payload: String, after position: String) -> Bool {
        defer { onDragStop() }

        guard isEditable,
              payload.hasPrefix(Self.dragPayloadPrefix),
              let (from, _) = find(String(payload.dropFirst(Self.dragPayloadPrefix.count)))
        else { return false }

        var moved = writeopiaManager.moveRequest(Action.Move(positionFrom: from, positionTo: position), state: currentStory)
        guard moved != currentStory else { return false }

        // Moving shouldn't open the keyboard.
        moved.focus = nil
        commit(moved)
        return true
    }

    /// The current state of the step with `stepId`, if it's still in the document.
    public func step(withId stepId: String) -> StoryStep? {
        find(stepId)?.1
    }

    // MARK: - Undo and redo

    /// Goes back to the document as it was before the last edit, like `undo` of the SDK.
    public func undo() {
        guard isEditable, !isInputLocked, let state = backstack.previousState(current: currentStory) else { return }
        restore(state)
    }

    /// Reverts the last undo, like `redo` of the SDK.
    public func redo() {
        guard isEditable, !isInputLocked, let state = backstack.nextState(current: currentStory) else { return }
        restore(state)
    }

    /// Shows a state of the history. The cursor goes back to the line it was in at that time.
    private func restore(_ state: StoryState) {
        selectedStepIds.removeAll()
        textSelection = nil
        textSelectionRect = nil
        dismissSlashCommands()

        var restored = state
        restored.lastEdit = .whole
        currentStory = restored
        changeCount += 1
        updateHistoryState()

        if let focus = restored.focus, let step = restored.stories[focus], step.isTextStep {
            let length = (step.text ?? "").utf16.count
            let cursor = restored.selection.position == focus ? min(restored.selection.start, length) : length
            focusRequest = FocusRequest(stepId: step.id, cursor: cursor)
        }
    }

    /// Makes `newState` the document and remembers the current one in the history, unless
    /// nothing changed. Edits the user makes go through here; changes that arrive on their own
    /// (an AI answer streaming, an upload finishing) set `currentStory` directly, so an undo
    /// goes back to before the action that started them.
    private func commit(_ newState: StoryState, textEditAt position: String? = nil) {
        guard newState != currentStory else { return }
        if let position {
            backstack.addTextState(currentStory, position: position)
        } else {
            backstack.addState(currentStory)
        }
        currentStory = newState
        changeCount += 1
        updateHistoryState()
    }

    private func clearHistory() {
        backstack.clear()
        updateHistoryState()
    }

    private func updateHistoryState() {
        if canUndo != backstack.canUndo { canUndo = backstack.canUndo }
        if canRedo != backstack.canRedo { canRedo = backstack.canRedo }
    }

    // MARK: - Private

    private func find(_ stepId: String) -> (String, StoryStep)? {
        currentStory.stories.first { $0.value.id == stepId }.map { ($0.key, $0.value) }
    }

    /// Replaces the document with `newState` and remembers the one before it for undo. Text
    /// typed at `textEditAt` is grouped, see `SnapshotBackstackManager.addTextState`.
    private func apply(_ newState: StoryState, textEditAt position: String? = nil) {
        guard newState != currentStory else { return }

        let isStructural = newState.lastEdit == .whole
        commit(newState, textEditAt: position)

        // Structural changes move the focus to another text view; typing keeps it where it is.
        if isStructural, let focus = newState.focus, let step = newState.stories[focus] {
            let cursor = newState.selection.position == focus ? newState.selection.end : 0
            focusRequest = FocusRequest(stepId: step.id, cursor: cursor)
        }
    }
}

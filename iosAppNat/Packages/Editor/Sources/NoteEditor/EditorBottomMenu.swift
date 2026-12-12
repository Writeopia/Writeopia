import PhotosUI
import SwiftUI
import Writeopia
import WrModels
import WriteopiaUI
import WrData
import WrDesign

/// Menu under the editor, like `MobileInputScreen` of the Compose app when no text is
/// selected: AI, the text formats, link, drawing, images, undo and redo.
///
/// Drawn as a floating Liquid Glass capsule on iOS 26+, and as a material capsule before that.
struct EditorBottomMenu: View {
    let manager: WriteopiaStateManager
    let showsAi: Bool
    let onAiClick: () -> Void
    let onLinkClick: () -> Void
    let onDrawingClick: () -> Void
    let onImagePicked: (PhotosPickerItem) -> Void
    @State private var showsHighlightColors = false
    @State private var pickedPhoto: PhotosPickerItem?

    var body: some View {
        VStack(spacing: 8) {
            if showsHighlightColors {
                HighlightColors(manager: manager)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 2) {
                    if showsAi {
                        MenuButton(systemImage: "sparkles", label: "AI", tint: WrColors.accent, action: onAiClick)
                            .accessibilityIdentifier("editor.menu.ai")
                        Divider()
                            .frame(height: 22)
                            .padding(.horizontal, 4)
                    }
                    spanButton(.bold, systemImage: "bold", label: "Bold")
                    spanButton(.italic, systemImage: "italic", label: "Italic")
                    spanButton(.underline, systemImage: "underline", label: "Underline")
                    MenuButton(
                        systemImage: "highlighter",
                        label: "Highlight",
                        isActive: showsHighlightColors || manager.isHighlightActive
                    ) {
                        withAnimation(.snappy) { showsHighlightColors.toggle() }
                    }
                    .accessibilityIdentifier("editor.menu.highlight")
                    MenuButton(systemImage: "link", label: "Link", isActive: manager.isSpanActive(.link), action: onLinkClick)
                        .accessibilityIdentifier("editor.menu.link")
                    DepthButtons(manager: manager, identifierPrefix: "editor.menu")
                    MenuButton(systemImage: "pencil.and.scribble", label: "Drawing", action: onDrawingClick)
                        .accessibilityIdentifier("editor.menu.drawing")
                    PhotosPicker(selection: $pickedPhoto, matching: .images, photoLibrary: .shared()) {
                        MenuIcon(systemImage: "photo")
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Image")
                    .accessibilityIdentifier("editor.menu.image")
                    .onChange(of: pickedPhoto) { _, item in
                        guard let item else { return }
                        onImagePicked(item)
                        pickedPhoto = nil
                    }
                    MenuButton(systemImage: "arrow.uturn.backward", label: "Undo", isEnabled: manager.canUndo) {
                        manager.undo()
                    }
                    .accessibilityIdentifier("editor.menu.undo")
                    MenuButton(systemImage: "arrow.uturn.forward", label: "Redo", isEnabled: manager.canRedo) {
                        manager.redo()
                    }
                    .accessibilityIdentifier("editor.menu.redo")
                }
                .padding(.horizontal, 10)
            }
            .frame(height: 48)
            .glassCapsule()
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 8)
    }

    private func spanButton(_ span: Span, systemImage: String, label: LocalizedStringKey) -> some View {
        MenuButton(systemImage: systemImage, label: label, isActive: manager.isSpanActive(span)) {
            manager.toggleSpan(span)
        }
        .accessibilityIdentifier("editor.menu.\(span.rawValue.lowercased())")
    }
}

/// Menu shown while lines are selected by sliding them, replacing the regular one like
/// `EditionScreen` of the Kotlin SDK: formats, line types, box/card, headings, link to a new
/// page, copy, cut, delete and close.
struct SelectionMenu: View {
    let manager: WriteopiaStateManager
    let showsAi: Bool
    let onAiClick: () -> Void
    let onLinkToPage: () -> Void
    let onLinkToPageCard: () -> Void
    let onCopy: () -> Void
    let onCut: () -> Void
    @State private var panel: Panel?

    private enum Panel {
        case boxCard
        case headings
    }

    var body: some View {
        VStack(spacing: 8) {
            switch panel {
            case .boxCard:
                optionsRow([
                    (String(localized: "Box"), manager.selectedLinesHave(.box), { manager.toggleTagOfSelectedLines(.box) }),
                    (String(localized: "Card"), manager.selectedLinesHave(.card), { manager.toggleTagOfSelectedLines(.card) }),
                ])
            case .headings:
                optionsRow([
                    (String(localized: "Title"), manager.selectedLinesHave(.h1), { manager.toggleHeadingOfSelectedLines(.h1) }),
                    (String(localized: "SubTitle"), manager.selectedLinesHave(.h2), { manager.toggleHeadingOfSelectedLines(.h2) }),
                    (String(localized: "Header"), manager.selectedLinesHave(.h3), { manager.toggleHeadingOfSelectedLines(.h3) }),
                ])
            case nil:
                EmptyView()
            }

            HStack(spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 2) {
                        if showsAi {
                            MenuButton(systemImage: "sparkles", label: "AI", tint: WrColors.accent, action: onAiClick)
                                .accessibilityIdentifier("selection.ai")
                            separator
                        }
                        spanButton(.bold, systemImage: "bold", label: "Bold")
                        spanButton(.italic, systemImage: "italic", label: "Italic")
                        spanButton(.underline, systemImage: "underline", label: "Underline")
                        separator
                        typeButton(.checkItem, systemImage: "checkmark.square", label: "Checkbox")
                        typeButton(.unorderedListItem, systemImage: "list.bullet", label: "List item")
                        typeButton(.codeBlock, systemImage: "chevron.left.forwardslash.chevron.right", label: "Code block")
                        DepthButtons(manager: manager, identifierPrefix: "selection")
                        MenuButton(
                            systemImage: "square.dashed.inset.filled",
                            label: "Box/Card",
                            isActive: panel == .boxCard || manager.selectedLinesHave(.box) || manager.selectedLinesHave(.card)
                        ) { toggle(.boxCard) }
                        MenuButton(
                            systemImage: "textformat.size",
                            label: "Font Options",
                            isActive: panel == .headings || BlockTag.headings.contains(where: manager.selectedLinesHave)
                        ) { toggle(.headings) }
                        separator
                        // A link drawn as a line of text, or as a card with the first lines of the page.
                        Menu {
                            Button("Page link", systemImage: "link", action: onLinkToPage)
                                .accessibilityIdentifier("selection.linkPage.text")
                            Button("Page card", systemImage: "doc.richtext", action: onLinkToPageCard)
                                .accessibilityIdentifier("selection.linkPage.card")
                        } label: {
                            Image(systemName: "doc.badge.plus")
                                .font(.system(size: 17, weight: .medium))
                                .foregroundStyle(Color.primary)
                                .frame(width: 40, height: 40)
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Link to page")
                        .accessibilityIdentifier("selection.linkPage")
                        MenuButton(systemImage: "doc.on.doc", label: "Copy", action: onCopy)
                            .accessibilityIdentifier("selection.copy")
                        MenuButton(systemImage: "scissors", label: "Cut", action: onCut)
                            .accessibilityIdentifier("selection.cut")
                        MenuButton(systemImage: "trash", label: "Delete", tint: .red) {
                            withAnimation(.snappy) { manager.deleteSelectedLines() }
                        }
                        .accessibilityIdentifier("selection.delete")
                    }
                    .padding(.leading, 10)
                }

                separator
                // Close, showing how many lines are selected.
                SelectedLinesChip(count: manager.selectedPositions.count) {
                    withAnimation(.snappy) { manager.clearLineSelection() }
                }
                .padding(.trailing, 8)
            }
            .frame(height: 48)
            .glassCapsule()
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 8)
        .animation(.snappy, value: panel)
    }

    private var separator: some View {
        Divider()
            .frame(height: 22)
            .padding(.horizontal, 4)
    }

    private func toggle(_ newPanel: Panel) {
        panel = panel == newPanel ? nil : newPanel
    }

    private func spanButton(_ span: Span, systemImage: String, label: LocalizedStringKey) -> some View {
        MenuButton(systemImage: systemImage, label: label, isActive: manager.isSpanActive(span)) {
            manager.toggleSpan(span)
        }
    }

    private func typeButton(_ type: StoryType, systemImage: String, label: LocalizedStringKey) -> some View {
        MenuButton(systemImage: systemImage, label: label, isActive: manager.selectedLinesAre(type)) {
            manager.toggleTypeOfSelectedLines(type)
        }
        .accessibilityIdentifier("selection.\(type.name)")
    }

    private func optionsRow(_ options: [(title: String, isActive: Bool, action: () -> Void)]) -> some View {
        HStack(spacing: 8) {
            ForEach(options, id: \.title) { option in
                Button(action: option.action) {
                    Text(option.title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(option.isActive ? WrColors.accent : .primary)
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(
                            Capsule().fill(option.isActive ? WrColors.accent.opacity(0.15) : Color.clear)
                        )
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(option.isActive ? .isSelected : [])
            }
        }
        .padding(.horizontal, 8)
        .frame(height: 44)
        .glassCapsule()
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }
}

/// How many lines are selected; tapping it unselects them all.
private struct SelectedLinesChip: View {
    let count: Int
    let clear: () -> Void

    var body: some View {
        Button(action: clear) {
            HStack(spacing: 6) {
                Text("\(count) selected")
                    .font(.subheadline.weight(.semibold))
                    .monospacedDigit()
                    .contentTransition(.numericText())
                Image(systemName: "xmark")
                    .font(.caption.weight(.bold))
            }
            .foregroundStyle(WrColors.accent)
            .padding(.horizontal, 12)
            .frame(height: 32)
            .background(WrColors.accent.opacity(0.15), in: Capsule())
            .animation(.snappy, value: count)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Unselect \(count) lines"))
        .accessibilityIdentifier("selection.close")
    }
}

/// The highlight colors, shown above the menu like the color row of the Compose app.
struct HighlightColors: View {
    let manager: WriteopiaStateManager

    var body: some View {
        HStack(spacing: 14) {
            ForEach(Span.highlights, id: \.self) { span in
                let isActive = manager.isSpanActive(span)
                Button {
                    manager.toggleSpan(span)
                } label: {
                    Circle()
                        .fill(span.color)
                        .frame(width: 26, height: 26)
                        .overlay {
                            Circle().strokeBorder(Color.primary.opacity(isActive ? 0.8 : 0.15), lineWidth: isActive ? 2 : 1)
                        }
                        .padding(4)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(span.colorName)
                .accessibilityAddTraits(isActive ? .isSelected : [])
            }
        }
        .padding(.horizontal, 12)
        .frame(height: 44)
        .glassCapsule()
    }
}

private extension Span {
    var color: Color {
        switch self {
        case .highlightGreen: .green.opacity(0.55)
        case .highlightRed: .red.opacity(0.5)
        default: .yellow.opacity(0.6)
        }
    }

    var colorName: String {
        switch self {
        case .highlightGreen: String(localized: "Green highlight")
        case .highlightRed: String(localized: "Red highlight")
        default: String(localized: "Yellow highlight")
        }
    }
}

/// The look of a menu button, for controls that aren't plain buttons (e.g. the photo picker).
struct MenuIcon: View {
    let systemImage: String

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: 17, weight: .medium))
            .foregroundStyle(Color.primary)
            .frame(width: 40, height: 40)
            .contentShape(Circle())
    }
}

/// Indent and outdent of the line with the cursor or the selected lines, for the devices with no
/// Tab key (Tab and Shift+Tab do the same on a hardware keyboard).
struct DepthButtons: View {
    let manager: WriteopiaStateManager
    let identifierPrefix: String

    var body: some View {
        MenuButton(systemImage: "decrease.indent", label: "Outdent", isEnabled: manager.canChangeDepthOfBlocks(by: -1)) {
            manager.changeDepthOfBlocks(by: -1)
        }
        .accessibilityIdentifier("\(identifierPrefix).outdent")
        MenuButton(systemImage: "increase.indent", label: "Indent", isEnabled: manager.canChangeDepthOfBlocks(by: 1)) {
            manager.changeDepthOfBlocks(by: 1)
        }
        .accessibilityIdentifier("\(identifierPrefix).indent")
    }
}

struct MenuButton: View {
    let systemImage: String
    let label: LocalizedStringKey
    var tint: Color = .primary
    var isEnabled = true
    var isActive = false
    var action: () -> Void = {}

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: 17, weight: isActive ? .bold : .medium))
                .foregroundStyle(isActive ? WrColors.accent : isEnabled ? tint : Color.secondary.opacity(0.5))
                .frame(width: 40, height: 40)
                .background(Circle().fill(isActive ? WrColors.accent.opacity(0.15) : Color.clear))
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .accessibilityLabel(label)
        .accessibilityAddTraits(isActive ? .isSelected : [])
        .animation(.easeInOut(duration: 0.15), value: isActive)
    }
}

extension View {
    @ViewBuilder
    func glassCapsule() -> some View {
        if #available(iOS 26.0, *) {
            glassEffect(.regular.interactive(), in: .capsule)
        } else {
            background(.regularMaterial, in: Capsule())
                .overlay(Capsule().strokeBorder(Color.primary.opacity(0.08)))
                .shadow(color: .black.opacity(0.12), radius: 12, y: 4)
        }
    }
}

/// The AI options, like `AiOptionsTabs` of the Compose app, in two tabs: a free command about
/// the document and the lines selected when it is typed, which the AI either applies to that
/// text or answers after it, and the quick actions (summary, action points, FAQ, tags), with
/// "Apply to" picking the text they work on. Picking something closes the dialog so the answer
/// can be seen arriving in the document.
struct AiDialog: View {
    /// When set, the quick actions work on this target and don't offer the picker, like the
    /// dialog the Compose app opens for selected lines.
    var fixedMode: AiTargetMode?
    /// Actions for the line with the cursor (write a section, suggest list items).
    var cursorActions: [AiCursorAction] = []
    /// An AI command is running: a new one would be dropped, so Run waits for it.
    var isRunning = false
    let onCommand: (AiCommand, AiTargetMode) -> Void
    /// Runs the free command typed in the command tab.
    let onFreeCommand: (String) -> Void
    @State private var tab: Tab = .command
    @State private var pickedMode: AiTargetMode = .document
    @State private var freeCommand = ""
    @Environment(\.dismiss) private var dismiss

    enum Tab: Hashable {
        case command
        case quickActions
    }

    private var mode: AiTargetMode { fixedMode ?? pickedMode }
    private var trimmedCommand: String { freeCommand.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        NavigationStack {
            WrSheetList {
                Section {
                    Picker("Tab", selection: $tab) {
                        Text("Command").tag(Tab.command)
                        Text("Quick actions").tag(Tab.quickActions)
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                    .accessibilityIdentifier("ai.tabs")
                }

                switch tab {
                case .command:
                    commandSection
                case .quickActions:
                    applyToSection
                    quickActionsSection
                }
            }
            .navigationTitle("Ask AI")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .tint(WrColors.accent)
    }

    private var commandSection: some View {
        Section {
            TextField("Tell the AI what to do with the text", text: $freeCommand, axis: .vertical)
                .lineLimit(3...6)
                .accessibilityIdentifier("ai.command")
            Button {
                dismiss()
                onFreeCommand(trimmedCommand)
            } label: {
                Label("Run", systemImage: "paperplane")
            }
            .disabled(trimmedCommand.isEmpty || isRunning)
            .accessibilityIdentifier("ai.run")
        }
    }

    private var applyToSection: some View {
        Section("Apply to:") {
            if let fixedMode {
                Text(fixedMode.title)
                    .font(.headline)
            } else {
                Picker("Apply to", selection: $pickedMode) {
                    ForEach(AiTargetMode.pickable) { mode in
                        Text(mode.title).tag(mode)
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }
        }
    }

    @ViewBuilder
    private var quickActionsSection: some View {
        let commands = NoteEditorViewModel.commands(for: mode)
        let actions = mode == .cursor ? cursorActions : []

        Section {
            ForEach(commands) { command in
                WrSheetRow(verbatim: command.title, systemImage: command.systemImage) {
                    dismiss()
                    onCommand(command, mode)
                }
                .accessibilityIdentifier("ai.\(command.rawValue)")
            }
            ForEach(actions) { action in
                WrSheetRow(verbatim: action.title, systemImage: action.systemImage) {
                    dismiss()
                    action.run()
                }
                .accessibilityIdentifier("ai.\(action.id)")
            }
            if commands.isEmpty && actions.isEmpty {
                Text("Quick actions work on the document or on selected lines.")
                    .foregroundStyle(.secondary)
            }
        }
    }
}

struct AiCursorAction: Identifiable {
    let id: String
    let title: String
    let systemImage: String
    let run: () -> Void
}

extension AiCommand {
    var title: String {
        switch self {
        case .prompt: String(localized: "Prompt")
        case .summary: String(localized: "Summary")
        case .actionPoints: String(localized: "Action Points")
        case .faq: String(localized: "FAQ")
        case .tags: String(localized: "Tags")
        }
    }

    var systemImage: String {
        switch self {
        case .prompt: "text.bubble"
        case .summary: "text.alignleft"
        case .actionPoints: "checklist"
        case .faq: "questionmark.bubble"
        case .tags: "tag"
        }
    }
}

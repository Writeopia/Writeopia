import Drawing
import PhotosUI
import SwiftUI
import Writeopia
import WriteopiaUI
import WrData
import WrDesign
import WrModels

/// Shown while the AI writes into the document, with a button to stop it, like the AI task
/// indicator of the desktop app.
struct AiRunningChip: View {
    var label: String = String(localized: "AI is writing…")
    let onStop: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            ProgressView()
                .controlSize(.small)
            Text(label)
                .font(.footnote.weight(.medium))
            Button("Stop", action: onStop)
                .font(.footnote.weight(.semibold))
                .buttonStyle(.borderless)
                .accessibilityIdentifier("editor.ai.stop")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(.regularMaterial, in: Capsule())
        .shadow(color: .black.opacity(0.1), radius: 8, y: 2)
    }
}

/// The document screen: the Writeopia editor for the document with `documentId`.
public struct NoteEditorView: View {
    @State private var viewModel: NoteEditorViewModel
    @State private var showAiDialog = false
    @State private var showSelectedLinesAiDialog = false
    /// Line with the cursor when the AI dialog opened (the focus goes away with the keyboard).
    @State private var aiCursorStepId: String?
    @State private var showMenu = false
    @State private var showPresentations = false
    /// The presentation shown full screen (the phones; the Mac opens a window).
    @State private var presentationShown: Presentation?
    #if os(macOS)
    @Environment(\.openWindow) private var openWindow
    #endif
    @State private var showPublish = false
    @State private var showPremium = false
    @State private var drawingTarget: DrawingTarget?
    /// The drawing whose options ("...") are open.
    @State private var drawingOptionsStepId: String?
    /// The image picker opened by the writing agent when the cloud can't draw.
    @State private var showAgentImagePicker = false
    @State private var agentImageItem: PhotosPickerItem?
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    /// Landscape: no navigation bar nor bottom menu, the side options instead.
    @Environment(\.isWideLayout) private var isWideLayout
    @Environment(\.openEditors) private var openEditors
    /// Selection waiting for a URL. Kept here because the alert takes the focus from the text.
    @State private var sideTab: EditorSideOptions.SideTab?
    /// The command field of the AI panel has the keyboard focus (the Mac).
    @State private var aiCommandFocused = false
    @State private var linkSelection: StepSelection?
    /// `open` finished (load and merge with the cloud): a later load ("Try again") registers the
    /// editor with Claude Code at once.
    @State private var openFinished = false
    @State private var linkURL = ""
    private let fallbackTitle: String
    /// The name of the root folder in "Move to", like the documents list shows it.
    private let rootTitle: String
    private let openDocumentLink: (DocumentLink) -> Void

    public init(
        documentId: String,
        title: String,
        repository: DocumentsRepository,
        aiClient: AiStreaming? = nil,
        publishing: DocumentPublishing? = nil,
        imageUploader: ImageUploading? = nil,
        isPremium: Bool = false,
        presentations: PresentationsSource? = nil,
        writingAgent: WritingAgentServing? = nil,
        imageGenerator: AiImageGenerating? = nil,
        headerImages: HeaderImagesAPI? = nil,
        equations: EquationServing? = nil,
        loadActivity: ContentLoadActivity? = nil,
        searchQuery: String? = nil,
        rootTitle: String = String(localized: "Documents"),
        openDocumentLink: @escaping (DocumentLink) -> Void = { _ in }
    ) {
        _viewModel = State(initialValue: NoteEditorViewModel(
            documentId: documentId,
            repository: repository,
            aiClient: aiClient,
            publishing: publishing,
            imageUploader: imageUploader,
            isPremium: isPremium,
            presentations: presentations,
            writingAgent: writingAgent,
            imageGenerator: imageGenerator,
            headerImages: headerImages.map(HeaderImagesService.init(api:)),
            equations: equations,
            loadActivity: loadActivity,
            searchQuery: searchQuery
        ))
        fallbackTitle = title
        self.rootTitle = rootTitle
        self.openDocumentLink = openDocumentLink
    }

    /// Drawings in the document, like `DrawingPreviewDrawer` of the Compose app: tap to edit,
    /// "..." or long press for the options (convert to an equation, delete).
    private var customDrawers: [Int: CustomStepDrawer] {
        [
            StoryType.drawing.number: { step in
                AnyView(
                    DrawingPreview(
                        json: step.text,
                        isConverting: viewModel.writeopiaManager.convertingDrawingStepIds.contains(step.id),
                        onOptions: viewModel.isLocked ? nil : { drawingOptionsStepId = step.id }
                    ) {
                        guard !viewModel.isLocked else { return }
                        drawingTarget = DrawingTarget(stepId: step.id, drawing: DrawingData.fromJson(step.text))
                    }
                    .contextMenu {
                        if !viewModel.isLocked {
                            Button("Convert to equation", systemImage: "function") {
                                viewModel.convertDrawingToEquation(stepId: step.id)
                            }
                            Button("Delete drawing", systemImage: "trash", role: .destructive) {
                                viewModel.writeopiaManager.removeStep(stepId: step.id)
                            }
                        }
                    }
                )
            },
        ]
    }

    /// The options of a drawing and the LaTeX dialog of an equation, like the dialogs of `TextEditor`
    /// in the Compose app.
    private func equationDialogs(_ content: some View) -> some View {
        content
            .confirmationDialog(
                "Drawing",
                isPresented: Binding(get: { drawingOptionsStepId != nil }, set: { if !$0 { drawingOptionsStepId = nil } }),
                titleVisibility: .visible
            ) {
                if let stepId = drawingOptionsStepId {
                    Button("Convert to equation") { viewModel.convertDrawingToEquation(stepId: stepId) }
                    Button("Delete drawing", role: .destructive) { viewModel.writeopiaManager.removeStep(stepId: stepId) }
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                // Two literals, not one ternary: a literal is a localized key, a `String` is not.
                if viewModel.canConvertToEquation {
                    Text("The cloud AI reads the strokes and writes the equation in their place. Uses your AI tokens.")
                } else {
                    Text("Sign in to an online workspace to convert drawings with the cloud AI.")
                }
            }
            .alert(
                "Edit equation",
                isPresented: Binding(get: { viewModel.equationEdition != nil }, set: { if !$0 { viewModel.equationEdition = nil } })
            ) {
                TextField(
                    "LaTeX, like \\frac{a}{b} or x^2",
                    text: Binding(get: { viewModel.equationEdition?.latex ?? "" }, set: { viewModel.equationEdition?.latex = $0 })
                )
                .autocorrectionDisabled()
                Button("Save") { viewModel.saveEquation() }
                    .disabled((viewModel.equationEdition?.latex ?? "").trimmingCharacters(in: .whitespaces).isEmpty)
                Button("Cancel", role: .cancel) { viewModel.equationEdition = nil }
            }
            .alert(
                "Could not make the equation",
                isPresented: Binding(get: { viewModel.equationError != nil }, set: { if !$0 { viewModel.equationError = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.equationError ?? "")
            }
    }

    /// Image files dropped on the editor are added where the cursor is, like the Compose app.
    private func dropImages(_ urls: [URL]) -> Bool {
        let images = urls.filter { ImageProcessing.supportedExtensions.contains($0.pathExtension.lowercased()) }
        guard !images.isEmpty, !viewModel.isLocked else { return false }
        for url in images {
            addImage(fileURL: url)
        }
        return true
    }

    /// An image file picked on the Mac, or dropped on the editor.
    private func addImage(fileURL url: URL) {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url) else { return }
        Task { await viewModel.addImage(data) }
    }

    private func addImage(_ item: PhotosPickerItem) {
        Task {
            do {
                guard let data = try await item.loadTransferable(type: Data.self) else { return }
                await viewModel.addImage(data)
            } catch {
                viewModel.imageError = String(localized: "The image couldn't be loaded from the library.")
            }
        }
    }

    /// Black ink on light backgrounds, white on dark ones.
    private var defaultDrawingColor: Int {
        colorScheme == .dark ? DrawingColor.argb(0xFFFF_FFFF) : Stroke.black
    }

    /// AI actions for the line that had the cursor: write the section of a heading, or suggest
    /// the next items of a list.
    private var aiCursorActions: [AiCursorAction] {
        let manager = viewModel.writeopiaManager
        guard let stepId = aiCursorStepId, let step = manager.step(withId: stepId) else { return [] }

        var actions: [AiCursorAction] = []
        if manager.headingText(stepId: stepId) != nil {
            actions.append(AiCursorAction(id: "section", title: String(localized: "Write this section"), systemImage: "wand.and.sparkles") {
                viewModel.generateSection(stepId: stepId)
            })
        }
        if step.type.number == StoryType.checkItem.number || step.type.number == StoryType.unorderedListItem.number {
            actions.append(AiCursorAction(id: "suggestItems", title: String(localized: "Suggest more items"), systemImage: "list.bullet.indent") {
                viewModel.suggestListItems(after: stepId)
            })
        }
        return actions
    }

    /// The shortcuts of the Compose desktop app: Cmd+K sends the line with the cursor to the AI,
    /// Esc stops the AI and removes its suggestions, Cmd+Z and Cmd+Shift+Z undo and redo through
    /// the history of the document (the text views have no history of their own).
    private var keyboardShortcuts: some View {
        let manager = viewModel.writeopiaManager
        // While Claude Code writes (AI mode) the shortcuts don't edit; the writer still does.
        let canEdit = viewModel.hasLoaded && !viewModel.isLocked && !manager.isInputLocked
        return ZStack {
            Button("Undo") { manager.undo() }
                .keyboardShortcut("z", modifiers: .command)
                .disabled(!canEdit || !manager.canUndo)
            Button("Redo") { manager.redo() }
                .keyboardShortcut("z", modifiers: [.command, .shift])
                .disabled(!canEdit || !manager.canRedo)

            Button("Ask AI") {
                viewModel.runAi(.prompt, mode: .cursor)
            }
            .keyboardShortcut("k", modifiers: .command)
            .disabled(!canEdit || !viewModel.isAiAvailable || viewModel.isAiRunning)

            Button("Stop AI") {
                if viewModel.isSearchVisible {
                    withAnimation(.snappy) { viewModel.hideSearch() }
                    return
                }
                viewModel.cancelAi()
                viewModel.dismissAiSuggestions()
                withAnimation(.snappy) { manager.clearLineSelection() }
            }
            .keyboardShortcut(.escape, modifiers: [])
            .disabled(!viewModel.isSearchVisible && !viewModel.isAiRunning && !manager.hasAiSuggestions && !manager.hasSelectedLines)

            // Cmd+F here finds inside the document; the global search takes it on the documents menu.
            Button("Find") { withAnimation(.snappy) { viewModel.showSearch() } }
                .keyboardShortcut("f", modifiers: .command)
                .disabled(!viewModel.hasLoaded)

            Button("Bold") { manager.toggleSpan(.bold) }
                .keyboardShortcut("b", modifiers: .command)
                .disabled(!canEdit)
            Button("Italic") { manager.toggleSpan(.italic) }
                .keyboardShortcut("i", modifiers: .command)
                .disabled(!canEdit)
            Button("Underline") { manager.toggleSpan(.underline) }
                .keyboardShortcut("u", modifiers: .command)
                .disabled(!canEdit)
            Button("Box") { manager.toggleTag(.box) }
                .keyboardShortcut("b", modifiers: [.command, .shift])
                .disabled(!canEdit)
            Button("List item") { manager.toggleType(.unorderedListItem) }
                .keyboardShortcut("-", modifiers: .command)
                .disabled(!canEdit)
            Button("Select all lines") { withAnimation(.snappy) { manager.selectAllLines() } }
                .keyboardShortcut("a", modifiers: [.command, .shift])
                .disabled(!canEdit)
            Button("Link to page") { Task { await viewModel.linkSelectionToNewPage() } }
                .keyboardShortcut("l", modifiers: .command)
                .disabled(!canEdit || !manager.hasSelectedLines)
            Button("Link to page as card") { Task { await viewModel.linkSelectionToNewPage(asCard: true) } }
                .keyboardShortcut("l", modifiers: [.command, .shift])
                .disabled(!canEdit || !manager.hasSelectedLines)
            // Backspace and Delete remove the selected lines wherever the keyboard focus is,
            // except in the AI command field, where they edit the command; without a selection
            // they reach the text as usual.
            Button("Delete lines") { withAnimation(.snappy) { manager.deleteSelectedLines() } }
                .keyboardShortcut(.delete, modifiers: [])
                .disabled(!canEdit || !manager.hasSelectedLines || aiCommandFocused)
            Button("Delete lines forward") { withAnimation(.snappy) { manager.deleteSelectedLines() } }
                .keyboardShortcut(.deleteForward, modifiers: [])
                .disabled(!canEdit || !manager.hasSelectedLines || aiCommandFocused)
        }
        .opacity(0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// Asks for a URL for the selected text, or removes the link when it already has one.
    private func linkClick() {
        let manager = viewModel.writeopiaManager
        guard let selection = manager.textSelection, !selection.isEmpty else { return }

        if manager.isSpanActive(.link) {
            manager.setLink(nil, for: selection)
        } else {
            linkURL = ""
            linkSelection = selection
        }
    }

    /// Publishing is for premium users in the open space, like in the Compose app.
    private func publishClick() {
        if viewModel.canPublish {
            showPublish = true
        } else {
            showPremium = true
        }
    }

    /// A presentation opens in its own window on the Mac, and over the whole screen on the phones.
    private func openPresentation(_ presentation: Presentation) {
        #if os(macOS)
        openWindow(value: PresentationWindowRef(presentationId: presentation.id))
        #else
        presentationShown = presentation
        #endif
    }

    private func deleteDocument() {
        Task {
            if await viewModel.deleteDocument() {
                dismiss()
            }
        }
    }

    /// The box of the writing agent, at the bottom right of the text, like the Kotlin apps. In
    /// the wide layout it stays clear of the column of side options.
    @ViewBuilder
    private var writingSuggestions: some View {
        if let agent = viewModel.writingAgent {
            WritingSuggestionsBox(controller: agent)
                .padding(.trailing, isWideLayout ? 56 : 8)
                .padding(.bottom, 16)
                .animation(.snappy, value: agent.state.hasSuggestions)
                .animation(.snappy, value: agent.collapsed)
        }
    }

    /// The free command to the AI, at the bottom of the text while the AI panel of the side
    /// options is open, like the Compose desktop app. Only the Mac has the panel.
    @ViewBuilder
    private var aiCommandField: some View {
        #if os(macOS)
        Group {
            if isWideLayout, sideTab == .ai, !viewModel.isLocked {
                AiCommandField(
                    onRun: { command in viewModel.runAiCommand(command) },
                    onFocusChange: { focused in aiCommandFocused = focused }
                )
                .frame(maxWidth: 640)
                .padding(.leading, 16)
                .padding(.trailing, 72)
                .padding(.bottom, 16)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.snappy(duration: 0.27), value: sideTab)
        #endif
    }

    public var body: some View {
        // Applied in pieces: as one chain, the compiler gives up type-checking the body.
        let content = editorContent
            .background(WrColors.systemBackground)
            .overlay(alignment: .top) { aiRunningChip }
            .animation(.snappy, value: viewModel.isAiRunning)
            .animation(.snappy, value: viewModel.writingAgent?.executor.activity)
        return lifecycle(drawingEditor(equationDialogs(alerts(sheets(chrome(writingAgentDialogs(content)))))))
    }

    /// The editor once the document is loaded; an error or a spinner before.
    @ViewBuilder
    private var editorContent: some View {
        if viewModel.hasLoaded {
            WriteopiaEditor(manager: viewModel.writeopiaManager, customDrawers: customDrawers)
                // The closure says it answers whether the drop was taken, so the right overload is picked.
                .dropDestination(for: URL.self) { urls, _ -> Bool in dropImages(urls) }
                .overlay(alignment: .bottomTrailing) { writingSuggestions }
                .overlay(alignment: .bottom) { aiCommandField }
                .safeAreaInset(edge: .bottom, spacing: 0) { bottomMenu }
                .safeAreaInset(edge: .top, spacing: 0) { searchBar }
                .overlay(alignment: .trailing) { sideOptions }
        } else if let errorMessage = viewModel.errorMessage {
            ContentUnavailableView {
                Label("Something went wrong", systemImage: "exclamationmark.triangle")
            } description: {
                Text(errorMessage)
            } actions: {
                Button("Try again") { Task { await viewModel.loadDocument() } }
            }
        } else {
            ProgressView()
                .controlSize(.large)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    /// A locked document can't be edited, so its menu is hidden. While lines are selected, the
    /// selection menu takes the place of the regular one. In landscape the side options take
    /// their place.
    @ViewBuilder
    private var bottomMenu: some View {
        if viewModel.isLocked || isWideLayout {
            EmptyView()
        } else if viewModel.writeopiaManager.hasSelectedLines {
            SelectionMenu(
                manager: viewModel.writeopiaManager,
                showsAi: viewModel.isAiAvailable,
                onAiClick: { showSelectedLinesAiDialog = true },
                onLinkToPage: { Task { await viewModel.linkSelectionToNewPage() } },
                onLinkToPageCard: { Task { await viewModel.linkSelectionToNewPage(asCard: true) } },
                onCopy: { viewModel.copySelectedLines(to: SystemLinePasteboard()) },
                onCut: { withAnimation(.snappy) { viewModel.cutSelectedLines(to: SystemLinePasteboard()) } }
            )
            .transition(.move(edge: .bottom).combined(with: .opacity))
        } else {
            EditorBottomMenu(
                manager: viewModel.writeopiaManager,
                showsAi: viewModel.isAiAvailable,
                onAiClick: {
                    aiCursorStepId = viewModel.writeopiaManager.currentTextStep?.step.id
                    showAiDialog = true
                },
                onLinkClick: linkClick,
                onDrawingClick: { drawingTarget = DrawingTarget(stepId: nil, drawing: nil) },
                onImagePicked: addImage
            )
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }

    /// The column of side options of the wide layout.
    @ViewBuilder
    private var sideOptions: some View {
        if isWideLayout {
            EditorSideOptions(
                viewModel: viewModel,
                onBack: { dismiss() },
                onAiClick: {
                    if viewModel.writeopiaManager.hasSelectedLines {
                        showSelectedLinesAiDialog = true
                    } else {
                        showAiDialog = true
                    }
                },
                onLinkClick: linkClick,
                onDrawingClick: { drawingTarget = DrawingTarget(stepId: nil, drawing: nil) },
                onImagePicked: addImage,
                onImageFilePicked: addImage(fileURL:),
                onPublishClick: publishClick,
                onDelete: deleteDocument,
                onPresentationClick: { showPresentations = true },
                rootTitle: rootTitle,
                tab: $sideTab
            )
            .padding(.trailing, 10)
            .transition(.move(edge: .trailing).combined(with: .opacity))
        }
    }

    /// The search inside the document, while it is open (Cmd+F, or a document the global search
    /// found by its words). Above the text, so no match hides under it.
    @ViewBuilder
    private var searchBar: some View {
        if viewModel.isSearchVisible {
            InDocumentSearchBar(viewModel: viewModel)
                .frame(maxWidth: .infinity, alignment: .leading)
                .transition(.move(edge: .top).combined(with: .opacity))
        }
    }

    /// The chip that says the AI, or the writing agent, is working. Under the find bar while
    /// that one is open, so neither hides the other.
    @ViewBuilder
    private var aiRunningChip: some View {
        if viewModel.isAiRunning {
            AiRunningChip { viewModel.cancelAi() }
                .padding(.top, chipTopPadding)
                .transition(.move(edge: .top).combined(with: .opacity))
        } else if let activity = viewModel.writingAgent?.executor.activity {
            AiRunningChip(label: activity) { viewModel.writingAgent?.executor.cancel() }
                .padding(.top, chipTopPadding)
                .transition(.move(edge: .top).combined(with: .opacity))
        }
    }

    private var chipTopPadding: CGFloat { viewModel.isSearchVisible ? InDocumentSearchBar.height + 8 : 8 }

    /// The dialogs and the error of the writing agent, and the image picker it opens.
    private func writingAgentDialogs(_ content: some View) -> some View {
        content
            .sheet(
                isPresented: Binding(
                    get: { viewModel.writingAgent?.state.folderDialog != nil },
                    set: { if !$0 { viewModel.writingAgent?.dismissFolderDialog() } }
                )
            ) {
                if let agent = viewModel.writingAgent, let dialog = agent.state.folderDialog {
                    FolderSuggestionDialog(controller: agent, dialog: dialog)
                        .wrSheetSize(width: 420, height: 380)
                }
            }
            .sheet(
                isPresented: Binding(
                    get: { viewModel.writingAgent?.state.tagDialog != nil },
                    set: { if !$0 { viewModel.writingAgent?.dismissTagDialog() } }
                )
            ) {
                if let agent = viewModel.writingAgent, let dialog = agent.state.tagDialog {
                    TagSuggestionDialog(controller: agent, dialog: dialog)
                        .wrSheetSize(width: 440, height: 440)
                }
            }
            .photosPicker(isPresented: $showAgentImagePicker, selection: $agentImageItem, matching: .images)
            .onChange(of: agentImageItem) {
                if let item = agentImageItem {
                    addImage(item)
                    agentImageItem = nil
                }
            }
            .alert(
                "Could not apply the suggestion",
                isPresented: Binding(
                    get: { viewModel.writingAgent?.executor.error != nil },
                    set: { if !$0 { viewModel.writingAgent?.executor.error = nil } }
                )
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.writingAgent?.executor.error ?? "")
            }
    }

    /// The keyboard shortcuts, the navigation bar and its toolbar.
    private func chrome(_ content: some View) -> some View {
        content
            .background { keyboardShortcuts }
            .navigationTitle(viewModel.hasLoaded ? viewModel.title : fallbackTitle)
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    TitleView(
                        title: viewModel.hasLoaded ? viewModel.title : fallbackTitle,
                        isLocked: viewModel.isLocked,
                        isFavorite: viewModel.isFavorite,
                        isPublished: viewModel.isPublished
                    )
                }
                if viewModel.hasLoaded {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            showMenu = true
                        } label: {
                            Label("More", systemImage: "ellipsis")
                        }
                        .accessibilityIdentifier("editor.more")
                    }
                }
            }
            #if os(iOS)
            // The side options of landscape replace the navigation bar, back button included.
            .toolbar(isWideLayout ? .hidden : .automatic, for: .navigationBar)
            #endif
            .animation(.snappy, value: isWideLayout)
    }

    /// The sheets of the menu, publishing, presentations and the AI, and the premium alert.
    private func sheets(_ content: some View) -> some View {
        content
            .sheet(isPresented: $showMenu) {
                NoteMenuSheet(
                    viewModel: viewModel,
                    onPublishClick: publishClick,
                    onDelete: deleteDocument,
                    onPresentationsClick: { showPresentations = true },
                    rootTitle: rootTitle
                )
                    .wrSheetSize(width: 440, height: 560)
            }
            .sheet(isPresented: $showPublish) {
                PublishSheet(viewModel: viewModel)
                    .wrSheetSize(width: 440, height: 400)
            }
            .sheet(isPresented: $showPresentations) {
                if let presentations = viewModel.presentations {
                    PresentationsSheet(viewModel: presentations, onOpen: openPresentation)
                        .wrSheetSize(width: 440, height: 480)
                }
            }
            #if os(iOS)
            .fullScreenCover(item: $presentationShown) { presentation in
                NavigationStack {
                    PresentationView(presentation: presentation)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button("Done") { presentationShown = nil }
                                    .accessibilityIdentifier("presentation.done")
                            }
                        }
                }
            }
            #endif
            .alert("Premium Feature", isPresented: $showPremium) {
                Button("OK", role: .cancel) {}
            } message: {
                Text("This feature is only available for premium users using an online workspace")
            }
            .animation(.snappy, value: viewModel.isLocked)
            #if os(iOS)
            // The editor has its own bottom menu, like the Compose app.
            .toolbar(.hidden, for: .tabBar)
            #endif
            .sheet(isPresented: $showAiDialog) {
                AiDialog(
                    cursorActions: aiCursorActions,
                    isRunning: viewModel.isAiRunning,
                    onCommand: { command, mode in viewModel.runAi(command, mode: mode) },
                    onFreeCommand: { command in viewModel.runAiCommand(command) }
                )
                .onAppear { viewModel.prewarmAi() }
                .wrSheetSize(width: 420, height: 480)
            }
            .sheet(isPresented: $showSelectedLinesAiDialog) {
                AiDialog(
                    fixedMode: .selectedLines,
                    isRunning: viewModel.isAiRunning,
                    onCommand: { command, mode in viewModel.runAi(command, mode: mode) },
                    onFreeCommand: { command in viewModel.runAiCommand(command) }
                )
                .onAppear { viewModel.prewarmAi() }
                .wrSheetSize(width: 420, height: 480)
            }
    }

    /// The alerts of the errors, and the one that asks for the link of the selected text.
    private func alerts(_ content: some View) -> some View {
        content
            // The menu sheet shows this error itself while it's open.
            .alert(
                "Something went wrong",
                isPresented: Binding(
                    get: { viewModel.menuActionError != nil && !showMenu },
                    set: { if !$0 { viewModel.menuActionError = nil } }
                )
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.menuActionError ?? "")
            }
            .alert(
                "Could not delete the document",
                isPresented: Binding(get: { viewModel.deleteError != nil }, set: { if !$0 { viewModel.deleteError = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.deleteError ?? "")
            }
            .alert(
                "Could not add the image",
                isPresented: Binding(get: { viewModel.imageError != nil }, set: { if !$0 { viewModel.imageError = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.imageError ?? "")
            }
            .alert(
                "Could not create the page",
                isPresented: Binding(get: { viewModel.linkError != nil }, set: { if !$0 { viewModel.linkError = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.linkError ?? "")
            }
            .animation(.snappy, value: viewModel.writeopiaManager.hasSelectedLines)
            .alert(
                "Add link",
                isPresented: Binding(get: { linkSelection != nil }, set: { if !$0 { linkSelection = nil } })
            ) {
                TextField("https://", text: $linkURL)
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    .keyboardType(.URL)
                    #endif
                    .autocorrectionDisabled()
                Button("Cancel", role: .cancel) {}
                Button("Add") {
                    if let selection = linkSelection, let url = Self.normalizedURL(linkURL) {
                        viewModel.writeopiaManager.setLink(url, for: selection)
                    }
                }
            }
    }

    /// The drawing editor: over the whole screen on the phones, a sheet on the Mac.
    private func drawingEditor(_ content: some View) -> some View {
        #if os(iOS)
        return content.fullScreenCover(item: $drawingTarget) { target in
            DrawingEditorView(drawing: target.drawing, defaultColor: defaultDrawingColor) { drawing in
                viewModel.saveDrawing(drawing, stepId: target.stepId)
            }
        }
        #else
        return content.sheet(item: $drawingTarget) { target in
            DrawingEditorView(drawing: target.drawing, defaultColor: defaultDrawingColor) { drawing in
                viewModel.saveDrawing(drawing, stepId: target.stepId)
            }
            .frame(minWidth: 800, minHeight: 560)
        }
        #endif
    }

    /// What happens when the screen appears, loads, changes and goes away.
    private func lifecycle(_ content: some View) -> some View {
        content
            .onReceive(NotificationCenter.default.publisher(for: .documentIconChanged)) { note in
                guard let id = note.object as? String else { return }
                viewModel.documentIconChanged(id: id, icon: note.userInfo?["icon"] as? IconInfo)
            }
            .onAppear { openEditors?.opened() }
            .onDisappear {
                LiveEditors.shared.detach(viewModel.writeopiaManager)
                openEditors?.closed()
                viewModel.editorClosed()
                // Save and send what's pending before leaving.
                Task { await viewModel.flush() }
            }
            .task {
                viewModel.writingAgentUI = EditorWritingAgentUI(
                    pickImage: { showAgentImagePicker = true },
                    openDrawing: { drawingTarget = DrawingTarget(stepId: nil, drawing: nil) }
                )
                viewModel.writeopiaManager.onDocumentLinkClick = openDocumentLink
                viewModel.writeopiaManager.onCopySelectedLines = { viewModel.copySelectedLines(to: SystemLinePasteboard()) }
                viewModel.writeopiaManager.onCutSelectedLines = {
                    withAnimation(.snappy) { viewModel.cutSelectedLines(to: SystemLinePasteboard()) }
                }
                viewModel.writeopiaManager.onLinkRequested = linkClick
                // A click on the empty space closes the side menu and clears the selection, like the
                // Compose desktop app.
                viewModel.writeopiaManager.onBackgroundClick = {
                    withAnimation(.snappy) {
                        sideTab = nil
                        viewModel.writeopiaManager.clearLineSelection()
                    }
                }
                await viewModel.open {
                    // A document that was just created has nothing yet: the title is ready to be typed.
                    if viewModel.hasLoaded, viewModel.title.isEmpty, viewModel.writeopiaManager.documentContent.count <= 1 {
                        viewModel.writeopiaManager.focusTitle()
                    }
                }
                // Loaded and merged with the cloud: Claude Code can write into it now, unless the
                // screen went away meanwhile.
                guard !Task.isCancelled else { return }
                openFinished = true
                attachToClaudeCode()
                await viewModel.loadPublishState()
            }
            .onChange(of: viewModel.writeopiaManager.changeCount) {
                viewModel.documentChanged()
            }
            // A load that failed and was tried again: the editor shows the document now.
            .onChange(of: viewModel.hasLoaded) { _, loaded in
                if loaded, openFinished { attachToClaudeCode() }
            }
            // AI mode starts: the suggestions and offers of the writing agent go away.
            .onChange(of: viewModel.writeopiaManager.isInputLocked) { _, locked in
                if locked { viewModel.writingAgent?.dismiss() }
            }
    }
}
extension NoteEditorView {
    /// Lets Claude Code write into this editor, once its document is shown.
    fileprivate func attachToClaudeCode() {
        guard viewModel.hasLoaded else { return }
        LiveEditors.shared.attach(
            documentId: viewModel.documentId,
            manager: viewModel.writeopiaManager,
            tagger: viewModel
        )
    }
}

/// The screen's side of the writing agent: the image picker and the drawing editor.
private final class EditorWritingAgentUI: WritingAgentUI {
    private let onPickImage: () -> Void
    private let onOpenDrawing: () -> Void

    init(pickImage: @escaping () -> Void, openDrawing: @escaping () -> Void) {
        onPickImage = pickImage
        onOpenDrawing = openDrawing
    }

    func pickImage() { onPickImage() }
    func openDrawing() { onOpenDrawing() }
}

/// A drawing being created (`stepId == nil`) or edited.
private struct DrawingTarget: Identifiable {
    let id = UUID()
    let stepId: String?
    let drawing: DrawingData?
}

/// Title of the navigation bar, with the lock, favorite and published marks of the Compose top bar.
private struct TitleView: View {
    let title: String
    let isLocked: Bool
    let isFavorite: Bool
    let isPublished: Bool

    var body: some View {
        HStack(spacing: 6) {
            Text(title.isEmpty ? "Untitled" : title)
                .font(.headline)
                .lineLimit(1)
            if isLocked {
                Image(systemName: "lock.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .accessibilityLabel("Locked")
            }
            if isFavorite {
                Image(systemName: "heart.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .accessibilityLabel("Favorite")
            }
            if isPublished {
                Image(systemName: "globe")
                    .font(.caption)
                    .foregroundStyle(WrColors.accent)
                    .accessibilityLabel("Published")
            }
        }
        #if os(macOS)
        // The Mac toolbar draws a bubble around the item; the title needs room inside it.
        .padding(.horizontal, 12)
        .padding(.vertical, 2)
        #endif
    }
}

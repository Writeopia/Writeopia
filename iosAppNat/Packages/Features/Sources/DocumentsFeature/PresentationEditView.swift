import SwiftUI
import WrData
import WrDesign
import WrModels

/// The texts of a presentation made by the cloud AI, one card per slide, opened with "Edit" in
/// the menu of its card. "Update" republishes the page at the same link: only the texts change,
/// never its design.
struct PresentationEditView: View {
    @State private var viewModel: PresentationEditViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var confirmsDiscard = false

    init(presentation: WebPresentation, api: WebPresentationEditing) {
        _viewModel = State(initialValue: PresentationEditViewModel(presentation: presentation, api: api))
    }

    var body: some View {
        NavigationStack {
            content
                .background(WrColors.background)
                .navigationTitle("Edit presentation")
                .toolbarTitleDisplayMode(.inline)
                .toolbar { toolbar }
        }
        .task { await viewModel.load() }
        .interactiveDismissDisabled(viewModel.hasChanges || viewModel.isBusy)
        .modifier(SlideChangeDialogs(viewModel: viewModel))
        .confirmationDialog("Discard your changes?", isPresented: $confirmsDiscard, titleVisibility: .visible) {
            Button("Discard", role: .destructive) { dismiss() }
            Button("Keep editing", role: .cancel) {}
        }
        .wrSheetSize(width: 620, height: 680)
    }

    @ViewBuilder
    private var content: some View {
        switch viewModel.phase {
        case .loading:
            message { ProgressView("Loading the texts…") }
        case .notEditable:
            message { Text(PresentationEditViewModel.notEditableMessage).multilineTextAlignment(.center) }
        case .failed:
            message {
                VStack(spacing: 12) {
                    Text(viewModel.error ?? PresentationEditViewModel.updateFailedMessage).multilineTextAlignment(.center)
                    Button("Try again") { Task { await viewModel.load() } }
                }
            }
        case .editing:
            slidesList
        }
    }

    private var slidesList: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                SlideChangeProgressRow(progress: viewModel.slideChange)
                PresentationEditStatus(viewModel: viewModel) { url in openURL(url) }
                AddSlideButton(enabled: !viewModel.isBusy) { viewModel.askAddSlide(after: -1) }
                ForEach($viewModel.slides) { $slide in
                    slideCard($slide)
                }
            }
            .padding()
        }
    }

    private func slideCard(_ slide: Binding<WebPresentationSlide>) -> some View {
        let index = viewModel.slides.firstIndex { $0.id == slide.wrappedValue.id } ?? 0
        return VStack(spacing: 8) {
            PresentationSlideCard(
                number: index + 1,
                slide: slide,
                enabled: !viewModel.isBusy,
                canRemove: viewModel.slides.count > 1,
                onRemove: { viewModel.askRemoveSlide(index) },
                onChange: viewModel.textChanged
            )
            AddSlideButton(enabled: !viewModel.isBusy) { viewModel.askAddSlide(after: index) }
        }
    }

    private func message<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        content()
            .foregroundStyle(WrColors.textLighter)
            .padding(32)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button(viewModel.hasChanges ? "Cancel" : "Done") {
                if viewModel.hasChanges { confirmsDiscard = true } else { dismiss() }
            }
        }
        ToolbarItem(placement: .confirmationAction) {
            Button(viewModel.isSending ? "Updating…" : "Update") {
                Task { await viewModel.update() }
            }
            .disabled(!viewModel.canUpdate)
            .accessibilityIdentifier("presentationEdit.update")
        }
    }
}

/// The confirmation of the last update (with "Open") or its error, above the slides.
private struct PresentationEditStatus: View {
    let viewModel: PresentationEditViewModel
    let open: (URL) -> Void

    var body: some View {
        if let error = viewModel.error {
            Text(error)
                .font(.callout)
                .foregroundStyle(.red)
        } else if viewModel.updated != nil {
            HStack {
                Text(PresentationEditViewModel.updatedMessage)
                    .font(.callout)
                    .foregroundStyle(WrColors.textLight)
                Spacer()
                if let url = viewModel.url {
                    Button("Open") { open(url) }
                }
            }
        }
    }
}

/// While the AI adds or removes a slide: what it is doing.
private struct SlideChangeProgressRow: View {
    let progress: PresentationEditViewModel.SlideChangeProgress?

    var body: some View {
        if let progress {
            HStack(spacing: 10) {
                ProgressView().controlSize(.small)
                Text(progress.text)
                    .font(.callout)
                    .foregroundStyle(WrColors.textLight)
            }
            .padding(.bottom, 4)
        }
    }
}

/// The "+" between two slides: the AI adds one there.
private struct AddSlideButton: View {
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label("Add a slide here", systemImage: "plus")
                .font(.callout)
        }
        .buttonStyle(.borderless)
        .disabled(!enabled)
        .frame(maxWidth: .infinity)
    }
}

/// The dialog of the "+" (what the new slide says) and the confirmation of the "−".
private struct SlideChangeDialogs: ViewModifier {
    @Bindable var viewModel: PresentationEditViewModel
    @State private var instruction = ""

    private var addTitle: String {
        guard let after = viewModel.addingAfter else { return "" }
        return after < 0 ? "Add a first slide" : "Add a slide after slide \(after + 1)"
    }

    private var removeTitle: String {
        viewModel.removing.map { "Remove slide \($0 + 1)?" } ?? ""
    }

    private var isAdding: Binding<Bool> {
        Binding(get: { viewModel.addingAfter != nil }, set: { if !$0 { viewModel.addingAfter = nil } })
    }

    private var isRemoving: Binding<Bool> {
        Binding(get: { viewModel.removing != nil }, set: { if !$0 { viewModel.removing = nil } })
    }

    func body(content: Content) -> some View {
        content
            .alert(addTitle, isPresented: isAdding) {
                TextField("Leave empty to let the AI choose", text: $instruction, axis: .vertical)
                    .lineLimit(3...6)
                    .onChange(of: instruction) {
                        if instruction.count > PresentationEditViewModel.maxInstructionLength {
                            instruction = String(instruction.prefix(PresentationEditViewModel.maxInstructionLength))
                        }
                    }
                Button("Add slide") {
                    let text = instruction
                    instruction = ""
                    Task { await viewModel.addSlide(instruction: text) }
                }
                Button("Cancel", role: .cancel) {
                    instruction = ""
                    viewModel.cancelSlideChange()
                }
            } message: {
                Text("Say what the new slide should show. The AI writes it in the style of the others.")
            }
            .alert(removeTitle, isPresented: isRemoving) {
                Button("Remove", role: .destructive) { Task { await viewModel.removeSlide() } }
                Button("Cancel", role: .cancel) { viewModel.cancelSlideChange() }
            } message: {
                Text("The AI takes the slide out of the page and republishes it at the same link.")
            }
    }
}

/// One slide: "Slide N" with its "−", and a multi-line field per text.
private struct PresentationSlideCard: View {
    let number: Int
    @Binding var slide: WebPresentationSlide
    let enabled: Bool
    let canRemove: Bool
    let onRemove: () -> Void
    let onChange: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Slide \(number)")
                    .font(.headline)
                    .foregroundStyle(WrColors.textLight)
                Spacer()
                if canRemove {
                    Button(action: onRemove) {
                        Image(systemName: "minus.circle")
                    }
                    .buttonStyle(.borderless)
                    .disabled(!enabled)
                    .accessibilityLabel("Remove slide \(number)")
                }
            }
            ForEach($slide.fields) { $field in
                VStack(alignment: .leading, spacing: 4) {
                    Text(field.label)
                        .font(.caption)
                        .foregroundStyle(WrColors.textLighter)
                    TextField(field.label, text: $field.text, axis: .vertical)
                        .textFieldStyle(.plain)
                        .lineLimit(1...8)
                        .padding(8)
                        .background(WrColors.background, in: RoundedRectangle(cornerRadius: 8))
                        .disabled(!enabled)
                        .onChange(of: field.text) { onChange() }
                }
            }
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 14))
    }
}

import SwiftUI
import WrData
import WrDesign
import WrModels

/// The slides of a presentation made by the cloud AI, one card per slide, opened with "Edit" in
/// the menu of its card. "+" adds a slide (with how it should look) and "−" removes one, only on
/// the screen; "Update" sends every change at once and republishes the page at the same link.
/// With slides added or removed the AI works in the background (an AI task) and the sheet closes.
struct PresentationEditView: View {
    @State private var viewModel: PresentationEditViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var confirmsDiscard = false

    init(presentation: WebPresentation, api: WebPresentationEditing, aiTasks: AiTasks) {
        _viewModel = State(initialValue: PresentationEditViewModel(presentation: presentation, api: api, aiTasks: aiTasks))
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
        .overlay { UpdatingOverlay(progress: viewModel.progress) }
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
        case .aiWorking:
            message {
                VStack(spacing: 12) {
                    ProgressView()
                    Text(PresentationEditViewModel.aiWorkingMessage).multilineTextAlignment(.center)
                }
            }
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
                if viewModel.showsBackgroundHint {
                    Text(PresentationEditViewModel.backgroundHint)
                        .font(.caption)
                        .foregroundStyle(WrColors.textLighter)
                }
                PresentationEditStatus(viewModel: viewModel) { url in openURL(url) }
                AddSlidePlace(viewModel: viewModel, after: -1)
                ForEach($viewModel.slides) { $slide in
                    slideCard($slide)
                }
            }
            .padding()
        }
    }

    private func slideCard(_ slide: Binding<EditableSlide>) -> some View {
        let index = viewModel.slides.firstIndex { $0.id == slide.wrappedValue.id } ?? 0
        return VStack(spacing: 8) {
            PresentationSlideCard(
                number: index + 1,
                slide: slide,
                enabled: !viewModel.isBusy,
                canRemove: viewModel.slides.count > 1,
                onRemove: { viewModel.removeSlide(index) },
                onChange: viewModel.textChanged
            )
            AddSlidePlace(viewModel: viewModel, after: index)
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
            .disabled(viewModel.isBusy)
        }
        ToolbarItem(placement: .confirmationAction) {
            Button("Update") {
                Task {
                    await viewModel.update()
                    if viewModel.sentInBackground { dismiss() }
                }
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

/// While "Update" runs: a modal over the screen that can't be dismissed, saying what is happening.
private struct UpdatingOverlay: View {
    let progress: String?

    var body: some View {
        if let progress {
            ZStack {
                Color.black.opacity(0.25).ignoresSafeArea()
                VStack(spacing: 16) {
                    Text("Updating the presentation")
                        .font(.headline)
                    ProgressView()
                        .controlSize(.large)
                    Text(progress)
                        .font(.callout)
                        .foregroundStyle(WrColors.textLight)
                        .multilineTextAlignment(.center)
                }
                .padding(28)
                .frame(minWidth: 260, maxWidth: 360)
                .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 16))
            }
            .accessibilityAddTraits(.isModal)
        }
    }
}

/// The "+" between two slides.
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

/// The "+" after the slide `after` (-1: before the first), or, once pressed, the box in its place
/// to say how the new slide should look.
private struct AddSlidePlace: View {
    let viewModel: PresentationEditViewModel
    let after: Int

    var body: some View {
        if viewModel.addingAfter == after {
            NewSlideBox(viewModel: viewModel, after: after)
        } else {
            AddSlideButton(enabled: !viewModel.isBusy) { viewModel.askAddSlide(after: after) }
        }
    }
}

/// How a new slide should look: three lines tall at first, growing with the text.
private struct InstructionField: View {
    @Binding var text: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("How should the slide look?")
                .font(.caption)
                .foregroundStyle(WrColors.textLighter)
            TextField("What it shows and how. Leave empty to let the AI choose.", text: $text, axis: .vertical)
                .textFieldStyle(.plain)
                .lineLimit(3...)
                .padding(8)
                .background(WrColors.background, in: RoundedRectangle(cornerRadius: 8))
                .onChange(of: text) {
                    if text.count > PresentationEditViewModel.maxInstructionLength {
                        text = String(text.prefix(PresentationEditViewModel.maxInstructionLength))
                    }
                }
        }
    }
}

/// Where the "+" was pressed: how the new slide should look. "Add slide" puts it in the list; the
/// AI writes it only when the person presses "Update".
private struct NewSlideBox: View {
    let viewModel: PresentationEditViewModel
    let after: Int
    @State private var instruction = ""
    @FocusState private var focused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(after < 0 ? "New first slide" : "New slide after slide \(after + 1)")
                .font(.headline)
                .foregroundStyle(WrColors.textLight)
            InstructionField(text: $instruction)
                .focused($focused)
            HStack {
                Spacer()
                Button("Cancel") { viewModel.cancelAddSlide() }
                    .buttonStyle(.borderless)
                Button("Add slide") { viewModel.addSlide(instruction: instruction) }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("presentationEdit.addSlide")
            }
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 14))
        .onAppear { focused = true }
    }
}

/// One slide: "Slide N" with its "−", then its texts, or, for a new slide, how it should look.
private struct PresentationSlideCard: View {
    let number: Int
    @Binding var slide: EditableSlide
    let enabled: Bool
    let canRemove: Bool
    let onRemove: () -> Void
    let onChange: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            header
            if slide.isNew {
                NewSlideFields(instruction: instructionBinding, enabled: enabled)
            } else {
                ForEach($slide.fields) { $field in
                    SlideFieldEditor(field: $field, enabled: enabled, onChange: onChange)
                }
            }
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 14))
    }

    private var instructionBinding: Binding<String> {
        Binding(get: { slide.instruction ?? "" }, set: { slide.instruction = $0; onChange() })
    }

    private var header: some View {
        HStack {
            Text(slide.isNew ? "Slide \(number) · new" : "Slide \(number)")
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
    }
}

/// The body of a new slide's card: how it should look, and when it gets written.
private struct NewSlideFields: View {
    @Binding var instruction: String
    let enabled: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            InstructionField(text: $instruction)
                .disabled(!enabled)
            Text("The AI writes this slide when you press Update.")
                .font(.caption)
                .foregroundStyle(WrColors.textLighter)
        }
    }
}

/// One text of a slide, in a field that grows with it.
private struct SlideFieldEditor: View {
    @Binding var field: WebPresentationField
    let enabled: Bool
    let onChange: () -> Void

    var body: some View {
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

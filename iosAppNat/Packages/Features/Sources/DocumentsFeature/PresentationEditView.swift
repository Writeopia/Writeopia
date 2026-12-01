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
        .interactiveDismissDisabled(viewModel.hasChanges)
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
            LazyVStack(alignment: .leading, spacing: 16) {
                PresentationEditStatus(viewModel: viewModel) { url in openURL(url) }
                ForEach($viewModel.slides) { $slide in
                    PresentationSlideCard(
                        number: (viewModel.slides.firstIndex { $0.id == slide.id } ?? 0) + 1,
                        slide: $slide,
                        onChange: viewModel.textChanged
                    )
                }
            }
            .padding()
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

/// One slide: "Slide N" and a multi-line field per text.
private struct PresentationSlideCard: View {
    let number: Int
    @Binding var slide: WebPresentationSlide
    let onChange: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Slide \(number)")
                .font(.headline)
                .foregroundStyle(WrColors.textLight)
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
                        .onChange(of: field.text) { onChange() }
                }
            }
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 14))
    }
}

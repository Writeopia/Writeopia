import SwiftUI
import WrData
import WrDesign
import WrModels

/// The presentations of the document, opened from the menus: the ones generated before, and a
/// button that asks the AI for a new one.
struct PresentationsSheet: View {
    let viewModel: PresentationsViewModel
    /// Shows a presentation: a window on the Mac, full screen on the phones.
    let onOpen: (Presentation) -> Void
    @Environment(\.dismiss) private var dismiss
    /// The presentation whose deletion waits for a confirmation.
    @State private var deleting: Presentation?
    /// The published page whose unpublishing waits for a confirmation.
    @State private var unpublishing: WebPresentation?
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            WrSheetList {
                Section("Presentations") {
                    if viewModel.presentations.isEmpty, viewModel.published.isEmpty, !viewModel.isLoading {
                        if viewModel.publishesOnWeb {
                            Text("No presentations yet. Create one and the AI writes the slides from this document and publishes them as a web page, with a link anyone can open.")
                                .foregroundStyle(.secondary)
                        } else {
                            Text("No presentations yet. Create one and the AI writes the slides from this document.")
                                .foregroundStyle(.secondary)
                        }
                    }
                    ForEach(viewModel.presentations) { presentation in
                        row(presentation)
                    }
                }

                if !viewModel.published.isEmpty {
                    Section {
                        ForEach(viewModel.published) { presentation in
                            publishedRow(presentation)
                        }
                    } header: {
                        Text("Published on the web")
                    } footer: {
                        Text("Anyone with the link can open them. They show in the documents menu too.")
                    }
                }

                Section {
                    if viewModel.isGenerating {
                        HStack(spacing: 12) {
                            ProgressView()
                                .controlSize(.small)
                            Text("The AI is writing the slides…")
                            Spacer()
                            Button("Cancel") { viewModel.cancel() }
                                .accessibilityIdentifier("presentations.cancel")
                        }
                    } else {
                        WrSheetRow("Create new presentation", systemImage: "sparkles", tint: WrColors.accent) {
                            generate()
                        }
                        .accessibilityIdentifier("presentations.create")
                    }
                }
            }
            .navigationTitle("Presentations")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .task { await viewModel.load() }
            .confirmationDialog(
                "Delete this presentation?",
                isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
                titleVisibility: .visible,
                presenting: deleting
            ) { presentation in
                Button("Delete presentation", role: .destructive) {
                    Task { await viewModel.delete(presentation) }
                }
            } message: { presentation in
                Text("\"\(presentation.title)\" will be removed from this device. This can't be undone.")
            }
            .confirmationDialog(
                "Unpublish this presentation?",
                isPresented: Binding(get: { unpublishing != nil }, set: { if !$0 { unpublishing = nil } }),
                titleVisibility: .visible,
                presenting: unpublishing
            ) { presentation in
                Button("Unpublish", role: .destructive) {
                    Task { await viewModel.unpublish(presentation) }
                }
            } message: { presentation in
                Text("The link of \"\(presentation.title)\" will stop working for everyone who has it.")
            }
            .alert(
                viewModel.isGenerating || viewModel.lastActionWasGenerate ? "Could not create the presentation" : "Could not load the presentations",
                isPresented: Binding(get: { viewModel.error != nil }, set: { if !$0 { viewModel.error = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(viewModel.error ?? "")
            }
        }
        .presentationDetents([.medium, .large])
        .tint(WrColors.accent)
    }

    /// A presentation: its title and date open it, the trash at the end deletes it.
    private func row(_ presentation: Presentation) -> some View {
        HStack(spacing: 12) {
            Button {
                open(presentation)
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "play.rectangle")
                        .frame(width: 22)
                    Text(verbatim: presentation.title)
                    Spacer()
                    Text(subtitle(of: presentation))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .foregroundStyle(WrColors.textLight)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("presentations.item")

            Button {
                deleting = presentation
            } label: {
                Image(systemName: "trash")
                    .foregroundStyle(.red)
                    .frame(width: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("Delete presentation")
            .accessibilityLabel("Delete presentation")
            .accessibilityIdentifier("presentations.delete")
        }
        .contextMenu {
            Button("Delete", systemImage: "trash", role: .destructive) {
                deleting = presentation
            }
        }
    }

    /// A page published on the web (by the cloud AI or Claude Code): the title opens it in the browser, then its link can be
    /// copied or the page taken down.
    private func publishedRow(_ presentation: WebPresentation) -> some View {
        HStack(spacing: 12) {
            Button {
                if let url = URL(string: presentation.url) { openURL(url) }
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "globe")
                        .frame(width: 22)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: presentation.title)
                        Text(verbatim: presentation.url)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                    Spacer()
                }
                .foregroundStyle(WrColors.textLight)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("presentations.published")

            Button {
                copyLink(presentation.url)
            } label: {
                Image(systemName: "link")
                    .frame(width: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("Copy link")
            .accessibilityLabel("Copy link")

            Button {
                unpublishing = presentation
            } label: {
                Image(systemName: "trash")
                    .foregroundStyle(.red)
                    .frame(width: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("Unpublish presentation")
            .accessibilityLabel("Unpublish presentation")
            .accessibilityIdentifier("presentations.unpublish")
        }
    }

    private func copyLink(_ url: String) {
        #if os(macOS)
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(url, forType: .string)
        #else
        UIPasteboard.general.string = url
        #endif
    }

    private func subtitle(of presentation: Presentation) -> String {
        let date = Date(timeIntervalSince1970: TimeInterval(presentation.createdAt) / 1000)
        let slides = String(localized: "\(presentation.slides.count) slides")
        return "\(slides) · \(date.formatted(date: .abbreviated, time: .shortened))"
    }

    /// The generation goes on if the sheet closes meanwhile: the view model outlives it. A web
    /// page opens in the browser and stays listed here, with its link.
    private func generate() {
        Task {
            if viewModel.publishesOnWeb {
                if let page = await viewModel.generateWebPage(), let url = URL(string: page.url) {
                    openURL(url)
                }
            } else if let presentation = await viewModel.generate() {
                open(presentation)
            }
        }
    }

    private func open(_ presentation: Presentation) {
        dismiss()
        onOpen(presentation)
    }
}

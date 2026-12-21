import SwiftUI
import WrData
import WrDesign
import WrModels

/// The presentation of the document, opened from the menus: the cloud AI writes a slide deck and
/// publishes it as a web page, which then lives in the documents menu.
struct PresentationsSheet: View {
    let viewModel: PresentationsViewModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            WrSheetList {
                Section {
                    Text("The AI writes a slide deck of this document and publishes it as a web page. It shows in the documents menu, in the folder of this document, and anyone with the link can open it.")
                        .foregroundStyle(.secondary)
                }

                if let created = viewModel.created {
                    Section {
                        createdRow(created)
                    }
                }

                Section {
                    generateRow
                }
            }
            .navigationTitle("Presentation")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .alert(
                "Could not create the presentation",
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

    @ViewBuilder
    private var generateRow: some View {
        if viewModel.isGenerating {
            HStack(spacing: 12) {
                ProgressView()
                    .controlSize(.small)
                Text(verbatim: viewModel.stage ?? WebPresentationJob.stageText(WebPresentationJob.Status.queued))
                Spacer()
                Button("Cancel") { viewModel.cancel() }
                    .accessibilityIdentifier("presentations.cancel")
                // Only closes the sheet: the view model goes on (on iOS 26, also once the person
                // leaves the app).
                Button("Do in background") { dismiss() }
                    .accessibilityIdentifier("presentations.inBackground")
            }
        } else {
            WrSheetRow("Create presentation", systemImage: "sparkles", tint: WrColors.accent) {
                generate()
            }
            .accessibilityIdentifier("presentations.create")
        }
    }

    /// The page just published: the title opens it in the browser, the link can be copied.
    private func createdRow(_ presentation: WebPresentation) -> some View {
        HStack(spacing: 12) {
            Button {
                open(presentation)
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

    private func open(_ presentation: WebPresentation) {
        if let url = URL(string: presentation.url) { openURL(url) }
    }

    /// The generation goes on if the sheet closes meanwhile: the view model outlives it. The page
    /// opens in the browser and stays here, with its link.
    private func generate() {
        Task {
            if let page = await viewModel.generate() {
                open(page)
            }
        }
    }
}

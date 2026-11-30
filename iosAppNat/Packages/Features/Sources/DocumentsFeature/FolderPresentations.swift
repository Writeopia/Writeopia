import Foundation
import Observation
import SwiftUI
import WrData
import WrDesign
import WrModels

/// The presentations Claude Code published (web pages) that the documents menu of a folder shows
/// as cards. They live on the backend only, so outside an online workspace there are none. A
/// presentation whose folder is gone shows at the top level, so it can't get lost. Mirrors
/// `FolderPresentations.kt` of the Compose app.
@Observable
final class FolderPresentationsModel {
    private(set) var presentations: [WebPresentation] = []
    var error: String?

    /// The folder shown; nil where no presentation belongs (favorites, tags).
    @ObservationIgnored let folderId: String?
    @ObservationIgnored private let publisher: WebPresentationPublishing?
    @ObservationIgnored private let folderExists: (String) async -> Bool

    init(folderId: String?, publisher: WebPresentationPublishing?, folderExists: @escaping (String) async -> Bool) {
        self.folderId = folderId
        self.publisher = publisher
        self.folderExists = folderExists
    }

    /// Quiet on failure: the documents are what the menu is about.
    func load() async {
        guard let folderId, let publisher else {
            presentations = []
            return
        }
        guard let all = try? await publisher.workspacePresentations() else { return }
        var shown: [WebPresentation] = []
        for presentation in all {
            if presentation.folderId == folderId {
                shown.append(presentation)
            } else if folderId == WebPresentation.rootFolder, !(await folderExists(presentation.folderId)) {
                // At the top level: the ones whose folder was deleted too.
                shown.append(presentation)
            }
        }
        presentations = shown
    }

    /// Takes the page down: its link stops working for everyone.
    func unpublish(_ presentation: WebPresentation) async {
        guard let publisher else { return }
        do {
            try await publisher.unpublish(id: presentation.id)
            presentations.removeAll { $0.id == presentation.id }
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// A presentation Claude Code wrote as a web page and published, among the documents of its
/// folder: a click opens it in the browser, the "…" menu (and the context menu) copies its link
/// or takes it down after a confirmation. Mirrors `PresentationCard` of the Compose app.
struct PresentationCard: View {
    let presentation: WebPresentation
    var style: ItemCard.Style = .grid
    let onUnpublish: () -> Void
    @Environment(\.openURL) private var openURL
    @State private var confirmsUnpublish = false

    var body: some View {
        Button(action: open) {
            Group {
                if style == .row { row } else { card }
            }
            .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 12))
        .overlay(alignment: .topTrailing) {
            if style != .row { menu.padding(8) }
        }
        .contextMenu { menuItems }
        .confirmationDialog(
            "Unpublish this presentation?",
            isPresented: $confirmsUnpublish,
            titleVisibility: .visible
        ) {
            Button("Unpublish", role: .destructive, action: onUnpublish)
        } message: {
            Text("The link of \"\(presentation.title)\" will stop working for everyone who has it.")
        }
        .accessibilityIdentifier("folder.presentation")
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 10) {
            icon
            Text(verbatim: presentation.title.isEmpty ? "Untitled presentation" : presentation.title)
                .font(.headline)
                .foregroundStyle(WrColors.textLight)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
            Text("Presentation · on the web")
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
        .padding(16)
        .padding(.trailing, 20)
        .frame(maxWidth: .infinity, minHeight: style == .grid ? CardSize.minHeight : nil, alignment: .topLeading)
    }

    private var row: some View {
        HStack(spacing: 12) {
            icon
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: presentation.title.isEmpty ? "Untitled presentation" : presentation.title)
                    .foregroundStyle(WrColors.textLight)
                    .lineLimit(1)
                Text("Presentation · on the web")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            menu
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var icon: some View {
        Image(systemName: "play.rectangle.fill")
            .font(.title3)
            .foregroundStyle(WrColors.accent)
            .frame(width: 40, height: 40)
            .background(WrColors.accent.opacity(0.15), in: RoundedRectangle(cornerRadius: 10))
    }

    private var menu: some View {
        Menu {
            menuItems
        } label: {
            Image(systemName: "ellipsis")
                .foregroundStyle(WrColors.textLight)
                .frame(width: 28, height: 28)
                .contentShape(Rectangle())
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .menuIndicator(.hidden)
        .fixedSize()
        .accessibilityLabel("Presentation options")
    }

    @ViewBuilder
    private var menuItems: some View {
        Button("Open in the browser", systemImage: "safari", action: open)
        Button("Copy link", systemImage: "link") { copy(presentation.url) }
        Button("Unpublish", systemImage: "trash", role: .destructive) { confirmsUnpublish = true }
    }

    private func open() {
        if let url = URL(string: presentation.url) { openURL(url) }
    }

    private func copy(_ url: String) {
        #if os(macOS)
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(url, forType: .string)
        #else
        UIPasteboard.general.string = url
        #endif
    }
}

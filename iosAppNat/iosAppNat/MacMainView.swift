#if os(macOS)
import AppKit
import ClaudeCodeFeature
import DocumentsFeature
import SearchFeature
import SettingsFeature
import SwiftUI
import WrDesign
import WriteopiaUI
import WrModels
import WrSession

/// One tab of the Mac window: the side menu of the landscape layout as the sidebar, and the
/// documents, search or settings in the detail column, like the desktop app in Compose. The
/// window draws only the active tab (`MacTabsView`); its state lives in `MacTab`.
struct MacMainView: View {
    let tab: MacTab
    let tabs: MacTabs
    /// The window of the tabs, once the view is in it.
    let window: NSWindow?
    @Environment(AppSession.self) private var session
    @Environment(\.appearsActive) private var appearsActive

    private var router: DocumentsRouter { tab.router }

    var body: some View {
        @Bindable var tab = tab
        NavigationSplitView {
            SideGlobalMenu(selection: $tab.selection, router: router, fixedWidth: false)
                .navigationSplitViewColumnWidth(min: 220, ideal: 234, max: 320)
        } detail: {
            Group {
                switch tab.selection {
                case .documents:
                    DocumentsRootView(router: router)
                case .search:
                    SearchRootView()
                case .settings:
                    SettingsRootView { document in
                        router.reset()
                        tab.selection = .documents
                        router.open(document: document)
                    }
                }
            }
            // The documents' screens place the tabs themselves (`toolbarTabs`); search and
            // settings have no stack to push over them.
            .toolbar {
                if tab.selection != .documents {
                    ToolbarTabsItem { AnyView(MacToolbarTabs(tabs: tabs)) }
                }
            }
        }
        .environment(\.openEditors, tab.openEditors)
        .environment(\.isWideLayout, true)
        .environment(\.toolbarTabs) { [tabs] in AnyView(MacToolbarTabs(tabs: tabs)) }
        .environment(\.searchFocusRequest, tab.searchFocusRequests)
        .environment(\.openInNewTab) { place in openTab(place) }
        .background { searchShortcut }
        // Claude Code at work: the banner with the button to stop it, over everything.
        .overlay(alignment: .top) { ClaudeCodeAiModeBanner() }
        .task { await applyPlace() }
        // The tab the person moved to (or the window they came back to) is where Claude Code
        // looks: its folder, its editor, its navigation.
        .onChange(of: appearsActive, initial: true) { _, active in
            if active { takeFront() }
        }
        .onChange(of: router.place, initial: true) { _, _ in registerTab() }
        // Only the documents screen shows the router's document: search and settings show none.
        .onChange(of: tab.selection) { _, _ in registerTab() }
        .onChange(of: window) { _, _ in registerTab() }
    }

    // MARK: - Tabs

    /// The place the tab was opened or restored on, once.
    private func applyPlace() async {
        await tab.applyPendingPlace(session: session)
        if tab.byClaude {
            tab.byClaude = false
            takeFront()
        }
    }

    /// The document this tab shows, for Claude Code to come to it instead of opening it again:
    /// only while the documents screen is selected, since search and settings hide it.
    private func registerTab() {
        let documentId = tab.selection == .documents ? router.shownDocumentId : nil
        OpenTabs.shared.update(tab: tab.id, tabs: tabs, window: window, documentId: documentId)
    }

    /// A new tab of this window, on `place`.
    private func openTab(_ place: TabPlace, byClaude: Bool = false) {
        tabs.open(place, byClaude: byClaude)
    }

    /// This tab is the one in front: Claude Code works with it.
    private func takeFront() {
        connectClaudeCode()
        LiveEditors.shared.bringToFront(owner: tab.openEditors)
    }

    /// Claude Code writes through the session, and shows the documents it writes into, so the
    /// person watches the text being typed. It works in a tab of its own, unless it writes into
    /// the document this tab shows; a document open in another tab is shown there.
    private func connectClaudeCode() {
        ClaudeCodeServer.shared.configure(session: session, appVersion: Self.appVersion)
        ClaudeCode.openDocument = { id, title in
            router.treeChanged()
            if tab.selection == .documents, router.shownDocumentId == id { return }
            if OpenTabs.shared.bringToFront(showing: id, except: tab.id) { return }
            openTab(.document(id: id, title: title), byClaude: true)
        }
        ClaudeCode.openFolder = { folder in
            router.treeChanged()
            // The default parent at once, before the new tab is up and takes over.
            ClaudeCode.currentFolderId = { folder.id }
            openTab(.folder(id: folder.id), byClaude: true)
        }
        ClaudeCode.currentFolderId = { router.shownFolderId }
    }

    private static var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "mac"
    }

    /// Cmd+F opens the search from the documents menu only, like the Compose desktop app: in
    /// the editor the shortcut finds inside the document, and the other screens have no search.
    @ViewBuilder
    private var searchShortcut: some View {
        if tab.selection == .documents, !tab.openEditors.isAnyOpen {
            Button("Search") {
                tab.selection = .search
                tab.searchFocusRequests += 1
            }
            .keyboardShortcut("f", modifiers: .command)
            .opacity(0)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}
#endif

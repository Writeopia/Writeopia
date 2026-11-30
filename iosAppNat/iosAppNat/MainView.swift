import DocumentsFeature
import SearchFeature
import SettingsFeature
import SwiftUI
import WrDesign
import WrSession

/// The app once a space is open, on the v4 redesign, with one structure on every Apple
/// platform: the v4 sidebar, and the documents, search or settings beside it, like the desktop
/// app in Compose.
///
/// - Mac and iPad: the sidebar is a column with its own button to hide it; the canvas header
///   brings it back.
/// - iPhone (and an iPad window as narrow as one): the split view collapses into one stack. The
///   app opens on Home and the sidebar is one step back, like the mailboxes of Mail.
struct MainView: View {
    var body: some View {
        MainSplitView()
            #if os(iOS)
            .readsWideLayout()
            #else
            .environment(\.isWideLayout, true)
            #endif
    }
}

private struct MainSplitView: View {
    @State private var selection: MainDestination = .documents
    @State private var columnVisibility: NavigationSplitViewVisibility = .all
    /// Which column the collapsed split view shows (iPhone): Home first, the sidebar behind it.
    @State private var compactColumn: NavigationSplitViewColumn = .detail
    @State private var router = DocumentsRouter()
    @State private var openEditors = OpenEditors()
    /// Grows with every Cmd+F, so the search field takes the cursor (`searchFocusRequest`).
    @State private var searchFocusRequests = 0
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.isWideLayout) private var isWideLayout
    /// The sidebar as the person left it, while an editor in landscape takes the whole width.
    @State private var visibilityBeforeEditor: NavigationSplitViewVisibility?
    #endif

    var body: some View {
        NavigationSplitView(columnVisibility: $columnVisibility, preferredCompactColumn: $compactColumn) {
            // The column of a split view gets a compact size class of its own on the iPad, so
            // whether the sidebar is a column is decided here, from the whole window.
            AppSidebar(selection: $selection, columnVisibility: $columnVisibility, router: router, isColumn: !isCompact) {
                compactColumn = .detail
            }
            #if os(macOS)
            .navigationSplitViewColumnWidth(min: 220, ideal: WrTheme.Size.sidebar, max: 320)
            #else
            // The iPad would make it 320 pt, leaving a portrait canvas a single column of cards.
            .navigationSplitViewColumnWidth(WrTheme.Size.sidebar + WrTheme.Space.s300)
            #endif
            // The sidebar has its own button to hide it, in its title bar.
            .toolbar(removing: .sidebarToggle)
            #if os(macOS)
            .ignoresSafeArea(edges: .top)
            #else
            .toolbar(.hidden, for: .navigationBar)
            #endif
        } detail: {
            switch selection {
            case .documents:
                DocumentsRootView(router: router)
            case .search:
                SearchRootView()
            case .settings:
                SettingsRootView { document in
                    router.reset()
                    selection = .documents
                    router.open(document: document)
                }
            }
        }
        // The canvas resizes beside the sidebar, like the Mac window, instead of the sidebar
        // sliding over it in a portrait iPad.
        .navigationSplitViewStyle(.balanced)
        .environment(\.showSidebar, columnVisibility == .detailOnly && !isCompact ? showSidebar : nil)
        .environment(\.openSearch, isCompact ? openSearch : nil)
        .environment(\.openEditors, openEditors)
        .environment(\.searchFocusRequest, searchFocusRequests)
        .background { searchShortcut }
        #if os(iOS)
        // The v4 accent for the system bars of the iPhone, instead of the older magenta.
        .tint(WrTheme.Colors.accent)
        // The editor takes the whole screen in landscape, so the sidebar steps aside while one
        // is open and comes back as it was.
        .onChange(of: editorTakesWidth) { _, takesWidth in
            withAnimation(.snappy) {
                if takesWidth {
                    visibilityBeforeEditor = columnVisibility
                    columnVisibility = .detailOnly
                } else if let visibility = visibilityBeforeEditor {
                    columnVisibility = visibility
                    visibilityBeforeEditor = nil
                }
            }
        }
        #endif
    }

    /// The iPhone, or an iPad window as narrow as one: the sidebar is a screen of its own.
    private var isCompact: Bool {
        #if os(iOS)
        horizontalSizeClass == .compact
        #else
        false
        #endif
    }

    #if os(iOS)
    private var editorTakesWidth: Bool {
        !isCompact && isWideLayout && openEditors.isAnyOpen
    }
    #endif

    private var showSidebar: () -> Void {
        { withAnimation(.snappy) { columnVisibility = .all } }
    }

    private var openSearch: () -> Void {
        {
            selection = .search
            compactColumn = .detail
            searchFocusRequests += 1
        }
    }

    /// Cmd+F and Cmd+K (shown next to Search in the sidebar of the Mac) open the search from the
    /// documents menu only, like the Compose desktop app: in the editor the shortcut finds inside
    /// the document, and the other screens have no search. On the iPad they work with a keyboard.
    @ViewBuilder
    private var searchShortcut: some View {
        if selection == .documents, !openEditors.isAnyOpen {
            Button("Search", action: openSearch)
                .keyboardShortcut("f", modifiers: .command)
                .opacity(0)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            Button("Search", action: openSearch)
                .keyboardShortcut("k", modifiers: .command)
                .opacity(0)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

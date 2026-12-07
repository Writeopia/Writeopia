import SwiftUI
import WrDesign
import WrSession

/// "Choose your space": the private (offline) space or the open (connected) space, on the v4
/// design. The two cards sit side by side when the window is wide and stack when it's narrow;
/// on iPhone and iPad the whole choice always fits the first screen.
///
/// Pointing at a card highlights it and dims the other. Pointing at the private space also
/// turns the whole screen dark, "nothing ever leaves the room"; the open space keeps it light.
public struct SpaceChoiceView: View {
    public init() {}

    public var body: some View {
        SpaceChoiceLayout()
            .readsWideLayout()
    }
}

private enum HoveredSpace: Hashable {
    case none
    case privateSpace
    case openSpace
}

/// A lantern hanging above the window, like the first native version and the Compose app: only
/// its glow reaches the screen, brightest at the top and fading down, with the corners and the
/// bottom of the room in shade.
///
/// At rest it hangs in the middle, dimmed. Over the open space it brightens and swings to
/// follow the pointer, a little behind it. Over the private space the room goes dark and only
/// a narrow, faint beam is left over the card, "nothing ever leaves the room". With Reduce
/// Motion on it doesn't follow the pointer, it only changes in strength.
private struct LanternLight: View {
    let hovered: HoveredSpace
    let pointerX: CGFloat?
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            let beam = beamSize(in: size)

            ZStack(alignment: .topLeading) {
                // The shade: the room is darker away from the lantern.
                LinearGradient(
                    colors: [.black.opacity(0), .black.opacity(shade)],
                    startPoint: .top,
                    endPoint: .bottom
                )

                // The glow: an ellipse of light whose top half is above the window.
                EllipticalGradient(
                    colors: [glow.opacity(0.95), glow.opacity(0.4), glow.opacity(0)],
                    center: .center,
                    startRadiusFraction: 0,
                    endRadiusFraction: 0.5
                )
                .frame(width: beam.width, height: beam.height)
                .position(x: lanternX(in: size), y: 0)
                .blur(radius: 24)
                .opacity(intensity)
                .blendMode(colorScheme == .dark ? .plusLighter : .normal)
            }
            .frame(width: size.width, height: size.height)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// Follows the pointer while a card is hovered; in the middle otherwise.
    private func lanternX(in size: CGSize) -> CGFloat {
        guard hovered != .none, let pointerX, !reduceMotion else { return size.width / 2 }
        return min(max(pointerX, 0), size.width)
    }

    private func beamSize(in size: CGSize) -> CGSize {
        switch hovered {
        case .none: CGSize(width: size.width * 1.2, height: size.height * 1.3)
        case .openSpace: CGSize(width: size.width * 0.9, height: size.height * 1.6)
        case .privateSpace: CGSize(width: size.width * 0.45, height: size.height * 1.4)
        }
    }

    private var glow: Color {
        colorScheme == .dark ? Color(white: 0.85) : .white
    }

    private var intensity: Double {
        switch hovered {
        case .none: 0.7
        case .openSpace: 1
        case .privateSpace: 0.16
        }
    }

    /// Light mode needs the shade for the white glow to read; dark mode is mostly shade.
    private var shade: Double {
        switch (hovered, colorScheme) {
        case (.privateSpace, _): 0.45
        case (_, .dark): 0.3
        case (.openSpace, _): 0.16
        default: 0.09
        }
    }
}

private struct SpaceChoiceLayout: View {
    @Environment(AppSession.self) private var session
    @Environment(\.isWideLayout) private var isWideLayout
    @Environment(\.colorScheme) private var systemScheme
    @State private var hovered: HoveredSpace = .none
    @State private var pointerX: CGFloat?
    /// Where each card's middle is across the screen: a touch has no pointer, so the lantern
    /// swings to the card that is held.
    @State private var cardCenters: [HoveredSpace: CGFloat] = [:]

    var body: some View {
        GeometryReader { proxy in
            #if os(iOS)
            firstScreen(in: proxy.size)
            #else
            ScrollView {
                Group {
                    if isWideLayout {
                        sideBySide(.regular, header: .large)
                    } else {
                        stacked(.regular, header: .large)
                    }
                }
                .frame(maxWidth: .infinity)
                // At least the window's height, so the content sits in the middle; it scrolls
                // when the window is short.
                .frame(minHeight: proxy.size.height)
            }
            .scrollBounceBehavior(.basedOnSize)
            #endif
        }
        #if os(iOS)
        // There is no navigation bar here: a band of material under the status bar keeps the
        // scrolled title from running under the time.
        .safeAreaInset(edge: .top, spacing: 0) {
            Color.clear
                .frame(height: 0)
                .background(.ultraThinMaterial, ignoresSafeAreaEdges: .top)
                // The material keeps the system's light look; in the dark room the band goes
                // so the dark stays even.
                .opacity(hovered == .privateSpace ? 0 : 1)
        }
        // While the dark room is held the whole window goes dark, so the status bar turns
        // light with it. Hiding the bar instead would shrink the safe area on iPad and make
        // the content jump.
        .onChange(of: hovered) { _, hovered in
            ScreenColorScheme.shared.override = hovered == .privateSpace ? .dark : nil
        }
        .onDisappear { ScreenColorScheme.shared.override = nil }
        #endif
        .background {
            ZStack {
                WrTheme.Colors.bgApp
                LanternLight(hovered: hovered, pointerX: pointerX)
            }
            .ignoresSafeArea()
        }
        // Where the pointer is across the screen, so the lantern can follow it.
        .onContinuousHover(coordinateSpace: .local) { phase in
            switch phase {
            case .active(let location):
                withAnimation(.easeOut(duration: 0.6)) { pointerX = location.x }
            case .ended:
                pointerX = nil
            }
        }
        .wrV4()
        // The room goes dark while the pointer is on the private space.
        .environment(\.colorScheme, hovered == .privateSpace ? .dark : systemScheme)
        .animation(.easeInOut(duration: 0.35), value: hovered)
    }

    #if os(iOS)
    /// iPhone and iPad: the whole choice on the first screen, never scrolled. The fullest
    /// layout that fits the screen is drawn: the Mac's cards side by side where there is room
    /// (iPad), lighter cards, then one row per space (iPhone), side by side when the phone is
    /// on its side. Only text sizes too large for any of them scroll.
    private func firstScreen(in size: CGSize) -> some View {
        let roomForTwo = size.width >= 600
        return ViewThatFits(in: .vertical) {
            if roomForTwo {
                filling(in: size)
                sideBySide(.regular, header: .large)
                sideBySide(.compact, header: .large)
                sideBySide(.compact, header: .medium)
            }
            // A phone always gets the rows, whatever its size, so every iPhone looks the same.
            if roomForTwo {
                stacked(.compact, header: .large)
            }
            stacked(.row, header: .large)
            stacked(.row, header: .medium)
            if roomForTwo {
                sideBySide(.row, header: .small)
            }
            stacked(.row, header: .small)
            ScrollView {
                stacked(.row, header: .medium)
                    .frame(minHeight: size.height)
            }
        }
        .frame(width: size.width, height: size.height)
    }

    /// The iPad: the Mac's cards side by side, grown with the free height (up to a limit) so
    /// the screen upright isn't half empty; the content stays in the middle.
    private func filling(in size: CGSize) -> some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s500) {
            VStack(alignment: .leading, spacing: WrTheme.Space.s300) {
                WrBrandMark(size: 40)
                titleBlock(.displayLarge)
            }
            GrowsUpTo(limit: 640, extra: 180) {
                HStack(alignment: .top, spacing: WrTheme.Space.s300) {
                    cards(.regular, spreadsHeight: true)
                }
            }
        }
        .padding(WrTheme.Space.s500)
        .frame(maxWidth: 1024)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
    #endif

    private enum HeaderSize {
        case large, medium, small
    }

    private func sideBySide(_ density: WrSpaceCard.Density, header size: HeaderSize) -> some View {
        VStack(alignment: .leading, spacing: density == .regular ? WrTheme.Space.s400 : WrTheme.Space.s300) {
            header(size)
            HStack(alignment: .top, spacing: density == .row ? WrTheme.Space.s200 : WrTheme.Space.s300) {
                cards(density)
            }
            .fixedSize(horizontal: false, vertical: true)
        }
        .padding(density == .row ? WrTheme.Space.s300 : WrTheme.Space.s400)
        .frame(maxWidth: 1024)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
    }

    private func stacked(_ density: WrSpaceCard.Density, header size: HeaderSize) -> some View {
        VStack(alignment: .leading, spacing: size == .large ? WrTheme.Space.s300 : WrTheme.Space.s200) {
            header(size)
            VStack(spacing: density == .row ? WrTheme.Space.s200 : WrTheme.Space.s300) {
                cards(density)
            }
        }
        .padding(size == .small ? WrTheme.Space.s200 : WrTheme.Space.s300)
        .frame(maxWidth: 700)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func header(_ size: HeaderSize) -> some View {
        switch size {
        case .large:
            #if os(iOS)
            // The large title only where it fits on one line: on a narrow phone (SE) it would
            // wrap and push the cards down, so the medium header is drawn instead (M1).
            ViewThatFits(in: .horizontal) {
                largeHeader
                mediumHeader
            }
            #else
            largeHeader
            #endif
        case .medium:
            mediumHeader
        case .small:
            HStack(alignment: .top, spacing: WrTheme.Space.s200) {
                WrBrandMark(size: 28)
                titleBlock(.headingMedium)
            }
        }
    }

    private var largeHeader: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s300) {
            WrBrandMark()
            titleBlock(isWideLayout ? .displayLarge : .headingXL)
        }
    }

    private var mediumHeader: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s200) {
            WrBrandMark(size: 28)
            titleBlock(.headingLarge)
        }
    }

    private func titleBlock(_ style: WrTextStyle) -> some View {
        WrTitleBlock(
            eyebrow: "Choose your space",
            title: "Where are you writing today?",
            subtitle: Self.subtitle,
            titleStyle: style
        )
    }

    @ViewBuilder
    private func cards(_ density: WrSpaceCard.Density, spreadsHeight: Bool = false) -> some View {
        WrSpaceCard(
            eyebrow: "Private space",
            title: "Nothing ever leaves the room.",
            description: Self.privateDescription,
            systemImage: "lock",
            tone: .neutral,
            status: WrPill("Offline", kind: .neutral),
            models: Self.privateModels,
            benefits: Self.privateBenefits,
            actionTitle: "Enter private space",
            footnote: "No account needed",
            isHighlighted: hovered == .privateSpace,
            isDimmed: hovered == .openSpace,
            density: density,
            spreadsHeight: spreadsHeight,
            actionIdentifier: "space.private",
            onHover: { hover(.privateSpace, $0) },
            action: session.chooseOfflineSpace
        )
        .onGeometryChange(for: CGFloat.self, of: { $0.frame(in: .global).midX }) { cardCenters[.privateSpace] = $0 }

        WrSpaceCard(
            eyebrow: "Open space",
            title: "Bring in the big brains.",
            description: Self.openDescription,
            systemImage: "cloud",
            tone: .accent,
            status: WrPill("Connected", kind: .success),
            models: ["claude", "gemini", "gpt"],
            benefits: Self.openBenefits,
            actionTitle: "Enter open space",
            footnote: "Sign in or create an account",
            isHighlighted: hovered == .openSpace,
            isDimmed: hovered == .privateSpace,
            density: density,
            spreadsHeight: spreadsHeight,
            actionIdentifier: "space.open",
            onHover: { hover(.openSpace, $0) },
            action: session.chooseOnlineSpace
        )
        .onGeometryChange(for: CGFloat.self, of: { $0.frame(in: .global).midX }) { cardCenters[.openSpace] = $0 }
    }

    // The private space's AI is Ollama or llmman on the Mac and Apple Intelligence on iPhone
    // and iPad, which have no folder to pick either.
    #if os(macOS)
    private static let subtitle: LocalizedStringKey = "You can have both and switch anytime in Settings › Account."
    #else
    // M1: one line on every supported iPhone, the action kept.
    private static let subtitle: LocalizedStringKey = "Switch anytime in Settings › Account."
    #endif

    #if os(macOS)
    private static let privateModels = ["llama3", "mistral", "deepseek-r1"]
    private static let privateBenefits: [LocalizedStringKey] = ["Works fully offline", "Plain files in a folder you pick", "AI runs on this computer"]
    private static let privateDescription: LocalizedStringKey = "Your notes stay on this device. No account, no telemetry, no cloud."
    private static let openDescription: LocalizedStringKey = "Sync your notes, work with your team and use frontier models for the drafts that deserve them."
    private static let openBenefits: [LocalizedStringKey] = ["Sync across all your devices", "Shared workspaces for teams", "Publish documents to the web"]
    #else
    // iOS (M2): label, title, a short description and one footer (the status and the action);
    // the benefit lists said again what the descriptions say, and the footer already says
    // "No account needed".
    private static let privateModels = ["apple intelligence"]
    private static let privateBenefits: [LocalizedStringKey] = []
    private static let privateDescription: LocalizedStringKey = "Your notes stay on this device. No telemetry, no cloud."
    private static let openDescription: LocalizedStringKey = "Sync across devices, work with your team and use frontier models."
    private static let openBenefits: [LocalizedStringKey] = []
    #endif

    private func hover(_ space: HoveredSpace, _ isHovering: Bool) {
        if isHovering {
            hovered = space
            #if os(iOS)
            // A held card: the lantern swings over it, as it follows the pointer on the Mac.
            if let center = cardCenters[space] {
                withAnimation(.easeOut(duration: 0.6)) { pointerX = center }
            }
            #endif
        } else if hovered == space {
            hovered = .none
        }
    }
}

#if os(iOS)
/// Gives its content the free height, but no more than `extra` above what it needs nor taller
/// than `limit`, and never less than it needs: the iPad's cards grow into an empty screen
/// without turning into tall, half-empty boxes; the rest stays margin around them.
private struct GrowsUpTo: Layout {
    let limit: CGFloat
    let extra: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let content = subviews.first else { return .zero }
        let ideal = content.sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        let height = max(ideal.height, min(proposal.height ?? ideal.height, limit, ideal.height + extra))
        return content.sizeThatFits(ProposedViewSize(width: proposal.width, height: height))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}
#endif

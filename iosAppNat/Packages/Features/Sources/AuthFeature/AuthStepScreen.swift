import SwiftUI
import WrDesign

/// The way back of an onboarding screen, the same on every platform: where the width is
/// regular (Mac, iPad) it is the v4 "← title" above the card, next to it; on the iPhone it is
/// the navigation bar's own back button. `back` nil means the screen was pushed and goes back
/// by popping; otherwise it is the action of leaving (back to the spaces, to the sign in).
///
/// Needs a `NavigationStack` around it on iOS for the iPhone's bar.
struct AdaptiveOnboardingScreen<Content: View, Footer: View>: View {
    private let width: CGFloat
    private let back: (title: LocalizedStringKey, action: () -> Void)?
    private let hasBack: Bool
    private let footerSpacing: CGFloat
    @ViewBuilder private let content: Content
    @ViewBuilder private let footer: Footer
    @Environment(\.dismiss) private var dismiss
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    #endif

    init(
        width: CGFloat,
        back: (title: LocalizedStringKey, action: () -> Void)?,
        hasBack: Bool = true,
        footerSpacing: CGFloat = WrTheme.Space.s200,
        @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.width = width
        self.back = back
        self.hasBack = hasBack
        self.footerSpacing = footerSpacing
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        WrOnboardingScreen(width: width, back: inScreenBack, footerSpacing: footerSpacing) {
            content
        } footer: {
            footer
        }
        .toolbarTitleDisplayMode(.inline)
        #if os(macOS)
        .navigationBarBackButtonHidden(true)
        #else
        // Regular width: the way back sits by the card, so the bar has nothing to show.
        .navigationBarBackButtonHidden(!usesBar || !hasBack)
        .toolbar(usesBar ? .automatic : .hidden, for: .navigationBar)
        .toolbar {
            if usesBar, hasBack, let back {
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: back.action) {
                        Label(back.title, systemImage: "chevron.backward")
                    }
                    // Like the system's back button of the pushed steps, not the accent.
                    .tint(WrTheme.Colors.textPrimary)
                }
            }
        }
        #endif
    }

    /// The iPhone: the navigation bar has the way back.
    private var usesBar: Bool {
        #if os(iOS)
        horizontalSizeClass == .compact
        #else
        false
        #endif
    }

    private var inScreenBack: (title: LocalizedStringKey, action: () -> Void)? {
        guard hasBack, !usesBar else { return nil }
        return back ?? ("Back", { dismiss() })
    }
}

extension AdaptiveOnboardingScreen where Footer == EmptyView {
    init(
        width: CGFloat,
        back: (title: LocalizedStringKey, action: () -> Void)?,
        hasBack: Bool = true,
        @ViewBuilder content: () -> Content
    ) {
        self.init(width: width, back: back, hasBack: hasBack, content: content, footer: { EmptyView() })
    }
}

/// One step of the open space's side routes (password recovery, sign up, email confirmation),
/// on the v4 look of "Welcome back": the mark, an eyebrow, a title and a subtitle, then the
/// fields. The main action goes in `footer`, so on the iPhone it stays above the keyboard.
struct AuthStepScreen<Content: View, Footer: View>: View {
    private let eyebrow: LocalizedStringKey
    private let title: LocalizedStringKey
    private let subtitle: Text?
    private let back: (title: LocalizedStringKey, action: () -> Void)?
    private let hasBack: Bool
    @ViewBuilder private let content: Content
    @ViewBuilder private let footer: Footer

    /// `back` nil: a pushed step, going back pops it. Otherwise the action of leaving.
    /// `hasBack` false: no way back at all (a step that is over, like "Password changed").
    init(
        eyebrow: LocalizedStringKey = "Open space",
        title: LocalizedStringKey,
        subtitle: Text? = nil,
        back: (title: LocalizedStringKey, action: () -> Void)? = nil,
        hasBack: Bool = true,
        @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.eyebrow = eyebrow
        self.title = title
        self.subtitle = subtitle
        self.back = back
        self.hasBack = hasBack
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        AdaptiveOnboardingScreen(width: 440, back: back, hasBack: hasBack) {
            VStack(alignment: .leading, spacing: WrTheme.Space.s200) {
                WrBrandMark()
                    .padding(.bottom, WrTheme.Space.s50)

                VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
                    WrTitleBlock(eyebrow: eyebrow, title: title, eyebrowColor: WrTheme.Colors.accent)
                    if let subtitle {
                        subtitle
                            .wrTextStyle(.bodyMedium)
                            .foregroundStyle(WrTheme.Colors.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .padding(.bottom, WrTheme.Space.s100)

                content
            }
        } footer: {
            footer
        }
    }
}

/// A label above a field, with an optional link at its end, like the v4 forms.
struct AuthField<Field: View, Trailing: View>: View {
    private let label: LocalizedStringKey
    @ViewBuilder private let field: Field
    @ViewBuilder private let trailing: Trailing

    init(
        _ label: LocalizedStringKey,
        @ViewBuilder field: () -> Field,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.label = label
        self.field = field()
        self.trailing = trailing()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
            HStack {
                Text(label)
                    .wrTextStyle(.labelSmall)
                    .foregroundStyle(WrTheme.Colors.textSecondary)
                Spacer()
                trailing
            }
            field
        }
    }
}

/// A short note under a field (a taken username, a name already in use).
struct AuthFieldHint: View {
    let text: String?

    var body: some View {
        if let text {
            Text(text)
                .wrTextStyle(.bodySmall)
                .foregroundStyle(WrTheme.Colors.warning)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// A text link in the v4 forms ("Forgot password?", "Resend code"). On iOS it gets a 44 pt high
/// tap area without taking more room in the layout.
struct AuthLinkButton<Label: View>: View {
    private let action: () -> Void
    @ViewBuilder private let label: Label

    init(action: @escaping () -> Void, @ViewBuilder label: () -> Label) {
        self.action = action
        self.label = label()
    }

    var body: some View {
        Button(action: action) {
            label
                .wrTextStyle(.labelSmall)
                .foregroundStyle(WrTheme.Colors.textLink)
                #if os(iOS)
                .padding(.vertical, 12)
                .contentShape(Rectangle())
                .padding(.vertical, -12)
                #endif
        }
        .buttonStyle(.plain)
    }
}

extension AuthLinkButton where Label == Text {
    init(_ title: LocalizedStringKey, action: @escaping () -> Void) {
        self.init(action: action) { Text(title) }
    }
}

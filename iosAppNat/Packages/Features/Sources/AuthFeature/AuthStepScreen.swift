import SwiftUI
import WrDesign

/// One step of the open space's side routes (password recovery, sign up, email confirmation),
/// on the v4 look of "Welcome back": the mark, an eyebrow, a title and a subtitle, then the
/// fields. The main action goes in `footer`, so on the iPhone it stays above the keyboard.
///
/// Pushed inside the auth `NavigationStack`: on iOS the navigation bar keeps its back button
/// (and the swipe back); a Mac window has no bar for it, so the screen shows it instead.
struct AuthStepScreen<Content: View, Footer: View>: View {
    private let eyebrow: LocalizedStringKey
    private let title: LocalizedStringKey
    private let subtitle: Text?
    private let back: (title: LocalizedStringKey, action: () -> Void)?
    @ViewBuilder private let content: Content
    @ViewBuilder private let footer: Footer
    @Environment(\.dismiss) private var dismiss

    /// `back` replaces the way back of the navigation stack, e.g. for a step that isn't pushed.
    init(
        eyebrow: LocalizedStringKey = "Open space",
        title: LocalizedStringKey,
        subtitle: Text? = nil,
        back: (title: LocalizedStringKey, action: () -> Void)? = nil,
        @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.eyebrow = eyebrow
        self.title = title
        self.subtitle = subtitle
        self.back = back
        self.content = content()
        self.footer = footer()
    }

    var body: some View {
        WrOnboardingScreen(width: 440, back: macBack) {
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
        .toolbarTitleDisplayMode(.inline)
        #if os(macOS)
        .navigationBarBackButtonHidden(true)
        #endif
    }

    private var macBack: (title: LocalizedStringKey, action: () -> Void)? {
        #if os(macOS)
        return back ?? ("Back", { dismiss() })
        #else
        return back
        #endif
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

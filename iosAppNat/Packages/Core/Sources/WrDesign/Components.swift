import SwiftUI

/// Full width call to action used across the auth screens.
public struct WrPrimaryButton: View {
    private let title: LocalizedStringKey
    private let isLoading: Bool
    private let action: () -> Void

    public init(_ title: LocalizedStringKey, isLoading: Bool = false, action: @escaping () -> Void) {
        self.title = title
        self.isLoading = isLoading
        self.action = action
    }

    @Environment(\.wrUsesV4) private var usesV4

    public var body: some View {
        if usesV4 {
            WrButton(title, kind: .primary, size: .large, fillsWidth: true, isLoading: isLoading, action: action)
        } else {
            legacy
        }
    }

    private var legacy: some View {
        Button(action: action) {
            ZStack {
                Text(title)
                    .font(.headline)
                    .opacity(isLoading ? 0 : 1)

                if isLoading {
                    ProgressView()
                        .tint(.white)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 28)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .tint(WrColors.accent)
        .disabled(isLoading)
    }
}

/// Rounded text field with a leading icon.
public struct WrTextField: View {
    public enum Kind {
        case plain
        case email
        /// The email that signs in: the account name AutoFill pairs with the saved password.
        case username
        case password
        case newPassword
        case name
        case code
    }

    private let title: LocalizedStringKey
    private let systemImage: String
    private let kind: Kind
    @Binding private var text: String
    @State private var isPasswordVisible = false
    @FocusState private var isFocused: Bool
    @Environment(\.wrUsesV4) private var usesV4

    public init(_ title: LocalizedStringKey, text: Binding<String>, systemImage: String, kind: Kind = .plain) {
        self.title = title
        self._text = text
        self.systemImage = systemImage
        self.kind = kind
    }

    public var body: some View {
        HStack(spacing: 12) {
            // v4 fields carry a label above them instead of a leading icon.
            if !usesV4 {
                Image(systemName: systemImage)
                    .foregroundStyle(WrColors.textLighter)
                    .frame(width: 20)
            }

            field
                .textFieldStyle(.plain)
                .autocorrectionDisabled()
                .focused($isFocused)

            if isPassword {
                Button {
                    let wasFocused = isFocused
                    isPasswordVisible.toggle()
                    // Swapping between SecureField and TextField drops the focus.
                    if wasFocused {
                        DispatchQueue.main.async { isFocused = true }
                    }
                } label: {
                    Image(systemName: isPasswordVisible ? "eye.slash" : "eye")
                        .foregroundStyle(WrColors.textLighter)
                        .frame(width: 20)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isPasswordVisible ? "Hide password" : "Show password")
            }
        }
        .modifier(WrTextFieldChrome(isFocused: isFocused))
    }

    private var isPassword: Bool {
        kind == .password || kind == .newPassword
    }

    @ViewBuilder
    private var field: some View {
        switch kind {
        case .password:
            passwordField
                .textContentType(.password)
        case .newPassword:
            passwordField
                .textContentType(.newPassword)
        case .email:
            TextField(title, text: $text)
                .textContentType(.emailAddress)
                #if os(iOS)
                .keyboardType(.emailAddress)
                .textInputAutocapitalization(.never)
                #endif
        case .username:
            TextField(title, text: $text)
                .textContentType(.username)
                #if os(iOS)
                .keyboardType(.emailAddress)
                .textInputAutocapitalization(.never)
                #endif
        case .name:
            TextField(title, text: $text)
                .textContentType(.name)
        case .code:
            TextField(title, text: $text)
                .textContentType(.oneTimeCode)
                #if os(iOS)
                .keyboardType(.numberPad)
                #endif
        case .plain:
            TextField(title, text: $text)
        }
    }

    @ViewBuilder
    private var passwordField: some View {
        if isPasswordVisible {
            TextField(title, text: $text)
                #if os(iOS)
                .textInputAutocapitalization(.never)
                #endif
        } else {
            SecureField(title, text: $text)
        }
    }
}

/// The box around `WrTextField`: the legacy look, or the v4 one (40 pt, 8 pt corners, the
/// accent border while focused).
private struct WrTextFieldChrome: ViewModifier {
    let isFocused: Bool
    @Environment(\.wrUsesV4) private var usesV4

    func body(content: Content) -> some View {
        if usesV4 {
            content
                .wrTextStyle(.bodyMedium)
                .foregroundStyle(WrTheme.Colors.textPrimary)
                .padding(.horizontal, WrTheme.Space.s150)
                .frame(minHeight: WrTheme.Size.controlLg)
                .background(WrTheme.Colors.bgRaised, in: RoundedRectangle(cornerRadius: WrTheme.Radius.md))
                .overlay {
                    RoundedRectangle(cornerRadius: WrTheme.Radius.md)
                        .strokeBorder(
                            isFocused ? WrTheme.Colors.accent : WrTheme.Colors.borderDefault,
                            lineWidth: isFocused ? 1.5 : 1
                        )
                }
                .animation(.easeOut(duration: 0.12), value: isFocused)
        } else {
            content
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .background(WrColors.surface, in: RoundedRectangle(cornerRadius: 12))
                .overlay {
                    RoundedRectangle(cornerRadius: 12)
                        .strokeBorder(WrColors.divider)
                }
        }
    }
}

/// Inline error text shown under forms.
public struct WrErrorText: View {
    private let message: String?

    public init(_ message: String?) {
        self.message = message
    }

    public var body: some View {
        if let message {
            Label(message, systemImage: "exclamationmark.circle")
                .font(.footnote)
                .foregroundStyle(.red)
                .frame(maxWidth: .infinity, alignment: .leading)
                .transition(.opacity)
        }
    }
}

/// Header used on top of the auth screens.
public struct WrScreenHeader: View {
    private let eyebrow: LocalizedStringKey?
    private let title: LocalizedStringKey
    private let subtitle: LocalizedStringKey?

    public init(eyebrow: LocalizedStringKey? = nil, title: LocalizedStringKey, subtitle: LocalizedStringKey? = nil) {
        self.eyebrow = eyebrow
        self.title = title
        self.subtitle = subtitle
    }

    @Environment(\.wrUsesV4) private var usesV4

    public var body: some View {
        if usesV4 {
            WrTitleBlock(eyebrow: eyebrow, title: title, subtitle: subtitle)
        } else {
            legacy
        }
    }

    private var legacy: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let eyebrow {
                Text(eyebrow)
                    .textCase(.uppercase)
                    .font(.caption.weight(.bold))
                    .kerning(2)
                    .foregroundStyle(WrColors.textLighter)
            }

            Text(title)
                .font(.largeTitle.bold())
                .foregroundStyle(WrColors.textLight)

            if let subtitle {
                Text(subtitle)
                    .font(.callout)
                    .foregroundStyle(WrColors.textLighter)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A settings form: the grouped style of System Settings on the Mac, the plain form on iOS.
public struct WrForm<Content: View>: View {
    @ViewBuilder private let content: Content

    public init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    public var body: some View {
        #if os(macOS)
        Form { content }
            .formStyle(.grouped)
        #else
        Form { content }
        #endif
    }
}

/// A list of options in a sheet: a plain list on iOS, a grouped form on the Mac, where a list
/// of buttons looks out of place.
public struct WrSheetList<Content: View>: View {
    @ViewBuilder private let content: Content

    public init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    public var body: some View {
        #if os(macOS)
        Form { content }
            .formStyle(.grouped)
        #else
        List { content }
        #endif
    }
}

/// A full-width row of a `WrSheetList`: an icon in a fixed column, a title and, when given,
/// something at the trailing edge. Looks the same on both platforms.
public struct WrSheetRow<Trailing: View>: View {
    private let title: Text
    private let systemImage: String
    private let tint: Color
    private let action: () -> Void
    private let trailing: Trailing

    public init(
        _ title: LocalizedStringKey,
        systemImage: String,
        tint: Color = WrColors.textLight,
        action: @escaping () -> Void,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.title = Text(title)
        self.systemImage = systemImage
        self.tint = tint
        self.action = action
        self.trailing = trailing()
    }

    public init(
        verbatim title: String,
        systemImage: String,
        tint: Color = WrColors.textLight,
        action: @escaping () -> Void,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.title = Text(verbatim: title)
        self.systemImage = systemImage
        self.tint = tint
        self.action = action
        self.trailing = trailing()
    }

    public var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: systemImage)
                    .frame(width: 22)
                title
                Spacer()
                trailing
            }
            .foregroundStyle(tint)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Loading / error / empty wrapper for screens that fetch content.
public struct WrStateOverlay: View {
    private let isLoading: Bool
    private let isEmpty: Bool
    private let errorMessage: String?
    private let emptyTitle: LocalizedStringKey
    private let emptyImage: String
    private let retry: (() -> Void)?

    public init(
        isLoading: Bool,
        isEmpty: Bool,
        errorMessage: String?,
        emptyTitle: LocalizedStringKey,
        emptyImage: String,
        retry: (() -> Void)? = nil
    ) {
        self.isLoading = isLoading
        self.isEmpty = isEmpty
        self.errorMessage = errorMessage
        self.emptyTitle = emptyTitle
        self.emptyImage = emptyImage
        self.retry = retry
    }

    public var body: some View {
        if isLoading && isEmpty {
            ProgressView()
                .controlSize(.large)
        } else if let errorMessage, isEmpty {
            ContentUnavailableView {
                Label("Something went wrong", systemImage: "exclamationmark.triangle")
            } description: {
                Text(errorMessage)
            } actions: {
                if let retry {
                    Button("Try again", action: retry)
                }
            }
        } else if !isLoading && isEmpty {
            ContentUnavailableView(emptyTitle, systemImage: emptyImage)
        }
    }
}

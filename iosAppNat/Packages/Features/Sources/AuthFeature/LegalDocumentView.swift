import SwiftUI
import WrData
import WrDesign

/// The legal document a sheet shows. Both texts are served by the same endpoint.
struct LegalDocumentRoute: Identifiable, Equatable {
    static let terms = LegalDocumentRoute(type: "terms")!
    static let privacy = LegalDocumentRoute(type: "privacy")!

    let type: String
    var id: String { type }

    init?(type: String) {
        guard type == "terms" || type == "privacy" else { return nil }
        self.type = type
    }

    var title: LocalizedStringKey {
        type == "privacy" ? "Privacy Policy" : "Terms of Service"
    }
}

/// Reads the Terms of Service or the Privacy Policy from the API.
struct LegalDocumentView: View {
    let type: String
    let load: (String) async throws -> LegalDocument

    @Environment(\.dismiss) private var dismiss
    @State private var phase = Phase.loading

    private enum Phase {
        case loading
        case loaded(LegalDocument)
        case failed
    }

    var body: some View {
        NavigationStack {
            Group {
                switch phase {
                case .loading:
                    WrSpinner(size: 24)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                case .loaded(let document):
                    ScrollView {
                        content(document)
                            .padding(24)
                            .frame(maxWidth: 680, alignment: .leading)
                            .frame(maxWidth: .infinity)
                    }
                case .failed:
                    VStack(spacing: WrTheme.Space.s150) {
                        Text("Couldn't load this document.")
                            .wrTextStyle(.bodyMedium)
                            .foregroundStyle(WrTheme.Colors.textSecondary)
                        WrButton("Retry", kind: .secondary) { Task { await fetch() } }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .background(WrTheme.Colors.bgRaised.ignoresSafeArea())
            .wrV4()
            .navigationTitle(LegalDocumentRoute(type: type)?.title ?? "Terms of Service")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        // The sheet's own bar buttons in the v4 accent, not the app's older accent color.
        .tint(WrTheme.Colors.accent)
        #if os(macOS)
        .frame(minWidth: 520, minHeight: 560)
        #endif
        .task { await fetch() }
    }

    private func fetch() async {
        phase = .loading

        do {
            phase = .loaded(try await load(type))
        } catch {
            phase = .failed
        }
    }

    @ViewBuilder
    private func content(_ document: LegalDocument) -> some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s300) {
            Text("Effective \(Self.formattedDate(document.effectiveDate))")
                .wrTextStyle(.bodySmall)
                .foregroundStyle(WrTheme.Colors.textTertiary)

            ForEach(Array(document.sections.enumerated()), id: \.offset) { _, section in
                VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
                    Text(verbatim: section.heading)
                        .wrTextStyle(.headingSmall)
                        .foregroundStyle(WrTheme.Colors.textPrimary)

                    ForEach(Array(Self.lines(of: section.body).enumerated()), id: \.offset) { _, line in
                        if line.hasPrefix("- ") {
                            // A hanging bullet: a wrapped line lines up with the text, not the dot.
                            HStack(alignment: .firstTextBaseline, spacing: WrTheme.Space.s100) {
                                Text(verbatim: "•")
                                Text(verbatim: String(line.dropFirst(2)))
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            .padding(.leading, WrTheme.Space.s100)
                        } else {
                            Text(verbatim: line)
                        }
                    }
                    .wrTextStyle(.bodyMedium)
                    .foregroundStyle(WrTheme.Colors.textSecondary)
                    .textSelection(.enabled)
                }
            }
        }
    }

    /// The effective date as the reader writes dates ("November 1, 2026", "1 de novembro de
    /// 2026"); the API sends it as yyyy-MM-dd. Anything else is shown as it came.
    static func formattedDate(_ isoDate: String) -> String {
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.timeZone = TimeZone(identifier: "UTC")
        parser.dateFormat = "yyyy-MM-dd"
        guard let date = parser.date(from: isoDate) else { return isoDate }

        var style = Date.FormatStyle(date: .long, time: .omitted)
        style.timeZone = TimeZone(identifier: "UTC") ?? .current
        return date.formatted(style)
    }

    /// Paragraphs are separated by a blank line and bullets start with "- ".
    static func lines(of body: String) -> [String] {
        body.components(separatedBy: "\n").filter { !$0.isEmpty }
    }
}

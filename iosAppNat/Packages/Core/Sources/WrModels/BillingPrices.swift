import Foundation

/// The price of the monthly subscription in each currency it can be paid in, from
/// `GET /api/billing/prices`. The prices are kept only in Stripe; the billing service reads them.
public struct BillingPrices: Decodable, Equatable, Sendable {
    /// ISO 4217 code of the currency used when none is chosen, e.g. "USD".
    public let defaultCurrency: String
    public let prices: [BillingPrice]

    public init(defaultCurrency: String, prices: [BillingPrice]) {
        self.defaultCurrency = defaultCurrency
        self.prices = prices
    }

    /// The price in the currency of the country of `locale`, like the web paywall: Brazil pays
    /// in BRL, the euro area in EUR, the rest in the default currency.
    public func price(for locale: Locale) -> BillingPrice? {
        let currency = Self.preferredCurrency(
            available: prices.map(\.currency),
            fallback: defaultCurrency,
            region: locale.region?.identifier,
            language: locale.language.languageCode?.identifier
        )
        return prices.first { $0.currency == currency }
    }

    /// The countries that pay in euros (2026).
    private static let euroRegions: Set<String> = [
        "AT", "BE", "BG", "CY", "DE", "EE", "ES", "FI", "FR", "GR", "HR", "IE", "IT", "LT", "LU", "LV",
        "MT", "NL", "PT", "SI", "SK", "AD", "MC", "SM", "VA", "ME", "XK",
    ]

    /// Languages spoken (almost) only in the euro area, for a locale without a country.
    private static let euroLanguages: Set<String> = [
        "de", "fr", "it", "nl", "fi", "el", "sk", "sl", "et", "lv", "lt", "ga", "mt", "hr", "lb",
    ]

    /// The country decides when there is one; a language alone only when it is spoken in a single
    /// currency ("pt" is taken as Brazil). Only a currency in `available` is answered.
    static func preferredCurrency(
        available: [String],
        fallback: String,
        region: String?,
        language: String?
    ) -> String {
        func offered(_ currency: String) -> String { available.contains(currency) ? currency : fallback }

        if let region = region?.uppercased() {
            if region == "BR" { return offered("BRL") }
            if euroRegions.contains(region) { return offered("EUR") }
            if region == "US" { return offered("USD") }
            return fallback
        }
        switch language?.lowercased() {
        case "pt": return offered("BRL")
        case let language? where euroLanguages.contains(language): return offered("EUR")
        default: return fallback
        }
    }
}

public struct BillingPrice: Decodable, Equatable, Sendable {
    /// ISO 4217 code, e.g. "BRL".
    public let currency: String
    /// In the minor unit of `currency` (centavos for BRL, yen for JPY).
    public let monthlyAmountCents: Int

    public init(currency: String, monthlyAmountCents: Int) {
        self.currency = currency
        self.monthlyAmountCents = monthlyAmountCents
    }

    /// Written the way `locale` writes money (e.g. "R$ 24,90", "$5.00"); nil for an amount or a
    /// currency that can't be right, so no wrong number is ever shown.
    public func formatted(locale: Locale = .current) -> String? {
        let code = currency.trimmingCharacters(in: .whitespaces).uppercased()
        guard monthlyAmountCents >= 0, code.count == 3, code.allSatisfy({ $0.isASCII && $0.isLetter })
        else { return nil }
        // The digits of the minor unit of the currency (2 for USD, 0 for JPY, 3 for KWD).
        let formatter = NumberFormatter()
        formatter.numberStyle = .currency
        formatter.currencyCode = code
        var divisor = Decimal(1)
        for _ in 0..<formatter.maximumFractionDigits { divisor *= 10 }
        let amount = Decimal(monthlyAmountCents) / divisor
        return amount.formatted(.currency(code: code).locale(locale))
    }
}

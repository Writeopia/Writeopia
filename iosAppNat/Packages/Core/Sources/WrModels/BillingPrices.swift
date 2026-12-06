import Foundation

/// The price of the monthly subscription in each currency it can be paid in, from
/// `GET /api/billing/prices?languages=…`. The prices are kept only in Stripe; the billing service
/// reads them, and picks the currency to show from the languages of the device.
public struct BillingPrices: Decodable, Equatable, Sendable {
    /// ISO 4217 code of the currency used when none is chosen, e.g. "USD".
    public let defaultCurrency: String
    /// The currency to show, chosen by the server for the languages sent, e.g. "BRL".
    public let suggestedCurrency: String
    public let prices: [BillingPrice]

    public init(defaultCurrency: String, suggestedCurrency: String, prices: [BillingPrice]) {
        self.defaultCurrency = defaultCurrency
        self.suggestedCurrency = suggestedCurrency
        self.prices = prices
    }

    /// The price in the currency the server suggested; nil if the prices lack it.
    public var suggestedPrice: BillingPrice? { prices.first { $0.currency == suggestedCurrency } }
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

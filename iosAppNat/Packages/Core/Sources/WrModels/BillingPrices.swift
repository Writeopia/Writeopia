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
    /// The price as it is shown, written by the server for the languages sent, e.g. "R$ 24,90".
    public let formatted: String

    public init(currency: String, monthlyAmountCents: Int, formatted: String) {
        self.currency = currency
        self.monthlyAmountCents = monthlyAmountCents
        self.formatted = formatted
    }
}

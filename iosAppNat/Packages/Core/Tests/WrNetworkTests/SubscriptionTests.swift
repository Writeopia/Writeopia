import Foundation
import Testing
import WrData
import WrModels
@testable import WrNetwork
import WrStorage

@Suite struct SubscriptionTests {
    private let baseURL = URL(string: "https://example.com")!

    @Test func theStatusIsReadFromTheSubscriptionRoute() async throws {
        let transport = StubTransport([{ _ in
            (200, #"{"premium":false,"tier":"FREE","trialDays":7}"#)
        }])
        let tokens = InMemoryTokenStore(accessToken: "abc")
        let api = AuthAPI(client: APIClient(transport: transport, tokenStore: tokens, baseURL: baseURL), tokenStore: tokens)

        let status = try await api.subscription()

        #expect(status == SubscriptionStatus(premium: false, tier: "FREE"))
        #expect(transport.requests[0].url?.path() == "/api/auth/subscription")
        #expect(transport.requests[0].httpMethod == "GET")
        #expect(transport.requests[0].value(forHTTPHeaderField: "Authorization") == "Bearer abc")
    }

    @Test func theTierAloneTellsPremium() throws {
        let status = try JSONDecoder().decode(SubscriptionStatus.self, from: Data(#"{"tier":"PREMIUM"}"#.utf8))
        #expect(status.premium)

        #expect(throws: DecodingError.self) {
            try JSONDecoder().decode(SubscriptionStatus.self, from: Data(#"{"other":"field"}"#.utf8))
        }
    }

    @Test func thePricesAreReadFromTheBillingRouteWithoutASession() async throws {
        let transport = StubTransport([{ _ in
            (200, #"{"defaultCurrency":"USD","prices":[{"currency":"BRL","monthlyAmountCents":2490},{"currency":"USD","monthlyAmountCents":500}]}"#)
        }])
        let tokens = InMemoryTokenStore(accessToken: "abc")
        let api = AuthAPI(client: APIClient(transport: transport, tokenStore: tokens, baseURL: baseURL), tokenStore: tokens)

        let prices = try await api.billingPrices()

        #expect(prices == BillingPrices(defaultCurrency: "USD", prices: [
            BillingPrice(currency: "BRL", monthlyAmountCents: 2490),
            BillingPrice(currency: "USD", monthlyAmountCents: 500),
        ]))
        #expect(transport.requests[0].url?.path() == "/api/billing/prices")
        #expect(transport.requests[0].value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func thePriceIsInTheCurrencyOfTheCountry() {
        let prices = BillingPrices(defaultCurrency: "USD", prices: [
            BillingPrice(currency: "BRL", monthlyAmountCents: 2490),
            BillingPrice(currency: "EUR", monthlyAmountCents: 500),
            BillingPrice(currency: "USD", monthlyAmountCents: 500),
        ])

        #expect(prices.price(for: Locale(identifier: "pt_BR"))?.currency == "BRL")
        #expect(prices.price(for: Locale(identifier: "pt_PT"))?.currency == "EUR")
        #expect(prices.price(for: Locale(identifier: "en_IE"))?.currency == "EUR")
        #expect(prices.price(for: Locale(identifier: "en_US"))?.currency == "USD")
        #expect(prices.price(for: Locale(identifier: "ja_JP"))?.currency == "USD")
        #expect(prices.price(for: Locale(identifier: "fr"))?.currency == "EUR")
        #expect(prices.price(for: Locale(identifier: "pt"))?.currency == "BRL")

        let noReais = BillingPrices(defaultCurrency: "USD", prices: [BillingPrice(currency: "USD", monthlyAmountCents: 500)])
        #expect(noReais.price(for: Locale(identifier: "pt_BR"))?.currency == "USD")
    }

    @Test func thePriceIsWrittenInTheLocaleOfTheUser() {
        let dollars = BillingPrice(currency: "USD", monthlyAmountCents: 500)
        #expect(dollars.formatted(locale: Locale(identifier: "en_US")) == "$5.00")

        let reais = BillingPrice(currency: "BRL", monthlyAmountCents: 2490)
        #expect(reais.formatted(locale: Locale(identifier: "pt_BR"))?.contains("24,90") == true)
        #expect(reais.formatted(locale: Locale(identifier: "pt_BR"))?.contains("R$") == true)

        let euros = BillingPrice(currency: "eur", monthlyAmountCents: 1299)
        #expect(euros.formatted(locale: Locale(identifier: "de_DE"))?.contains("12,99") == true)
    }

    @Test func thePriceFollowsTheMinorUnitOfItsCurrency() {
        #expect(BillingPrice(currency: "JPY", monthlyAmountCents: 500).formatted(locale: Locale(identifier: "en_US")) == "¥500")
        #expect(BillingPrice(currency: "KWD", monthlyAmountCents: 1500).formatted(locale: Locale(identifier: "en_US"))?.contains("1.500") == true)
    }

    @Test func aBadCurrencyShowsNoPrice() {
        #expect(BillingPrice(currency: "DOLLAR", monthlyAmountCents: 500).formatted() == nil)
        #expect(BillingPrice(currency: "USD", monthlyAmountCents: -1).formatted() == nil)
    }
}

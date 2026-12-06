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
            (200, #"{"defaultCurrency":"USD","suggestedCurrency":"BRL","prices":[{"currency":"BRL","monthlyAmountCents":2490},{"currency":"USD","monthlyAmountCents":500}]}"#)
        }])
        let tokens = InMemoryTokenStore(accessToken: "abc")
        let api = AuthAPI(client: APIClient(transport: transport, tokenStore: tokens, baseURL: baseURL), tokenStore: tokens)

        let prices = try await api.billingPrices(languages: ["pt-BR", "en-US"])

        #expect(prices == BillingPrices(defaultCurrency: "USD", suggestedCurrency: "BRL", prices: [
            BillingPrice(currency: "BRL", monthlyAmountCents: 2490),
            BillingPrice(currency: "USD", monthlyAmountCents: 500),
        ]))
        #expect(prices.suggestedPrice == BillingPrice(currency: "BRL", monthlyAmountCents: 2490))
        let url = try #require(transport.requests[0].url)
        #expect(url.path() == "/api/billing/prices")
        let languages = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "languages" }?.value
        #expect(languages == "pt-BR,en-US")
        #expect(transport.requests[0].value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func thePriceShownIsTheOneInTheSuggestedCurrency() {
        let prices = BillingPrices(defaultCurrency: "USD", suggestedCurrency: "EUR", prices: [
            BillingPrice(currency: "EUR", monthlyAmountCents: 500),
            BillingPrice(currency: "USD", monthlyAmountCents: 500),
        ])

        #expect(prices.suggestedPrice?.currency == "EUR")
        let missing = BillingPrices(defaultCurrency: "USD", suggestedCurrency: "BRL", prices: [BillingPrice(currency: "USD", monthlyAmountCents: 500)])
        #expect(missing.suggestedPrice == nil)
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

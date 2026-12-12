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
            (200, #"{"defaultCurrency":"USD","suggestedCurrency":"BRL","prices":[{"currency":"BRL","monthlyAmountCents":2490,"formatted":"R$ 24,90"},{"currency":"USD","monthlyAmountCents":500,"formatted":"US$ 5,00"}]}"#)
        }])
        let tokens = InMemoryTokenStore(accessToken: "abc")
        let api = AuthAPI(client: APIClient(transport: transport, tokenStore: tokens, baseURL: baseURL), tokenStore: tokens)

        let prices = try await api.billingPrices(languages: ["pt-BR", "en-US"])

        #expect(prices == BillingPrices(defaultCurrency: "USD", suggestedCurrency: "BRL", prices: [
            BillingPrice(currency: "BRL", monthlyAmountCents: 2490, formatted: "R$ 24,90"),
            BillingPrice(currency: "USD", monthlyAmountCents: 500, formatted: "US$ 5,00"),
        ]))
        #expect(prices.suggestedPrice == BillingPrice(currency: "BRL", monthlyAmountCents: 2490, formatted: "R$ 24,90"))
        let url = try #require(transport.requests[0].url)
        #expect(url.path() == "/api/billing/prices")
        let languages = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "languages" }?.value
        #expect(languages == "pt-BR,en-US")
        #expect(transport.requests[0].value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func thePriceShownIsTheOneInTheSuggestedCurrency() {
        let prices = BillingPrices(defaultCurrency: "USD", suggestedCurrency: "EUR", prices: [
            BillingPrice(currency: "EUR", monthlyAmountCents: 500, formatted: "5,00 €"),
            BillingPrice(currency: "USD", monthlyAmountCents: 500, formatted: "$5.00"),
        ])

        #expect(prices.suggestedPrice?.currency == "EUR")
        let missing = BillingPrices(defaultCurrency: "USD", suggestedCurrency: "BRL", prices: [BillingPrice(currency: "USD", monthlyAmountCents: 500, formatted: "$5.00")])
        #expect(missing.suggestedPrice == nil)
    }

    @Test func theBillingSubscriptionIsReadWithTheLanguagesAndTimeZoneAndCancelled() async throws {
        let body = #"{"source":"stripe","renews":false,"periodEnd":1800000000000,"periodEndText":"15 de janeiro de 2027"}"#
        let transport = StubTransport([{ _ in (200, body) }, { _ in (200, body) }])
        let tokens = InMemoryTokenStore(accessToken: "abc")
        let api = AuthAPI(client: APIClient(transport: transport, tokenStore: tokens, baseURL: baseURL), tokenStore: tokens)

        let read = try await api.billingSubscription(languages: ["pt-BR", "en"], timeZone: "America/Sao_Paulo")
        let cancelled = try await api.cancelSubscription(languages: ["pt-BR"], timeZone: "UTC")

        let expected = BillingSubscription(source: "stripe", renews: false, periodEnd: 1_800_000_000_000, periodEndText: "15 de janeiro de 2027")
        #expect(read == expected)
        #expect(cancelled == expected)
        #expect(!expected.canCancel)
        #expect(transport.requests[0].httpMethod == "GET")
        #expect(transport.requests[0].url?.path() == "/api/billing/subscription")
        let query = URLComponents(url: try #require(transport.requests[0].url), resolvingAgainstBaseURL: false)?.queryItems ?? []
        #expect(query.first { $0.name == "languages" }?.value == "pt-BR,en")
        #expect(query.first { $0.name == "timeZone" }?.value == "America/Sao_Paulo")
        #expect(transport.requests[1].httpMethod == "POST")
        #expect(transport.requests[1].url?.path() == "/api/billing/subscription/cancel")
        #expect(transport.requests[1].value(forHTTPHeaderField: "Authorization") == "Bearer abc")
    }

    @Test func aFreeAccountHasNoSubscriptionToShow() throws {
        let free = try JSONDecoder().decode(BillingSubscription.self, from: Data(#"{"source":null,"renews":false}"#.utf8))
        #expect(free == BillingSubscription())
        let play = BillingSubscription(source: "google_play", renews: true)
        #expect(play.paidWithGooglePlay && !play.canCancel)
        #expect(BillingSubscription(source: "stripe", renews: true).canCancel)
    }
}

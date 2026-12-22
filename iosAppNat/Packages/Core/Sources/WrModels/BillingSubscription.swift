import Foundation

/// Who pays the signed-in user's subscription, for the account settings
/// (`GET /api/billing/subscription`, and the answer of `POST /api/billing/subscription/cancel`).
/// Mirrors `BillingSubscriptionResponse` of the backend.
public struct BillingSubscription: Decodable, Equatable, Sendable {
    public static let stripe = "stripe"
    public static let googlePlay = "google_play"

    /// "stripe" (cancelled from the apps), "google_play" (cancelled in Google Play), or nil when
    /// no subscription pays: free, or premium given by hand.
    public let source: String?
    /// Whether it renews at `periodEnd`; false once the renewal was cancelled.
    public let renews: Bool
    /// When the period paid for ends, in epoch milliseconds.
    public let periodEnd: Int64?
    /// `periodEnd` written by the backend for the languages and time zone sent: shown as it is.
    public let periodEndText: String?

    public init(source: String? = nil, renews: Bool = false, periodEnd: Int64? = nil, periodEndText: String? = nil) {
        self.source = source
        self.renews = renews
        self.periodEnd = periodEnd
        self.periodEndText = periodEndText
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        source = try container.decodeIfPresent(String.self, forKey: .source)
        renews = try container.decodeIfPresent(Bool.self, forKey: .renews) ?? false
        periodEnd = try container.decodeIfPresent(Int64.self, forKey: .periodEnd)
        periodEndText = try container.decodeIfPresent(String.self, forKey: .periodEndText)
    }

    enum CodingKeys: String, CodingKey {
        case source, renews, periodEnd, periodEndText
    }

    /// Paid with Stripe and still renewing: the app can cancel it.
    public var canCancel: Bool { source == Self.stripe && renews }

    public var paidWithGooglePlay: Bool { source == Self.googlePlay }
}

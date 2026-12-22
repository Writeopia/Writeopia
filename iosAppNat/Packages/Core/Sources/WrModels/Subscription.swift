import Foundation

/// Whether the signed in user pays for the Writeopia cloud, from `GET /api/auth/subscription`,
/// like `SubscriptionResponse` of the Kotlin models. The cloud account (sync, the cloud AI,
/// teams) needs it; without it the app offers the private (offline) space instead. The price is
/// in `BillingPrices`.
public struct SubscriptionStatus: Decodable, Equatable, Sendable {
    public let premium: Bool
    /// "FREE" or "PREMIUM", like `User.tier`.
    public let tier: String?

    enum CodingKeys: String, CodingKey {
        case premium, tier
    }

    public init(premium: Bool, tier: String? = nil) {
        self.premium = premium
        self.tier = tier
    }

    /// Unknown keys are ignored and every key but one telling the tier is optional, so a newer
    /// backend can add fields without breaking older apps.
    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        tier = try container.decodeIfPresent(String.self, forKey: .tier)
        if let premium = try container.decodeIfPresent(Bool.self, forKey: .premium) {
            self.premium = premium
        } else if let tier {
            premium = tier.uppercased() == "PREMIUM"
        } else {
            throw DecodingError.keyNotFound(
                CodingKeys.premium,
                DecodingError.Context(codingPath: container.codingPath, debugDescription: "Neither premium nor tier")
            )
        }
    }
}

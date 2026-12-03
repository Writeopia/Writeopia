import Foundation
import Observation

/// What a user answered when asked about usage tracking, kept per user on the device: the
/// answer, when it was given and which wording (`TrackingConsentController.consentVersion`) was
/// shown. Mirrors the Kotlin `TrackingDecision`.
public struct TrackingDecision: Codable, Equatable, Sendable {
    public let granted: Bool
    public let decidedAt: Date
    public let version: Int

    public init(granted: Bool, decidedAt: Date, version: Int) {
        self.granted = granted
        self.decidedAt = decidedAt
        self.version = version
    }
}

public protocol TrackingConsentStore {
    func load(userId: String) -> TrackingDecision?
    func save(userId: String, decision: TrackingDecision)
}

/// The decisions in `UserDefaults`, one key per user (`wr.trackingConsent.<userId>`).
public final class UserDefaultsTrackingConsentStore: TrackingConsentStore {
    private let defaults: UserDefaults

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    public func load(userId: String) -> TrackingDecision? {
        guard let data = defaults.data(forKey: key(userId)) else { return nil }
        return try? JSONDecoder().decode(TrackingDecision.self, from: data)
    }

    public func save(userId: String, decision: TrackingDecision) {
        guard let data = try? JSONEncoder().encode(decision) else { return }
        defaults.set(data, forKey: key(userId))
    }

    private func key(_ userId: String) -> String { "wr.trackingConsent.\(userId)" }
}

public final class InMemoryTrackingConsentStore: TrackingConsentStore {
    private var decisions: [String: TrackingDecision] = [:]

    public init() {}

    public func load(userId: String) -> TrackingDecision? { decisions[userId] }

    public func save(userId: String, decision: TrackingDecision) {
        decisions[userId] = decision
    }
}

public enum TrackingConsentState: Equatable, Sendable {
    /// No online user: nothing to ask, nothing is tracked.
    case noUser
    /// An online user who was never asked (or was asked an older wording): the app asks.
    case undecided(userId: String)
    case decided(userId: String, granted: Bool)
}

/// The usage-tracking opt-in of the online user (LGPD/GDPR). Each user decides once, on this
/// device; the answer is kept per user id, can be changed in the settings, and is what turns
/// the tracker's consent on or off. Until a user says yes, nothing is sent. Mirrors the Kotlin
/// `TrackingConsentController`: keep the two in step.
@Observable
public final class TrackingConsentController {
    /// Bump when the consent text changes in substance: everyone is asked again.
    public static let consentVersion = 1

    public private(set) var state: TrackingConsentState = .noUser

    @ObservationIgnored private let tracker: AnalyticsTracker
    @ObservationIgnored private let store: TrackingConsentStore
    @ObservationIgnored private let now: () -> Date

    public init(tracker: AnalyticsTracker, store: TrackingConsentStore, now: @escaping () -> Date = { Date() }) {
        self.tracker = tracker
        self.store = store
        self.now = now
    }

    public var isUndecided: Bool {
        if case .undecided = state { return true }
        return false
    }

    public var isGranted: Bool {
        if case .decided(_, let granted) = state { return granted }
        return false
    }

    /// The online user changed: a sign-in, a cold start in the online space, or none (private space).
    public func userChanged(_ userId: String?) {
        let decision = userId.flatMap { store.load(userId: $0) }.flatMap {
            $0.version == Self.consentVersion ? $0 : nil
        }
        if let userId {
            state = decision.map { .decided(userId: userId, granted: $0.granted) } ?? .undecided(userId: userId)
        } else {
            state = .noUser
        }
        tracker.setConsent(decision?.granted == true)
    }

    /// The current user answered, in the consent alert or in the settings.
    public func decide(_ granted: Bool) {
        let userId: String
        switch state {
        case .noUser:
            return
        case .undecided(let id), .decided(let id, _):
            userId = id
        }
        store.save(userId: userId, decision: TrackingDecision(granted: granted, decidedAt: now(), version: Self.consentVersion))
        state = .decided(userId: userId, granted: granted)
        tracker.setConsent(granted)
    }
}

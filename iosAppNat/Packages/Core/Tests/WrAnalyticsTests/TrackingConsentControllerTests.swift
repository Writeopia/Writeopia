import Foundation
import Testing
@testable import WrAnalytics

/// The same cases as the Kotlin `TrackingConsentControllerTest`.
@MainActor
@Suite struct TrackingConsentControllerTests {
    private let tracker = FakeAnalyticsTracker()
    private let store = InMemoryTrackingConsentStore()
    private let date = Date(timeIntervalSince1970: 1)

    private func controller() -> TrackingConsentController {
        TrackingConsentController(tracker: tracker, store: store, now: { date })
    }

    @Test func aUserNeverAskedIsUndecidedAndNotTracked() {
        let consent = controller()

        consent.userChanged("ana")

        #expect(consent.state == .undecided(userId: "ana"))
        #expect(!tracker.hasConsent)
    }

    @Test func acceptingStoresTheDecisionForThatUserAndTurnsTrackingOn() {
        let consent = controller()

        consent.userChanged("ana")
        consent.decide(true)

        #expect(consent.state == .decided(userId: "ana", granted: true))
        #expect(tracker.hasConsent)
        #expect(store.load(userId: "ana") == TrackingDecision(granted: true, decidedAt: date, version: TrackingConsentController.consentVersion))
    }

    @Test func eachUserHasTheirOwnDecision() {
        let consent = controller()
        consent.userChanged("ana")
        consent.decide(true)

        consent.userChanged("bruno")
        #expect(consent.state == .undecided(userId: "bruno"))
        #expect(!tracker.hasConsent)

        consent.decide(false)
        consent.userChanged("ana")
        #expect(consent.state == .decided(userId: "ana", granted: true))
        #expect(tracker.hasConsent)
    }

    @Test func decliningKeepsTrackingOffAndIsRemembered() {
        let consent = controller()
        consent.userChanged("ana")
        consent.decide(false)
        consent.userChanged(nil)
        consent.userChanged("ana")

        #expect(consent.state == .decided(userId: "ana", granted: false))
        #expect(!tracker.hasConsent)
    }

    @Test func noUserMeansNoConsentAndNothingToDecide() {
        let consent = controller()
        consent.userChanged("ana")
        consent.decide(true)
        consent.userChanged(nil)

        #expect(consent.state == .noUser)
        #expect(!tracker.hasConsent)

        consent.decide(true)
        #expect(consent.state == .noUser)
    }

    @Test func aDecisionOnAnOlderWordingIsAskedAgain() {
        store.save(userId: "ana", decision: TrackingDecision(granted: true, decidedAt: date, version: 0))
        let consent = controller()

        consent.userChanged("ana")

        #expect(consent.state == .undecided(userId: "ana"))
        #expect(!tracker.hasConsent)
    }

    @Test func userDefaultsKeepsTheDecisionPerUser() throws {
        let defaults = try #require(UserDefaults(suiteName: "TrackingConsentControllerTests"))
        defaults.removePersistentDomain(forName: "TrackingConsentControllerTests")
        let defaultsStore = UserDefaultsTrackingConsentStore(defaults: defaults)
        let decision = TrackingDecision(granted: true, decidedAt: date, version: 1)

        defaultsStore.save(userId: "ana", decision: decision)

        #expect(defaultsStore.load(userId: "ana") == decision)
        #expect(defaultsStore.load(userId: "bruno") == nil)
    }
}

package io.writeopia.analytics

import io.writeopia.analytics.testing.FakeAnalyticsTracker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackingConsentControllerTest {

    private val tracker = FakeAnalyticsTracker()
    private val store = InMemoryTrackingConsentStore()
    private val controller = TrackingConsentController(tracker, store, now = { 1_000L })

    @Test
    fun `a user never asked is undecided and not tracked`() {
        controller.userChanged("ana")

        assertEquals(TrackingConsentState.Undecided("ana"), controller.state.value)
        assertFalse(tracker.hasConsent)
    }

    @Test
    fun `accepting stores the decision for that user and turns tracking on`() {
        controller.userChanged("ana")
        controller.decide(granted = true)

        assertEquals(TrackingConsentState.Decided("ana", granted = true), controller.state.value)
        assertTrue(tracker.hasConsent)
        assertEquals(
            TrackingDecision(granted = true, decidedAtMillis = 1_000L, version = TrackingConsentController.CONSENT_VERSION),
            store.load("ana")
        )
    }

    @Test
    fun `each user has their own decision`() {
        controller.userChanged("ana")
        controller.decide(granted = true)

        controller.userChanged("bruno")
        assertEquals(TrackingConsentState.Undecided("bruno"), controller.state.value)
        assertFalse(tracker.hasConsent)

        controller.decide(granted = false)
        controller.userChanged("ana")
        assertEquals(TrackingConsentState.Decided("ana", granted = true), controller.state.value)
        assertTrue(tracker.hasConsent)
    }

    @Test
    fun `declining keeps tracking off and is remembered`() {
        controller.userChanged("ana")
        controller.decide(granted = false)
        controller.userChanged(null)
        controller.userChanged("ana")

        assertEquals(TrackingConsentState.Decided("ana", granted = false), controller.state.value)
        assertFalse(tracker.hasConsent)
    }

    @Test
    fun `the decision can be changed later`() {
        controller.userChanged("ana")
        controller.decide(granted = true)
        controller.decide(granted = false)

        assertFalse(tracker.hasConsent)
        assertEquals(false, store.load("ana")?.granted)
    }

    @Test
    fun `no user means no consent and nothing to decide`() {
        controller.userChanged("ana")
        controller.decide(granted = true)
        controller.userChanged(null)

        assertEquals(TrackingConsentState.NoUser, controller.state.value)
        assertFalse(tracker.hasConsent)

        controller.decide(granted = true)
        assertEquals(TrackingConsentState.NoUser, controller.state.value)
    }

    @Test
    fun `a decision on an older wording is asked again`() {
        store.save("ana", TrackingDecision(granted = true, decidedAtMillis = 1L, version = 0))

        controller.userChanged("ana")

        assertEquals(TrackingConsentState.Undecided("ana"), controller.state.value)
        assertFalse(tracker.hasConsent)
    }

    @Test
    fun `decisions are encoded and decoded`() {
        val decision = TrackingDecision(granted = true, decidedAtMillis = 42L, version = 3)

        assertEquals(decision, TrackingDecision.decode(decision.encode()))
        assertNull(TrackingDecision.decode("garbage"))
        assertNull(TrackingDecision.decode(null))
    }
}

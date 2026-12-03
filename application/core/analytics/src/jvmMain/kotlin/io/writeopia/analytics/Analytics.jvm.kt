package io.writeopia.analytics

import com.posthog.java.PostHog
import java.util.UUID
import java.util.prefs.Preferences

actual object Analytics : AnalyticsTracker {
    private var client: PostHog? = null

    // Closed until the app confirms the user is in the open/online space (the private space
    // promises "no telemetry" in its own UI copy) and the user agreed to tracking.
    private val gate = TrackingGate()

    // The Java SDK has no built-in anonymous id (unlike the JS/mobile SDKs): one is kept for
    // the process, and replaced by the real id once `identify` is called.
    private var distinctId: String = UUID.randomUUID().toString()

    /** Starts the PostHog SDK. Call once, from the desktop app's entry point. */
    fun setup() {
        if (client != null) return
        client = PostHog.Builder(POSTHOG_PROJECT_TOKEN)
            .host("https://eu.i.posthog.com")
            .build()
        // The Java SDK batches captures and sends them after a delay; without this, events
        // captured right before the app closes can be lost when the process exits.
        Runtime.getRuntime().addShutdownHook(Thread { client?.shutdown() })
    }

    actual override fun capture(event: String, properties: Map<String, Any?>) {
        if (!gate.isOpen) return
        client?.capture(distinctId, event, properties.filterValuesNotNull())
    }

    actual override fun identify(distinctId: String, properties: Map<String, Any?>) {
        if (!gate.isOpen) return
        this.distinctId = distinctId
        client?.identify(distinctId, properties.filterValuesNotNull())
    }

    actual override fun setEnabled(enabled: Boolean) {
        gate.onlineSpace = enabled
    }

    actual override fun setConsent(granted: Boolean) {
        gate.consent = granted
    }
}

private fun Map<String, Any?>.filterValuesNotNull(): Map<String, Any> =
    entries.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

/** The decisions in the Java preferences (node `io/writeopia/analytics`), like the tabs. */
class PrefsTrackingConsentStore(
    private val prefs: Preferences = Preferences.userRoot().node("io/writeopia/analytics"),
) : TrackingConsentStore {
    override fun load(userId: String): TrackingDecision? =
        runCatching { prefs.get(key(userId), null) }.getOrNull()?.let(TrackingDecision::decode)

    override fun save(userId: String, decision: TrackingDecision) {
        runCatching {
            prefs.put(key(userId), decision.encode())
            prefs.flush()
        }
    }

    // Keys are at most 80 characters; user ids are far shorter.
    private fun key(userId: String) = "consent.${userId.take(60)}"
}

actual fun platformTrackingConsentStore(): TrackingConsentStore = PrefsTrackingConsentStore()

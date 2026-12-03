package io.writeopia.analytics

import android.content.Context
import android.content.SharedPreferences
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig

actual object Analytics : AnalyticsTracker {
    private var isSetUp = false

    // Closed until the app confirms the user is in the open/online space (the private space
    // promises "no telemetry" in its own UI copy) and the user agreed to tracking.
    private val gate = TrackingGate()

    /** Starts the PostHog SDK. Call once, from Application.onCreate(). */
    fun setup(context: Context) {
        AndroidTrackingConsentStore.init(context)
        if (isSetUp) return
        isSetUp = true

        // Capturing starts opted out, and the SDK's own automatic events (lifecycle, screen
        // views, deep links) are disabled outright: setup() runs before a space is chosen and
        // before the user's consent is known, and none of that is gated by capture() below.
        val config = PostHogAndroidConfig(
            projectToken = POSTHOG_PROJECT_TOKEN,
            host = "https://eu.i.posthog.com",
            captureApplicationLifecycleEvents = false,
            captureDeepLinks = false,
            captureScreenViews = false
        ).apply {
            optOut = true
        }
        PostHogAndroid.setup(context, config)
        applyGate()
    }

    actual override fun capture(event: String, properties: Map<String, Any?>) {
        if (!gate.isOpen) return
        PostHog.capture(event = event, properties = properties.filterValuesNotNull())
    }

    actual override fun identify(distinctId: String, properties: Map<String, Any?>) {
        if (!gate.isOpen) return
        PostHog.identify(distinctId = distinctId, userProperties = properties.filterValuesNotNull())
    }

    actual override fun setEnabled(enabled: Boolean) {
        gate.onlineSpace = enabled
        applyGate()
    }

    actual override fun setConsent(granted: Boolean) {
        gate.consent = granted
        applyGate()
    }

    private fun applyGate() {
        if (!isSetUp) return
        if (gate.isOpen) PostHog.optIn() else PostHog.optOut()
    }
}

private fun Map<String, Any?>.filterValuesNotNull(): Map<String, Any> =
    entries.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

/** The decisions in their own SharedPreferences file; in memory until [init] runs. */
object AndroidTrackingConsentStore : TrackingConsentStore {
    private var prefs: SharedPreferences? = null
    private val memory = InMemoryTrackingConsentStore()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences("io.writeopia.analytics", Context.MODE_PRIVATE)
        }
    }

    override fun load(userId: String): TrackingDecision? =
        prefs?.getString(key(userId), null)?.let(TrackingDecision::decode) ?: memory.load(userId)

    override fun save(userId: String, decision: TrackingDecision) {
        prefs?.edit()?.putString(key(userId), decision.encode())?.apply() ?: memory.save(userId, decision)
    }

    private fun key(userId: String) = "consent.$userId"
}

actual fun platformTrackingConsentStore(): TrackingConsentStore = AndroidTrackingConsentStore

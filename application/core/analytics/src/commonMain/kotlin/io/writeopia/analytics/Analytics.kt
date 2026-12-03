package io.writeopia.analytics

interface AnalyticsTracker {
    fun capture(event: String, properties: Map<String, Any?> = emptyMap())

    fun identify(distinctId: String, properties: Map<String, Any?> = emptyMap())

    /**
     * The private/offline space promises "no telemetry" in its own UI copy, so capture/identify
     * must be a no-op there. Off by default; flipped on only once the open/online space is
     * positively confirmed.
     */
    fun setEnabled(enabled: Boolean)

    /**
     * Whether the signed-in user agreed to usage tracking (LGPD/GDPR opt-in). Nothing is sent
     * without it, in any space. Off by default; [TrackingConsentController] sets it from the
     * user's stored decision.
     */
    fun setConsent(granted: Boolean)
}

/**
 * The two switches every real tracker obeys: events go out only in the online space and only
 * with the user's consent.
 */
class TrackingGate {
    var onlineSpace: Boolean = false
    var consent: Boolean = false

    val isOpen: Boolean get() = onlineSpace && consent
}

// Only the desktop (JVM) and Android targets send events to PostHog; every other target is a no-op.
expect object Analytics : AnalyticsTracker {
    override fun capture(event: String, properties: Map<String, Any?>)

    override fun identify(distinctId: String, properties: Map<String, Any?>)

    override fun setEnabled(enabled: Boolean)

    override fun setConsent(granted: Boolean)
}

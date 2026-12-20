package io.writeopia.analytics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * What a user answered when asked about usage tracking, kept per user on the device: the answer,
 * when it was given and which wording ([TrackingConsentController.CONSENT_VERSION]) was shown.
 */
data class TrackingDecision(
    val granted: Boolean,
    val decidedAtMillis: Long,
    val version: Int,
) {
    fun encode(): String = "$granted|$decidedAtMillis|$version"

    companion object {
        fun decode(value: String?): TrackingDecision? {
            val parts = value?.split("|") ?: return null
            if (parts.size != 3) return null
            return TrackingDecision(
                granted = parts[0].toBooleanStrictOrNull() ?: return null,
                decidedAtMillis = parts[1].toLongOrNull() ?: return null,
                version = parts[2].toIntOrNull() ?: return null,
            )
        }
    }
}

interface TrackingConsentStore {
    fun load(userId: String): TrackingDecision?

    fun save(userId: String, decision: TrackingDecision)
}

class InMemoryTrackingConsentStore : TrackingConsentStore {
    private val decisions = mutableMapOf<String, TrackingDecision>()

    override fun load(userId: String): TrackingDecision? = decisions[userId]

    override fun save(userId: String, decision: TrackingDecision) {
        decisions[userId] = decision
    }
}

sealed interface TrackingConsentState {
    /** No online user: nothing to ask, nothing is tracked. */
    data object NoUser : TrackingConsentState

    /** An online user who was never asked (or was asked an older wording): the app asks. */
    data class Undecided(val userId: String) : TrackingConsentState

    data class Decided(val userId: String, val granted: Boolean) : TrackingConsentState
}

/**
 * The usage-tracking opt-in of the online user. Each user decides once, on this device; the
 * answer is kept per user id, can be changed in the settings, and is what turns the tracker's
 * consent on or off. Until a user says yes, nothing is sent.
 */
@OptIn(ExperimentalTime::class)
class TrackingConsentController(
    private val tracker: AnalyticsTracker,
    private val store: TrackingConsentStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _state = MutableStateFlow<TrackingConsentState>(TrackingConsentState.NoUser)
    val state: StateFlow<TrackingConsentState> = _state.asStateFlow()

    /** The online user changed: a sign-in, a cold start in the online space, or none (offline). */
    fun userChanged(userId: String?) {
        val decision = userId?.let(store::load)?.takeIf { it.version == CONSENT_VERSION }
        _state.value = when {
            userId == null -> TrackingConsentState.NoUser
            decision == null -> TrackingConsentState.Undecided(userId)
            else -> TrackingConsentState.Decided(userId, decision.granted)
        }
        tracker.setConsent(decision?.granted == true)
    }

    /** The current user answered, in the consent dialog or in the settings. */
    fun decide(granted: Boolean) {
        val userId = when (val current = _state.value) {
            is TrackingConsentState.Undecided -> current.userId
            is TrackingConsentState.Decided -> current.userId
            TrackingConsentState.NoUser -> return
        }
        store.save(userId, TrackingDecision(granted, now(), CONSENT_VERSION))
        _state.value = TrackingConsentState.Decided(userId, granted)
        tracker.setConsent(granted)
    }

    companion object {
        /** Bump when the consent text changes in substance: everyone is asked again. */
        const val CONSENT_VERSION = 1
    }
}

/** Where each platform keeps the decisions (Java preferences, SharedPreferences, or memory). */
expect fun platformTrackingConsentStore(): TrackingConsentStore

/** The app's single consent controller, over [Analytics]. */
object TrackingConsent {
    val controller: TrackingConsentController by lazy {
        TrackingConsentController(Analytics, platformTrackingConsentStore())
    }
}

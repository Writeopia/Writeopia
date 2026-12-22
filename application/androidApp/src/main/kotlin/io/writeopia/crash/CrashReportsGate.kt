package io.writeopia.crash

/** The crash reporter behind [CrashReportsGate]. */
interface CrashReporter {

    /** Whether reports are sent. The reporter remembers it between launches. */
    var isCollectionEnabled: Boolean

    /** Starts catching crashes. Returns false when the app was built without a configuration. */
    fun start(): Boolean

    /** Deletes the reports of previous launches that weren't sent, then calls [onDiscarded]. */
    fun discardUnsentReports(onDiscarded: () -> Unit)
}

/**
 * Lets crash reports out only while they are allowed. The reporter isn't even started before that.
 *
 * With the collection off, the reporter still keeps the crashes on the device and sends them once
 * it is turned on. A crash of the private space must never be sent, so what was kept is deleted
 * before turning the collection on.
 *
 * Not thread safe: call it, and [CrashReporter.discardUnsentReports] back, on the main thread.
 */
class CrashReportsGate(private val reporter: CrashReporter) {

    private enum class State { NOT_STARTED, DISCARDING, STARTED, UNAVAILABLE }

    private var state = State.NOT_STARTED
    private var allowed = false

    fun setAllowed(allowed: Boolean) {
        this.allowed = allowed

        when (state) {
            State.NOT_STARTED -> if (allowed) start()
            State.STARTED -> reporter.isCollectionEnabled = allowed
            // The answer in `allowed` is applied when the discard ends.
            State.DISCARDING, State.UNAVAILABLE -> Unit
        }
    }

    private fun start() {
        when {
            !reporter.start() -> state = State.UNAVAILABLE

            // It was on in the last launch: the unsent reports are of a connected workspace.
            reporter.isCollectionEnabled -> state = State.STARTED

            else -> {
                state = State.DISCARDING
                reporter.discardUnsentReports {
                    state = State.STARTED
                    reporter.isCollectionEnabled = allowed
                }
            }
        }
    }
}

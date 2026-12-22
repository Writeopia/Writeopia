package io.writeopia.crash

import io.writeopia.sdk.models.workspace.Workspace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashReportsGateTest {

    @Test
    fun `the reporter is not started in the private space`() {
        val reporter = FakeReporter()

        CrashReportsGate(reporter).setAllowed(false)

        assertEquals(emptyList(), reporter.calls)
    }

    @Test
    fun `reports kept before connecting are deleted before the collection is on`() {
        val reporter = FakeReporter()

        CrashReportsGate(reporter).setAllowed(true)
        assertEquals(listOf("start", "discard"), reporter.calls)

        reporter.finishDiscard()
        assertEquals(listOf("start", "discard", "enabled=true"), reporter.calls)
    }

    @Test
    fun `reports of a connected workspace survive the next launch`() {
        val reporter = FakeReporter(enabledInLastLaunch = true)

        CrashReportsGate(reporter).setAllowed(true)

        assertEquals(listOf("start"), reporter.calls)
        assertTrue(reporter.isCollectionEnabled)
    }

    @Test
    fun `leaving the connected workspace turns the collection off and coming back turns it on`() {
        val reporter = FakeReporter(enabledInLastLaunch = true)
        val gate = CrashReportsGate(reporter)
        gate.setAllowed(true)

        gate.setAllowed(false)
        assertFalse(reporter.isCollectionEnabled)

        gate.setAllowed(true)
        assertTrue(reporter.isCollectionEnabled)
        assertEquals(listOf("start", "enabled=false", "enabled=true"), reporter.calls)
    }

    @Test
    fun `leaving while the old reports are deleted keeps the collection off`() {
        val reporter = FakeReporter()
        val gate = CrashReportsGate(reporter)

        gate.setAllowed(true)
        gate.setAllowed(false)
        reporter.finishDiscard()

        assertFalse(reporter.isCollectionEnabled)
    }

    @Test
    fun `nothing is called on a reporter without configuration`() {
        val reporter = FakeReporter(available = false)
        val gate = CrashReportsGate(reporter)

        gate.setAllowed(true)
        gate.setAllowed(false)
        gate.setAllowed(true)

        assertEquals(listOf("start"), reporter.calls)
    }

    @Test
    fun `only a workspace of the backend is connected`() {
        assertTrue(isConnectedWorkspace("workspace-id"))
        assertFalse(isConnectedWorkspace(Workspace.disconnectedWorkspace().id))
        assertFalse(isConnectedWorkspace(null))
    }

    private class FakeReporter(
        private val available: Boolean = true,
        enabledInLastLaunch: Boolean = false,
    ) : CrashReporter {
        val calls = mutableListOf<String>()
        private var onDiscarded: () -> Unit = {}

        override var isCollectionEnabled: Boolean = enabledInLastLaunch
            set(value) {
                field = value
                calls.add("enabled=$value")
            }

        override fun start(): Boolean {
            calls.add("start")
            return available
        }

        override fun discardUnsentReports(onDiscarded: () -> Unit) {
            calls.add("discard")
            this.onDiscarded = onDiscarded
        }

        fun finishDiscard() = onDiscarded()
    }
}

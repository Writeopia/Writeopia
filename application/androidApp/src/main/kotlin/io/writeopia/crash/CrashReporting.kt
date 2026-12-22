package io.writeopia.crash

import android.content.Context
import io.writeopia.persistence.room.data.daos.WorkspaceDao
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Crash reports (Firebase Crashlytics), only while a connected workspace is selected: nothing is
 * sent from the private space, nor before a space is chosen or after signing out.
 */
class CrashReporting(
    context: Context,
    private val workspaceDao: WorkspaceDao,
    private val gate: CrashReportsGate = CrashReportsGate(FirebaseCrashReporter(context)),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {

    fun start() {
        scope.launch {
            workspaceDao.listenForCurrentWorkspace()
                .map { workspace -> isConnectedWorkspace(workspace?.id) }
                .distinctUntilChanged()
                .collect(gate::setAllowed)
        }
    }
}

/** Whether [workspaceId] is of the backend, not the private space or no workspace at all. */
internal fun isConnectedWorkspace(workspaceId: String?): Boolean =
    workspaceId != null && workspaceId != Workspace.disconnectedWorkspace().id

package io.writeopia.auth.core.manager

import io.writeopia.auth.core.exceptions.NotWorkspaceAdminException
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace

/** Why deleting a workspace failed, for the message of the confirmation dialog. */
enum class DeleteWorkspaceError {
    /** The backend says the user isn't an admin of the workspace. */
    NOT_ADMIN,

    /** Anything else (no connection, server error): trying again may work. */
    FAILED;

    companion object {
        fun of(result: ResultData<*>): DeleteWorkspaceError =
            if ((result as? ResultData.Error)?.exception is NotWorkspaceAdminException) NOT_ADMIN else FAILED
    }
}

/**
 * The workspace open in the app as the backend lists it, so with the user's role in it: the
 * copy stored on the device has no role on some platforms (SQLDelight keeps it empty). Null
 * while the list isn't loaded or doesn't hold it.
 */
fun currentWorkspaceWithRole(stored: Workspace?, available: ResultData<List<Workspace>>): Workspace? {
    if (stored == null || available !is ResultData.Complete) return null
    return available.data.firstOrNull { it.id == stored.id }
}

package io.writeopia.api.core.workspaces.models

enum class AddUserResult {
    SUCCESS,
    USER_NOT_FOUND,
    USER_ALREADY_IN_WORKSPACE,

    /** The role isn't one of Role's. */
    INVALID_ROLE,

    /** The user is the workspace's last admin and the new role would leave it without one. */
    LAST_ADMIN
}

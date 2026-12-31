package io.writeopia.api.core.auth.models

import kotlinx.serialization.Serializable

/** A user as the admin web app sees it. Never carries the password, the salt or a code. */
@Serializable
data class AdminUserApi(
    val id: String,
    val name: String,
    val username: String,
    val email: String,
    /** Epoch milliseconds. */
    val createdAt: Long,
    val tier: String,
    /** A [UserStatus]. */
    val status: String,
    val systemAdmin: Boolean,
)

@Serializable
data class AdminUsersPageApi(
    val users: List<AdminUserApi>,
    /** How many users the search finds, in all the pages. */
    val total: Long,
)

@Serializable
data class AdminWorkspaceApi(
    val id: String,
    val name: String,
    /** The role of the user in the workspace. */
    val role: String,
    val status: String,
)

@Serializable
data class AdminUserDetailsApi(
    val user: AdminUserApi,
    val workspaces: List<AdminWorkspaceApi>,
    /** The providers the user signs in with besides the password: GOOGLE, APPLE. */
    val signInProviders: List<String>,
    val activeSessions: Long,
    /** When the deletion of the account was requested, in epoch milliseconds. */
    val deletionRequestedAt: Long?,
)

package io.writeopia.auth.core.exceptions

/**
 * Exceptions related to adding users to workspaces
 */
class UserAlreadyInWorkspaceException : Exception("User is already in this workspace")

class UserNotFoundException : Exception("User not found")

class LastAdminException : Exception("Cannot change role: workspace must have at least one admin")

/** The backend refused to delete the workspace: the user isn't one of its admins. */
class NotWorkspaceAdminException : Exception("Only an admin of the workspace can delete it")

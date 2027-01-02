package io.writeopia.api.core.auth.utils

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.writeopia.sql.WriteopiaDbBackend
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("SystemAdminAuth")

/** The value of `user_permission.permission` that opens the admin web app. */
const val PERMISSION_SYSTEM_ADMIN = "system_admin"

const val SYSTEM_ADMIN_REQUIRED_MESSAGE = "This requires the system_admin permission"

const val ACCOUNT_SUSPENDED_MESSAGE = "Account is suspended"

/**
 * The id of the signed-in user, when they are a system admin. Otherwise null, with the answer
 * already sent: 401 without a valid token, 403 without the permission.
 *
 * Stricter than the other routes, since it opens the data of every user: the signature of the
 * token is verified here too, not only by the API Gateway, the permission is read from the
 * database on every request, and debug mode skips neither.
 *
 * @param debugMode If true, the token is also read from the Authorization header and the cookie,
 * as there is no API Gateway in front.
 */
suspend fun ApplicationCall.requireSystemAdmin(
    writeopiaDb: WriteopiaDbBackend,
    debugMode: Boolean = false,
): String? {
    val userId = getForwardedToken(debugMode)?.let { JwtConfig.extractUserId(it) }
    if (userId.isNullOrEmpty()) {
        respond(HttpStatusCode.Unauthorized, "Authentication required")
        return null
    }

    if (writeopiaDb.userPermissionQueries.hasPermission(userId, PERMISSION_SYSTEM_ADMIN).executeAsOne()) {
        return userId
    }

    logger.warn("Admin request denied - user {} is not a system admin", userId)
    respond(HttpStatusCode.Forbidden, SYSTEM_ADMIN_REQUIRED_MESSAGE)
    return null
}

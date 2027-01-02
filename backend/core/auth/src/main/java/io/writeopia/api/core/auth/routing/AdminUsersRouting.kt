package io.writeopia.api.core.auth.routing

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.toApi
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.service.AdminActionResult
import io.writeopia.api.core.auth.service.AdminUserService
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.NotConfiguredAppleAuthorization
import io.writeopia.api.core.auth.utils.requireSystemAdmin
import io.writeopia.connection.logger
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend

private const val DEFAULT_PAGE_SIZE = 25L
private const val MAX_PAGE_SIZE = 100L

/**
 * The API of the admin web app (WriteopiaAdmin): every route needs a signed-in user with the
 * `system_admin` permission (requireSystemAdmin). The older routes of [adminProtectedRoute], under
 * the same path, keep their own key.
 *
 * - `GET session`: the signed-in admin; 403 tells the web app the user isn't one.
 * - `GET users?query=&status=&tier=&limit=&offset=`: lists and searches the users.
 * - `GET users/{userId}`: one user, with workspaces, sign-in providers and sessions.
 * - `POST users/{userId}/suspend`, `activate`, `sign-out`, `password-reset`: 204 when done.
 * - `DELETE users/{userId}`: starts the deletion of the account, 202.
 */
fun Route.adminUsersRoute(
    writeopiaDb: WriteopiaDbBackend,
    debugMode: Boolean = false,
    appleAuthorization: AppleAuthorizationClient = NotConfiguredAppleAuthorization,
) {
    /** Checks the permission, then runs [action] on the user of the path and answers its result. */
    suspend fun RoutingContext.adminAction(
        name: String,
        success: HttpStatusCode = HttpStatusCode.NoContent,
        action: suspend (userId: String) -> AdminActionResult,
    ) {
        val adminId = call.requireSystemAdmin(writeopiaDb, debugMode) ?: return
        val userId = call.parameters["userId"].orEmpty()
        val result = action(userId)

        // The trail of who did what to whom.
        logger.info("[Admin] $name by admin $adminId on user $userId: $result")
        call.respondResult(result, success)
    }

    route("/api/auth/admin") {
        get("/session") {
            val adminId = call.requireSystemAdmin(writeopiaDb, debugMode) ?: return@get
            val admin = writeopiaDb.getUserById(adminId)

            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (admin == null) call.respond(HttpStatusCode.NotFound) else call.respond(admin.toApi())
        }

        get("/users") {
            call.requireSystemAdmin(writeopiaDb, debugMode) ?: return@get
            val parameters = call.request.queryParameters

            val status = parameters["status"]?.takeIf { it.isNotBlank() }?.let { value ->
                UserStatus.entries.find { it.value == value }
                    ?: return@get call.respond(HttpStatusCode.BadRequest, "Unknown status")
            }
            val tier = parameters["tier"]?.takeIf { it.isNotBlank() }?.let { value ->
                Tier.entries.find { it.tierName() == value }
                    ?: return@get call.respond(HttpStatusCode.BadRequest, "Unknown tier")
            }

            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(
                AdminUserService.search(
                    writeopiaDb,
                    query = parameters["query"].orEmpty().trim(),
                    status = status,
                    tier = tier,
                    limit = (parameters["limit"]?.toLongOrNull() ?: DEFAULT_PAGE_SIZE).coerceIn(1, MAX_PAGE_SIZE),
                    offset = (parameters["offset"]?.toLongOrNull() ?: 0).coerceAtLeast(0),
                )
            )
        }

        get("/users/{userId}") {
            call.requireSystemAdmin(writeopiaDb, debugMode) ?: return@get
            val details = AdminUserService.details(writeopiaDb, call.parameters["userId"].orEmpty())

            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (details == null) call.respond(HttpStatusCode.NotFound, "User not found") else call.respond(details)
        }

        post("/users/{userId}/suspend") {
            adminAction("suspend") { AdminUserService.suspendUser(writeopiaDb, it) }
        }

        post("/users/{userId}/activate") {
            adminAction("activate") { AdminUserService.activateUser(writeopiaDb, it) }
        }

        post("/users/{userId}/sign-out") {
            adminAction("sign-out") { AdminUserService.signOutUser(writeopiaDb, it) }
        }

        post("/users/{userId}/password-reset") {
            adminAction("password-reset") { AdminUserService.sendPasswordReset(writeopiaDb, it) }
        }

        delete("/users/{userId}") {
            adminAction("delete", success = HttpStatusCode.Accepted) {
                AdminUserService.deleteUser(writeopiaDb, it, appleAuthorization)
            }
        }
    }
}

private suspend fun ApplicationCall.respondResult(result: AdminActionResult, success: HttpStatusCode) {
    when (result) {
        AdminActionResult.Done -> respond(success)
        AdminActionResult.NotFound -> respond(HttpStatusCode.NotFound, "User not found")
        AdminActionResult.WrongStatus ->
            respond(HttpStatusCode.Conflict, "The status of the account doesn't allow this")
        AdminActionResult.TargetIsSystemAdmin ->
            respond(HttpStatusCode.Conflict, "A system admin can't be suspended or deleted here")
        AdminActionResult.EmailNotSent ->
            respond(HttpStatusCode.BadGateway, "The email could not be sent")
    }
}

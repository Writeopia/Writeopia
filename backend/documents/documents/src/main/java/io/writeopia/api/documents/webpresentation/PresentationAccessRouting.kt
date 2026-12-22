package io.writeopia.api.documents.webpresentation

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.writeopia.api.core.auth.utils.requirePremiumUserId
import io.writeopia.api.core.auth.utils.requireUserId
import io.writeopia.api.core.workspaces.utils.isMember
import io.writeopia.api.core.workspaces.utils.runIfMember
import io.writeopia.api.documents.access.ItemAccessService
import io.writeopia.api.documents.access.ItemType
import io.writeopia.api.documents.access.SharedItem
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.sdk.serialization.request.ShareItemRequest
import io.writeopia.sdk.serialization.response.ItemAccessResponse
import io.writeopia.sdk.serialization.response.SharedPresentationResponse
import io.writeopia.sql.WriteopiaDbBackend

/**
 * Who opens a presentation: any member of its workspace shares it with people outside, by email,
 * and those open it here with a free account.
 */
fun Routing.presentationAccessRoute(
    writeopiaDb: WriteopiaDbBackend,
    storage: WebPresentationStorage,
    debug: Boolean = false,
    webappUrl: String = System.getenv("WRITEOPIA_WEBAPP_URL")?.trimEnd('/')?.ifBlank { null } ?: DEFAULT_WEBAPP_URL,
) {
    val service = WebPresentationsService(writeopiaDb, storage)
    val access = ItemAccessService(writeopiaDb)

    fun pageOf(presentationId: String) = "$webappUrl/shared/presentation/$presentationId"

    fun accessOf(presentation: WebPresentationRow, error: String? = null) = ItemAccessResponse(
        visibility = if (presentation.published) {
            ItemAccessResponse.VISIBILITY_PUBLIC
        } else {
            ItemAccessResponse.VISIBILITY_WORKSPACE
        },
        link = if (presentation.published) presentation.url else pageOf(presentation.id),
        people = access.people(ItemType.PRESENTATION, presentation.id, presentation.workspaceId),
        error = error,
    )

    /** Runs [block] with the presentation of the path, for a premium member of its workspace. */
    suspend fun RoutingContext.withPresentation(block: suspend (userId: String, WebPresentationRow) -> Unit) {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val presentation = writeopiaDb.webPresentation(presentationId, workspaceId)
            if (presentation == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    ItemAccessResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            } else {
                block(userId, presentation)
            }
        }
    }

    get("/${EndPoints.webPresentationAccess()}") {
        withPresentation { _, presentation -> call.respond(HttpStatusCode.OK, accessOf(presentation)) }
    }

    post("/${EndPoints.webPresentationAccess()}") {
        withPresentation { userId, presentation ->
            val item = SharedItem(
                type = ItemType.PRESENTATION,
                id = presentation.id,
                workspaceId = presentation.workspaceId,
                title = presentation.title,
                url = pageOf(presentation.id),
            )
            val email = call.receive<ShareItemRequest>().email
            val result = access.share(item, email, userId) {
                !writeopiaDb.isWorkspaceClosed(item.workspaceId, debug) &&
                    (debug || writeopiaDb.isMember(userId, item.workspaceId)) &&
                    writeopiaDb.webPresentation(item.id, item.workspaceId) != null
            }
            when (result) {
                ItemAccessService.ShareResult.Shared -> call.respond(HttpStatusCode.OK, accessOf(presentation))

                is ItemAccessService.ShareResult.Refused ->
                    call.respond(HttpStatusCode.BadRequest, accessOf(presentation, result.message))

                is ItemAccessService.ShareResult.TooManyInvitations ->
                    call.respond(HttpStatusCode.TooManyRequests, accessOf(presentation, result.message))
            }
        }
    }

    delete("/${EndPoints.webPresentationAccessPerson()}") {
        withPresentation { _, presentation ->
            access.remove(
                ItemType.PRESENTATION,
                presentation.id,
                presentation.workspaceId,
                accessId = call.pathParameters["accessId"].orEmpty(),
            )
            call.respond(HttpStatusCode.OK, accessOf(presentation))
        }
    }

    // No premium and no membership asked: this is what someone outside the workspace opens.
    get("/${EndPoints.sharedPresentation()}") {
        val userId = call.requireUserId(debug) ?: return@get
        val presentation = writeopiaDb.webPresentationOfAnyWorkspace(call.pathParameters["presentationId"].orEmpty())
            ?.takeUnless { writeopiaDb.isWorkspaceClosed(it.workspaceId, debug) }
        val shared = presentation?.let { access.accessOf(userId, ItemType.PRESENTATION, it.id) }
        val url = when {
            presentation == null -> null
            shared != null || writeopiaDb.isMember(userId, presentation.workspaceId) ->
                service.link(presentation.workspaceId, presentation.id)
            // Only the public link, never one to the private page: it may be unpublished meanwhile.
            presentation.published -> presentation.url
            else -> null
        }

        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (presentation == null || url == null) {
            // The same answer whether it exists or not, so the ids of others' can't be probed.
            call.respond(
                HttpStatusCode.NotFound,
                SharedPresentationResponse(error = "This presentation doesn't exist or isn't shared with you.")
            )
        } else {
            call.respond(
                HttpStatusCode.OK,
                SharedPresentationResponse(
                    id = presentation.id,
                    title = presentation.title,
                    sharedBy = shared?.sharedBy,
                    url = url,
                )
            )
        }
    }
}

private const val DEFAULT_WEBAPP_URL = "https://app.writeopia.io"

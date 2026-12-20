package io.writeopia.api.core.auth.routing

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.routing.application
import io.ktor.server.application.call
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.writeopia.connection.logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

const val APPLE_RELAY_PATH = "/api/auth/login/apple/callback"

/**
 * The Return URL of the apps' Services ID (`io.writeopia.apps`): Apple posts its answer here
 * (`response_mode=form_post`) and this route hands it to the app that asked, with a 303 to the
 * address the `state` names. Android and the desktop have no Apple SDK and Apple returns only to
 * a registered `https` URL, so they can't receive the answer themselves.
 *
 * Only the targets of [AppleRelayTarget] are accepted, so the answer can't be sent to another
 * site. Nothing is kept or verified here: the app sends the answer to `/api/auth/login/apple`
 * with the raw nonce, which never left it, so an intercepted answer is of no use.
 */
fun Routing.appleSignInRelayRoute() {
    // Apple's page posts the form from https://appleid.apple.com, and the CORS plugin, which only
    // allows our own sites, refuses any request whose Origin it doesn't know with 403 before
    // routing. So the relay answers in the Setup phase, which runs before the plugins: a navigation
    // of the browser needs no CORS, and allowing Apple's origin in the CORS plugin would allow it
    // on every route.
    application.intercept(ApplicationCallPipeline.Setup) {
        if (call.request.httpMethod == HttpMethod.Post && call.request.path() == APPLE_RELAY_PATH) {
            relay(call)
            finish()
        }
    }
}

private suspend fun relay(call: ApplicationCall) {
    val form = try {
        call.receiveParameters()
    } catch (e: Exception) {
        // The type only: a decoding error's message may quote the form, code and identity token included.
        logger.info("Apple relay: unreadable form (${e::class.simpleName})")
        null
    }

    val state = form?.get("state")
    val target = state?.let(AppleRelayTarget::parse)
    if (form == null || state == null || target == null) {
        call.respondText(RELAY_ERROR_HTML, ContentType.Text.Html, HttpStatusCode.BadRequest)
        return
    }

    call.response.header(HttpHeaders.CacheControl, "no-store")
    call.response.header("Referrer-Policy", "no-referrer")
    // 303, not 302: the browser must follow Apple's form post with a GET.
    call.response.header(
        HttpHeaders.Location,
        AppleRelayTarget.redirectUrl(
            target = target,
            state = state,
            code = form["code"],
            idToken = form["id_token"],
            name = AppleRelayTarget.nameOf(form["user"]),
            error = form["error"],
        ),
    )
    call.respond(HttpStatusCode.SeeOther)
}

/** Where the relay may send Apple's answer, read from the `state` of the authorization request. */
sealed interface AppleRelayTarget {
    /** The desktop app's loopback server, `http://127.0.0.1:<port>/callback`. */
    data class Desktop(val port: Int) : AppleRelayTarget

    /** The Android app's deep link, `io.writeopia.auth:/apple`. */
    data object Android : AppleRelayTarget

    companion object {
        const val ANDROID_REDIRECT = "io.writeopia.auth:/apple"

        private val STATE = Regex("^(a|d(\\d{4,5}))\\.[A-Za-z0-9_-]{16,128}$")

        /** The target of a `<target>.<random>` state, or null when it names none of ours. */
        fun parse(state: String): AppleRelayTarget? {
            val match = STATE.matchEntire(state) ?: return null
            val port = match.groupValues[2]
            if (port.isEmpty()) return Android
            return port.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(::Desktop)
        }

        fun redirectUrl(
            target: AppleRelayTarget,
            state: String,
            code: String?,
            idToken: String?,
            name: String?,
            error: String?,
        ): String {
            val base = when (target) {
                is Desktop -> "http://127.0.0.1:${target.port}/callback"
                Android -> ANDROID_REDIRECT
            }
            // The query is written by hand: URLBuilder turns `io.writeopia.auth:/apple` into
            // `io.writeopia.auth://localhost/apple`.
            val query = Parameters.build {
                append("state", state)
                if (error != null) {
                    append("error", error)
                } else {
                    code?.takeIf { it.isNotBlank() }?.let { append("code", it) }
                    idToken?.takeIf { it.isNotBlank() }?.let { append("id_token", it) }
                    name?.let { append("name", it) }
                }
            }.formUrlEncode()
            return "$base?$query"
        }

        /**
         * The full name in Apple's `user` field, sent on the first authorization only:
         * `{"name":{"firstName":"Ana","lastName":"Silva"},"email":"…"}`. Null when absent or empty.
         */
        fun nameOf(user: String?): String? {
            if (user.isNullOrBlank()) return null
            return try {
                val name = Json.parseToJsonElement(user).jsonObject["name"]?.jsonObject ?: return null
                listOfNotNull(
                    name["firstName"]?.jsonPrimitive?.content,
                    name["lastName"]?.jsonPrimitive?.content,
                ).joinToString(" ") { it.trim() }.trim().takeIf { it.isNotEmpty() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

private val RELAY_ERROR_HTML = """
    <!DOCTYPE html><html><head><meta charset="utf-8"><title>Writeopia</title></head>
    <body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; text-align: center; padding-top: 80px;">
    <h2>Sign in was not completed</h2><p>Return to Writeopia and try again.</p>
    </body></html>
""".trimIndent()

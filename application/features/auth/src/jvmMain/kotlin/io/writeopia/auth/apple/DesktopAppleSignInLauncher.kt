package io.writeopia.auth.apple

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@Composable
actual fun rememberAppleSignInLauncher(): AppleSignInLauncher? {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler) { DesktopAppleSignInLauncher(openUrl = uriHandler::openUri) }
}

/**
 * Desktop Sign in with Apple: opens Apple's page in the system browser and waits on a loopback
 * HTTP server (`http://127.0.0.1:<random port>/callback`) for the backend's relay, which
 * redirects the browser there with Apple's answer. The port travels in the state (`d<port>.…`),
 * the only thing the relay reads to know where to send it.
 */
class DesktopAppleSignInLauncher(
    private val openUrl: (String) -> Unit,
    // Longer than Google's: Apple may ask for the password and a code from another device.
    private val timeout: Duration = 5.minutes,
    private val authorizationFor: (target: String) -> AppleAuthorization = AppleNonces::authorization,
) : AppleSignInLauncher {

    @OptIn(ExperimentalCoroutinesApi::class) // getCompleted
    override suspend fun signIn(): AppleSignInResult = withContext(Dispatchers.IO) {
        val callback = CompletableDeferred<String?>()

        val server = try {
            HttpServer.create(InetSocketAddress(LOOPBACK_HOST, 0), 0)
        } catch (e: Exception) {
            return@withContext AppleSignInResult.Failure(e)
        }

        try {
            val port = server.address.port
            // The relay only redirects to unprivileged ports; the system's ephemeral ones always are.
            if (port !in 1024..65535) {
                return@withContext AppleSignInResult.Failure(IllegalStateException("Loopback port $port can't be used"))
            }
            val authorization = authorizationFor(AppleAuthorization.desktopTarget(port))

            server.createContext(CALLBACK_PATH) { exchange ->
                val query = exchange.requestURI.rawQuery
                // Only the relay's redirect of this attempt ends it: another request (a prefetch,
                // a stray tab, a forged one) is turned away and the sign-in goes on waiting.
                val isAnswer = exchange.requestMethod == "GET" &&
                    exchange.requestURI.path == CALLBACK_PATH &&
                    authorization.isAnswer(query)
                if (!isAnswer) {
                    respondHtml(exchange, NOT_FOUND_HTML, status = 404)
                    return@createContext
                }

                // Taken before the page is written, so a slow browser can't lose it to the timeout.
                callback.complete(query)
                val result = authorization.result(query)
                respondHtml(exchange, if (result is AppleSignInResult.Success) SUCCESS_HTML else ERROR_HTML)
            }
            server.start()

            try {
                openUrl(authorization.url())
            } catch (e: Exception) {
                // No browser to open (headless Linux, a broken default browser).
                return@withContext AppleSignInResult.Failure(e)
            }

            // An answer that came in just as the time ran out still counts.
            val query = withTimeoutOrNull(timeout) { callback.await() }
                ?: callback.takeIf { it.isCompleted }?.getCompleted()
                ?: return@withContext AppleSignInResult.Cancelled

            authorization.result(query)
        } finally {
            server.stop(1)
        }
    }

    private fun respondHtml(exchange: HttpExchange, html: String, status: Int = 200) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val CALLBACK_PATH = "/callback"

        val SUCCESS_HTML = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>Writeopia</title></head>
            <body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; text-align: center; padding-top: 80px;">
            <h2>Back to Writeopia</h2><p>Return to the app to continue. You can close this window.</p>
            </body></html>
        """.trimIndent()

        val NOT_FOUND_HTML = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>Writeopia</title></head>
            <body>Not found</body></html>
        """.trimIndent()

        val ERROR_HTML = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>Writeopia</title></head>
            <body style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; text-align: center; padding-top: 80px;">
            <h2>Sign in was not completed</h2><p>You can close this window and try again in the app.</p>
            </body></html>
        """.trimIndent()
    }
}

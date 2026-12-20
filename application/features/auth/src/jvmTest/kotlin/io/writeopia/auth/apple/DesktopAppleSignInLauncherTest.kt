package io.writeopia.auth.apple

import kotlinx.coroutines.runBlocking
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DesktopAppleSignInLauncherTest {

    private val http: HttpClient = HttpClient.newHttpClient()
    private val browserThreads = mutableListOf<Thread>()
    private val browserStatuses = mutableListOf<Int>()

    private fun query(raw: String?): Map<String, String> =
        raw.orEmpty().split("&").filter { it.isNotBlank() }.associate { pair ->
            val (key, value) = pair.split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            URLDecoder.decode(key, Charsets.UTF_8) to URLDecoder.decode(value, Charsets.UTF_8)
        }

    private fun encode(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8)}" }

    /**
     * Plays Apple and the backend's relay: reads the authorization URL, takes the port from the
     * state as the relay does, and sends the browser to the loopback server with each query.
     */
    private fun fakeBrowser(
        onParams: (Map<String, String>) -> Unit = {},
        answers: (Map<String, String>) -> List<Map<String, String>>,
    ): (String) -> Unit = { url ->
        val params = query(URI(url).rawQuery)
        onParams(params)
        val port = params.getValue("state").substringBefore('.').removePrefix("d")
        browserThreads += Thread {
            answers(params).forEach { answer ->
                val response = http.send(
                    HttpRequest.newBuilder(URI("http://127.0.0.1:$port/callback?${encode(answer)}")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
                )
                synchronized(browserStatuses) { browserStatuses += response.statusCode() }
            }
        }.also(Thread::start)
    }

    private fun browserAnswers(): List<Int> {
        browserThreads.forEach { it.join(5_000) }
        return synchronized(browserStatuses) { browserStatuses.toList() }
    }

    @Test
    fun `opens Apple's page with the apps' Services ID and the relay, and returns the credential`() = runBlocking {
        var authorizeParams = emptyMap<String, String>()
        var authorizeUrl = ""
        val launcher = DesktopAppleSignInLauncher(
            openUrl = { url ->
                authorizeUrl = url
                fakeBrowser(onParams = { authorizeParams = it }) { params ->
                    listOf(
                        mapOf(
                            "state" to params.getValue("state"),
                            "code" to "apple-code",
                            "id_token" to "apple-id-token",
                            "name" to "Ana Silva",
                        )
                    )
                }(url)
            },
            timeout = 5.seconds,
        )

        val result = launcher.signIn()

        val success = assertIs<AppleSignInResult.Success>(result)
        assertTrue(authorizeUrl.startsWith("https://appleid.apple.com/auth/authorize?"))
        assertEquals("io.writeopia.apps", authorizeParams["client_id"])
        assertEquals("https://writeopia.io/api/auth/login/apple/callback", authorizeParams["redirect_uri"])
        assertEquals("code id_token", authorizeParams["response_type"])
        assertEquals("form_post", authorizeParams["response_mode"])
        assertEquals("name email", authorizeParams["scope"])
        assertTrue(Regex("^d\\d{4,5}\\.[A-Za-z0-9_-]{43}$").matches(authorizeParams.getValue("state")))

        assertEquals("apple-id-token", success.credential.identityToken)
        assertEquals("apple-code", success.credential.authorizationCode)
        assertEquals("Ana Silva", success.credential.name)
        // Apple gets the hash of the nonce; the credential keeps the raw one for the backend.
        assertEquals(AppleNonces.sha256Hex(success.credential.nonce), authorizeParams["nonce"])
        assertEquals(listOf(200), browserAnswers())
    }

    @Test
    fun `a request with another state is turned away and the sign-in goes on waiting`() = runBlocking {
        val launcher = DesktopAppleSignInLauncher(
            openUrl = fakeBrowser { params ->
                listOf(
                    mapOf("state" to "d1234.forged-state-value-xyz", "code" to "evil", "id_token" to "evil"),
                    mapOf("state" to params.getValue("state"), "code" to "good", "id_token" to "token"),
                )
            },
            timeout = 5.seconds,
        )

        val result = assertIs<AppleSignInResult.Success>(launcher.signIn())

        assertEquals("good", result.credential.authorizationCode)
        assertNull(result.credential.name)
        assertEquals(listOf(404, 200), browserAnswers())
    }

    @Test
    fun `closing Apple's page is a cancellation, another error a failure`() = runBlocking {
        fun launcherAnswering(error: String) = DesktopAppleSignInLauncher(
            openUrl = fakeBrowser { params -> listOf(mapOf("state" to params.getValue("state"), "error" to error)) },
            timeout = 5.seconds,
        )

        assertIs<AppleSignInResult.Cancelled>(launcherAnswering("user_cancelled_authorize").signIn())
        val failure = assertIs<AppleSignInResult.Failure>(launcherAnswering("invalid_request").signIn())
        assertEquals("Apple returned: invalid_request", failure.error.message)
    }

    @Test
    fun `an answer without code or identity token is a failure`() = runBlocking<Unit> {
        val launcher = DesktopAppleSignInLauncher(
            openUrl = fakeBrowser { params -> listOf(mapOf("state" to params.getValue("state"), "code" to "c")) },
            timeout = 5.seconds,
        )

        assertIs<AppleSignInResult.Failure>(launcher.signIn())
    }

    @Test
    fun `no answer in time is a cancellation`() = runBlocking<Unit> {
        val launcher = DesktopAppleSignInLauncher(openUrl = {}, timeout = 200.milliseconds)

        assertIs<AppleSignInResult.Cancelled>(launcher.signIn())
    }

    @Test
    fun `no browser to open is a failure`() = runBlocking<Unit> {
        val launcher = DesktopAppleSignInLauncher(openUrl = { error("no browser") }, timeout = 5.seconds)

        val failure = assertIs<AppleSignInResult.Failure>(launcher.signIn())
        assertEquals("no browser", failure.error.message)
    }
}

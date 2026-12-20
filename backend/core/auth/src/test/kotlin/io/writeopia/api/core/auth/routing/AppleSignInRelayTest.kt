package io.writeopia.api.core.auth.routing

import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.parameters
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleSignInRelayTest {

    private val random = "AbCdEfGhIjKlMnOp_-123"
    private val desktopState = "d51234.$random"
    private val androidState = "a.$random"

    @Test
    fun `parse accepts the desktop and Android targets only`() {
        assertEquals(AppleRelayTarget.Desktop(51234), AppleRelayTarget.parse(desktopState))
        assertEquals(AppleRelayTarget.Android, AppleRelayTarget.parse(androidState))

        listOf(
            "",
            random,
            "d80.$random", // privileged port
            "d70000.$random", // out of range
            "d1023.$random",
            "dabc.$random",
            "w.$random", // unknown target
            "a.short",
            "a.${"x".repeat(129)}",
            "a.$random/evil",
            "https://evil.example.$random",
        ).forEach { assertNull(AppleRelayTarget.parse(it), it) }
    }

    @Test
    fun `nameOf reads the first and last name of Apple's user field`() {
        assertEquals(
            "Ana Silva",
            AppleRelayTarget.nameOf("""{"name":{"firstName":"Ana","lastName":"Silva"},"email":"a@b.c"}""")
        )
        assertEquals("Ana", AppleRelayTarget.nameOf("""{"name":{"firstName":" Ana "}}"""))
        assertNull(AppleRelayTarget.nameOf("""{"name":{"firstName":"","lastName":""}}"""))
        assertNull(AppleRelayTarget.nameOf("""{"email":"a@b.c"}"""))
        assertNull(AppleRelayTarget.nameOf("not json"))
        assertNull(AppleRelayTarget.nameOf(null))
    }

    @Test
    fun `relays Apple's answer to the desktop loopback server`() = testApplication {
        application { routing { appleSignInRelayRoute() } }
        val client = createClient { followRedirects = false }

        val response = client.submitForm(
            url = APPLE_RELAY_PATH,
            formParameters = parameters {
                append("state", desktopState)
                append("code", "c.1-a")
                append("id_token", "eyJ.a+b/c")
                append("user", """{"name":{"firstName":"Ana","lastName":"Silva"},"email":"a@b.c"}""")
            }
        )

        assertEquals(HttpStatusCode.SeeOther, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals("no-referrer", response.headers["Referrer-Policy"])
        val location = Url(response.headers[HttpHeaders.Location]!!)
        assertEquals("127.0.0.1", location.host)
        assertEquals(51234, location.port)
        assertEquals("/callback", location.encodedPath)
        assertEquals(desktopState, location.parameters["state"])
        assertEquals("c.1-a", location.parameters["code"])
        assertEquals("eyJ.a+b/c", location.parameters["id_token"])
        assertEquals("Ana Silva", location.parameters["name"])
        assertNull(location.parameters["user"])
    }

    @Test
    fun `relays Apple's answer to the Android deep link`() = testApplication {
        application { routing { appleSignInRelayRoute() } }
        val client = createClient { followRedirects = false }

        val response = client.submitForm(
            url = APPLE_RELAY_PATH,
            formParameters = parameters {
                append("state", androidState)
                append("code", "c")
                append("id_token", "t")
            }
        )

        val location = response.headers[HttpHeaders.Location]!!
        assertTrue(location.startsWith("io.writeopia.auth:/apple?"), location)
        val url = Url(location)
        assertEquals(androidState, url.parameters["state"])
        assertEquals("c", url.parameters["code"])
        assertNull(url.parameters["name"])
    }

    @Test
    fun `an error from Apple is relayed without code or token`() = testApplication {
        application { routing { appleSignInRelayRoute() } }
        val client = createClient { followRedirects = false }

        val response = client.submitForm(
            url = APPLE_RELAY_PATH,
            formParameters = parameters {
                append("state", desktopState)
                append("error", "user_cancelled_authorize")
                append("code", "ignored")
            }
        )

        val location = Url(response.headers[HttpHeaders.Location]!!)
        assertEquals("user_cancelled_authorize", location.parameters["error"])
        assertFalse("code" in location.parameters)
    }

    @Test
    fun `a state naming no target of ours answers 400 and redirects nowhere`() = testApplication {
        application { routing { appleSignInRelayRoute() } }
        val client = createClient { followRedirects = false }

        listOf(
            parameters {
                append("state", "https://evil.example")
                append("code", "c")
            },
            parameters { append("code", "c") },
        ).forEach { form ->
            val response = client.submitForm(url = APPLE_RELAY_PATH, formParameters = form)
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertNull(response.headers[HttpHeaders.Location])
            assertTrue(response.bodyAsText().contains("Sign in was not completed"))
        }

        assertEquals(HttpStatusCode.BadRequest, client.post(APPLE_RELAY_PATH).status)
    }
}

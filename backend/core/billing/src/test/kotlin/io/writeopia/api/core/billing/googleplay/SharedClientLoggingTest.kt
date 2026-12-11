package io.writeopia.api.core.billing.googleplay

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.writeopia.connection.ApiInjectorDefaults
import io.writeopia.connection.UnloggedRequest
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The logs of the client the services share: never a header, never an unlogged request. */
class SharedClientLoggingTest {

    private val lines = mutableListOf<String>()
    private val client = ApiInjectorDefaults.httpClient(
        apiLogger = object : Logger {
            override fun log(message: String) {
                lines += message
            }
        },
        engine = MockEngine { respond("{}", HttpStatusCode.OK) },
    )

    @Test
    fun `a request is logged without its headers`() = runBlocking<Unit> {
        client.get("https://example.com/visible") { bearerAuth("secret-token") }

        val log = lines.joinToString("\n")
        assertTrue("https://example.com/visible" in log)
        assertFalse("secret-token" in log)
        assertFalse("Authorization" in log)
    }

    @Test
    fun `a request marked unlogged leaves no line`() = runBlocking<Unit> {
        client.get("https://example.com/tokens/purchase-token-123") { attributes.put(UnloggedRequest, Unit) }

        assertFalse("purchase-token-123" in lines.joinToString("\n"))
    }
}

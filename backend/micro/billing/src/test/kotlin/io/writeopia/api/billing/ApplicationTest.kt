package io.writeopia.api.billing

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class ApplicationTest {

    @Test
    fun `it answers the health checks`() = testApplication {
        application { module(debugMode = true, billing = null) }

        assertEquals(HttpStatusCode.OK, client.get("/health").status)
        assertEquals(HttpStatusCode.OK, client.get("/api/billing/health").status)
    }

    @Test
    fun `without Stripe configuration the billing routes answer 503`() = testApplication {
        application { module(debugMode = true, billing = null) }

        assertEquals(HttpStatusCode.ServiceUnavailable, client.post("/api/billing/checkout").status)
        assertEquals(HttpStatusCode.ServiceUnavailable, client.post("/api/billing/portal").status)
        assertEquals(HttpStatusCode.ServiceUnavailable, client.post("/api/billing/webhook").status)
    }
}

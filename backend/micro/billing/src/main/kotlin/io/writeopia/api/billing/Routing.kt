package io.writeopia.api.billing

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.writeopia.api.core.auth.utils.JwtConfig
import io.writeopia.api.core.billing.Billing
import io.writeopia.api.core.billing.billingRoute

fun Application.configureRouting(billing: Billing?, debugMode: Boolean = false) {
    routing {
        // Health check for Cloud Run
        get("/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        // Health check accessible via the API Gateway
        get("/api/billing/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        billingRoute(billing, JwtConfig.accessVerifier, debugMode)

        get {
            call.respondText("Writeopia Billing Service")
        }
    }
}

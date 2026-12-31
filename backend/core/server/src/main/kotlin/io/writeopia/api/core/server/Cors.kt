package io.writeopia.api.core.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.cors.routing.CORS

/**
 * The CORS rules of every backend service: the web apps at writeopia.io, app.writeopia.io and
 * admin.writeopia.io (WriteopiaAdmin), and in staging mode the same ones under stg.writeopia.io.
 */
fun Application.installCORS(
    stagingMode: Boolean = System.getenv("WRITEOPIA_STAGING_MODE")?.toBoolean() ?: false
) {
    install(CORS) {
        allowHost("writeopia.io", schemes = listOf("https"))
        allowHost("app.writeopia.io", schemes = listOf("https"))
        allowHost("admin.writeopia.io", schemes = listOf("https"))

        if (stagingMode) {
            allowHost("stg.writeopia.io", schemes = listOf("https"))
            allowHost("app.stg.writeopia.io", schemes = listOf("https"))
            allowHost("admin.stg.writeopia.io", schemes = listOf("https"))
        }

        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader("X-Admin-KEY")
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)

        // HttpOnly cookie authentication of the web app
        allowCredentials = true
    }
}

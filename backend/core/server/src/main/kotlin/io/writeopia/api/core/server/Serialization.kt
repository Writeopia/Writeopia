package io.writeopia.api.core.server

import io.ktor.serialization.kotlinx.json.DefaultJson
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import kotlinx.serialization.json.Json

/** JSON bodies for every service; Ktor's default settings unless a service needs its own. */
fun Application.configureSerialization(json: Json = DefaultJson) {
    install(ContentNegotiation) {
        json(json)
    }
}

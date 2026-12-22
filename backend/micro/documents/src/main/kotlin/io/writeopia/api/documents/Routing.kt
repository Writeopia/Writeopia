package io.writeopia.api.documents

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.writeopia.api.documents.embeddings.DocumentEmbeddingService
import io.writeopia.api.documents.routing.accountDeletionEventsRoute
import io.writeopia.api.documents.routing.documentsRoute
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.sql.WriteopiaDbBackend

fun Application.configureRouting(
    writeopiaDb: WriteopiaDbBackend?,
    useAi: Boolean,
    debugMode: Boolean = false,
    genAiService: GenAiService? = null,
    embeddingService: DocumentEmbeddingService? = null,
    /** Where deletions take embeddings from, also while new ones aren't made. */
    embeddingCleanupStore: EmbeddingStore? = embeddingService?.store,
) {
    routing {
        // Health check for Cloud Run
        get("/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        // Health check accessible via load balancer
        get("/api/docs/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        if (writeopiaDb != null) {
            documentsRoute(
                writeopiaDb,
                useAi,
                debugMode,
                genAiService = genAiService,
                embeddingService = embeddingService,
                embeddingCleanupStore = embeddingCleanupStore,
            )

            // Account-deletion saga: internal Pub/Sub-push endpoint. Not mounted in gateway.
            accountDeletionEventsRoute(writeopiaDb, debugMode, embeddingCleanupStore)
        }

        get {
            call.respondText("Writeopia Documents Service")
        }
    }
}

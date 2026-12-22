@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.webpresentation.generation.HttpPageRenderer
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.utils.iterables.Rank
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Runs the real pipeline (Gemini, and the renderer when `RENDERER_URL` is set) on a few documents
 * and writes the pages to `build/presentation-eval/`, to open and compare by eye. Skipped unless
 * `WRITEOPIA_PRESENTATION_EVAL=true`, since it calls Vertex AI:
 *
 * ```
 * WRITEOPIA_PRESENTATION_EVAL=true GOOGLE_CLOUD_PROJECT=writeopia GENAI_MODEL=gemini-3.7-flash \
 *   RENDERER_URL=http://localhost:8090 \
 *   ./gradlew :backend:documents:documents:test --tests "*WebPresentationEvalTest" -i
 * ```
 * (`RENDERER_URL` is optional: run the renderer with `PORT=8090 ./gradlew :backend:micro:renderer:run`.)
 */
class WebPresentationEvalTest {

    private val samples = mapOf(
        "fight-club-brief" to Sample(
            "Presentation - Fight Club",
            listOf(
                "Create a presentation about a fight club. The presentation should show cards to the users explain how to " +
                    "start a fight club. “Next” and “Previous” buttons should move the camera to the next card. The " +
                    "presentation should have an animation between the cards, not just move slides around. It should be a " +
                    "nice animation between the cards and it should how all the cards at the start. As the user moves, it " +
                    "should focus on each card.",
                "The content of the cards are not important, just the animations and the presentation itself.",
            )
        ),
        "roadmap-content" to Sample(
            "Q3 Roadmap",
            listOf(
                "## Goals",
                "Ship offline sync for the web app, cut the time to open a large document in half, and launch team workspaces.",
                "## Offline sync",
                "The web app keeps documents in IndexedDB and sends the changes when back online. Conflicts merge step by step.",
                "## Performance",
                "Large documents (over 5,000 blocks) take 3.2 s to open today. Target: 1.5 s, by loading the blocks on screen first.",
                "## Team workspaces",
                "Shared folders, roles (admin, editor, reader) and an activity feed. Beta with 20 teams in August.",
                "## Risks",
                "IndexedDB limits on Safari; the activity feed's cost on the database.",
            )
        ),
        "receita-pt" to Sample(
            "Pão de fermentação natural",
            listOf(
                "Ingredientes: 500 g de farinha, 350 g de água, 100 g de fermento natural ativo, 10 g de sal.",
                "Misture a farinha e a água e deixe descansar 1 hora (autólise).",
                "Junte o fermento e o sal. Faça 4 séries de dobras, a cada 30 minutos.",
                "Deixe crescer até dobrar de volume, modele e leve à geladeira por 12 horas.",
                "Asse a 250 °C por 20 minutos com tampa e mais 25 minutos sem tampa.",
            )
        ),
    )

    private data class Sample(val title: String, val lines: List<String>)

    @Test
    fun `make the sample presentations with the real AI`() {
        if (System.getenv("WRITEOPIA_PRESENTATION_EVAL") != "true") {
            println("WebPresentationEvalTest skipped: set WRITEOPIA_PRESENTATION_EVAL=true to run it against Vertex AI")
            return
        }
        val genAi = GenAiService()
        check(genAi.isAvailable()) { "GOOGLE_CLOUD_PROJECT is not set" }

        val db = configureTestPersistence()
        val storage = DebugWebPresentationStorage()
        val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })
        val renderer = System.getenv("RENDERER_URL")?.takeIf { it.isNotBlank() }?.let { HttpPageRenderer(it, useIdToken = false) }
        val out = File("build/presentation-eval").apply { mkdirs() }

        samples.forEach { (name, sample) ->
            val document = Document(
                id = "eval-$name",
                title = sample.title,
                content = (listOf(StoryStep(type = StoryTypes.TITLE.type, text = sample.title)) +
                    sample.lines.map { StoryStep(type = StoryTypes.TEXT.type, text = it) })
                    .mapIndexed { i, step -> Rank.at(i) to step }
                    .toMap(),
                createdAt = Instant.fromEpochMilliseconds(0),
                lastUpdatedAt = Instant.fromEpochMilliseconds(0),
                lastSyncedAt = null,
                workspaceId = "eval",
                parentId = "root",
            )
            val generator = WebPresentationGenerator(
                service = service,
                document = { _, _ -> document },
                ai = GenAiPresentationAi(genAi),
                renderer = renderer,
            )
            val stages = mutableListOf<String>()
            val start = System.currentTimeMillis()
            val result = runBlocking { generator.generate("eval", document.id, "eval-user", null) { stages += it } }
            val seconds = (System.currentTimeMillis() - start) / 1000.0

            when (result) {
                is WebPresentationGenerator.Result.Published -> {
                    val file = File(out, "$name.html")
                    file.writeBytes(runBlocking { storage.read(result.presentation.workspaceId, result.presentation.id) }!!)
                    println("EVAL $name: published \"${result.presentation.title}\" in ${seconds}s, stages $stages -> ${file.absolutePath}")
                }

                else -> println("EVAL $name: $result in ${seconds}s, stages $stages")
            }
        }
    }
}

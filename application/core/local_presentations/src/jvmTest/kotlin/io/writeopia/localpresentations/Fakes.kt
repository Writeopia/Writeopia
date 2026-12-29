package io.writeopia.localpresentations

import io.writeopia.ai.structured.StructuredAi
import io.writeopia.ai.structured.StructuredRequest
import kotlinx.coroutines.flow.Flow

internal val catalog = SlidesFramework.catalog()

/** Answers with [respond], given the request and how many came before. */
internal class FakeAi(private val respond: suspend (StructuredRequest, Int) -> String) : StructuredAi {
    val requests = mutableListOf<StructuredRequest>()

    override suspend fun generate(request: StructuredRequest): String {
        requests += request
        return respond(request, requests.size - 1)
    }

    override suspend fun prewarm() = Unit
}

/** A model that plans [middle] and writes something for every slide. */
internal fun goodAi(vararg middle: String = arrayOf("bullets", "statement"), slides: Int = 0) = FakeAi { request, _ ->
    val schema = request.shape.schema()
    when {
        "\"asked\"" in schema -> """{"words":"","asked":"${if (slides > 0) "yes" else "no"}","slides":$slides}"""
        "\"cover\"" in schema -> outline(*middle)
        "\"title\"" in schema && "\"layout\"" in schema -> """{"layout":"statement","title":"A new one"}"""
        else -> texts(request.prompt.substringAfter("Write the texts of the slide"))
    }
}

internal fun outline(vararg middle: String): String {
    val slides = middle.withIndex().joinToString(",") { (index, layout) -> """{"layout":"$layout","title":"Middle $index"}""" }
    return """{"language":"en","title":"Bread","theme":"paper","cover":{"layout":"cover","title":"Bread at home"},""" +
        """"slides":[$slides],"closing":{"layout":"closing","title":"Bake today"}}"""
}

private fun texts(prompt: String): String = when {
    "\"subtitle\"" in prompt -> """{"subtitle":"Four ingredients"}"""
    "\"point\"" in prompt -> """{"point":["Flour","Water","Salt"]}"""
    "\"number\"" in prompt -> """{"number":"90%","text":"of people like it"}"""
    else -> """{"text":"It is easy"}"""
}

internal fun request(source: String = "Baking bread at home") = PresentationRequest(source, language = "en")

internal class MemoryStore : PresentationStore {
    val saved = mutableMapOf<String, LocalPresentation>()

    override suspend fun all() = saved.values.toList()

    override suspend fun save(presentation: LocalPresentation) {
        saved[presentation.id] = presentation
    }

    override suspend fun delete(id: String) {
        saved -= id
    }

    override suspend fun saveImage(id: String, image: ByteArray) = "${image.decodeToString()}.png"

    override suspend fun image(id: String, name: String): ByteArray? = null
}

internal class FakeViewer : DeckViewer {
    val opened = mutableListOf<String>()
    lateinit var decks: DeckViewer.Decks

    override fun connect(decks: DeckViewer.Decks) {
        this.decks = decks
    }

    override suspend fun url(id: String) = "http://here/$id/"

    override fun openInBrowser(url: String) {
        opened += url
    }

    override suspend fun export(deck: Deck, image: suspend (name: String) -> ByteArray?) = deck.toJson()
}

internal class FakeDecks(var deck: Deck, val updates: Flow<Deck>, val images: Map<String, ByteArray> = emptyMap()) : DeckViewer.Decks {
    var shown = 0

    override fun deck(id: String) = deck.takeIf { it.id == id }

    override fun changes(id: String) = updates

    override suspend fun image(id: String, name: String) = images[name]

    override fun onShown(id: String) {
        shown++
    }
}

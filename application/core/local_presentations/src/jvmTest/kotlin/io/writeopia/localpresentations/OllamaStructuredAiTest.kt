package io.writeopia.localpresentations

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.writeopia.api.LocalAiApi
import io.writeopia.structured.JsonShape
import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.structured.OllamaStructuredAi
import io.writeopia.structured.StructuredAnswerException
import io.writeopia.structured.StructuredRequest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OllamaStructuredAiTest {
    private var body = ""
    private val request = StructuredRequest("sys", "ask", JsonShape.Fields("b" to JsonShape.Text, "a" to JsonShape.Text), 30)

    private fun ai(answer: String?, status: HttpStatusCode = HttpStatusCode.OK): OllamaStructuredAi {
        val client = HttpClient(
            MockEngine { request ->
                body = request.body.toByteArray().decodeToString()
                if (answer == null) throw IOException("refused")
                respond(answer, status)
            }
        ) { install(HttpTimeout) }
        return OllamaStructuredAi(LocalAiApi(client, Json { ignoreUnknownKeys = true }), "http://localhost:11434", "m")
    }

    @Test
    fun asksForTheShapeInItsOrder() = runTest {
        assertEquals("{}", ai("""{"message":{"content":"{}"},"done_reason":"stop"}""").generate(request))
        assertContains(body, """"properties":{"b":{"type":"string"},"a":{"type":"string"}}""")
        assertContains(body, """"num_predict":30""")
        assertContains(body, """"think":false""")
    }

    @Test
    fun tellsWhenItIsOnAnotherComputer() {
        val api = LocalAiApi(HttpClient(MockEngine { respond("") }), Json)

        fun computer(url: String) = OllamaStructuredAi(api, url, "m").otherComputer
        listOf(
            "http://localhost:11434",
            "http://LOCALHOST:11434/",
            "http://127.0.0.1:11434",
            "http://127.0.1.1",
            "http://[::1]:11434",
            "http://0.0.0.0:11434",
        ).forEach { assertEquals(null, computer(it), it) }
        mapOf(
            "http://192.168.1.20:11434" to "192.168.1.20",
            "https://ollama.example.com" to "ollama.example.com",
            "http://localhost.example.com" to "localhost.example.com",
            "http://127.0.0.1.example.com" to "127.0.0.1.example.com",
            "http://localhost@example.com:11434" to "example.com",
            "http://localhost:11434@example.com" to "example.com",
            "http://[2001:db8::1]:11434" to "2001:db8::1",
        ).forEach { (url, host) -> assertEquals(host, computer(url), url) }
    }

    @Test
    fun tellsWhatWentWrong() = runTest {
        assertFailsWith<LocalAiUnreachableException> { ai(null).generate(request) }
        assertFailsWith<StructuredAnswerException> {
            ai("""{"message":{"content":"{"},"done_reason":"length"}""").generate(request)
        }
        val refused = assertFailsWith<Exception> {
            ai("""{"error":"model 'm' not found"}""", HttpStatusCode.NotFound).generate(request)
        }
        assertEquals("model 'm' not found", refused.message)
        ai(null).prewarm()
    }

    @Test
    fun aLongPromptGetsALargerContext() = runTest {
        val ai = ai("""{"message":{"content":"{}"}}""")
        ai.generate(request.copy(prompt = "a".repeat(16_000)))
        assertContains(body, """"num_ctx":8192""")
        ai.generate(request.copy(prompt = "a".repeat(40_000)))
        assertContains(body, """"num_ctx":16384""")
    }
}

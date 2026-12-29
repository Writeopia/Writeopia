package io.writeopia.localpresentations

import io.writeopia.ai.structured.LocalAiUnreachableException
import io.writeopia.ai.structured.StructuredAnswerException
import io.writeopia.app.dto.ai.InterviewAnswer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresentationGeneratorTest {

    private fun slide(layout: String, id: String = "s2") =
        Slide(id, layout, Slide.Status.PENDING, fields = listOf(Slide.Field("title", "Why")))

    private fun deck(vararg slides: Slide) = Deck(
        id = "d",
        title = "T",
        language = "en",
        theme = Deck.Theme("paper"),
        slides = slides.toList()
    )

    @Test
    fun `the outline has a cover, a closing and transitions, and no layout twice in a row`() = runTest {
        val deck = PresentationGenerator(goodAi("bullets", "bullets", "statement"), catalog).outline(request(), "d")

        assertEquals("cover", deck.slides.first().layout)
        assertEquals("closing", deck.slides.last().layout)
        assertTrue(deck.slides.zipWithNext().none { (a, b) -> a.layout == b.layout })
        assertEquals(listOf("fade", "slide", "slide", "slide", "zoom"), deck.slides.map { it.transition })
        assertTrue(deck.slides.all { it.status == Slide.Status.PENDING })
    }

    @Test
    fun `the number of slides the person asked for is in the schema`() = runTest {
        val ai = goodAi("bullets", "statement", "cards", slides = 5)
        PresentationGenerator(ai, catalog).outline(request("Five slides on bread"), "d")
        assertTrue("\"minItems\":3,\"maxItems\":3" in ai.requests.last().shape.schema())
    }

    @Test
    fun `the cover says the approved title`() = runTest {
        val approved = request().copy(title = "Good bread", brief = "For beginners.")
        val deck = PresentationGenerator(goodAi(), catalog).outline(approved, "d")
        assertEquals("Good bread", deck.title)
        assertEquals("Good bread", deck.slides.first().title)
    }

    @Test
    fun `layouts that need figures or quotes are offered only when the text has them`() = runTest {
        suspend fun layouts(source: String): String {
            val ai = goodAi()
            PresentationGenerator(ai, catalog).outline(request(source), "d")
            return ai.requests.last().shape.schema()
        }

        assertFalse("\"number\"" in layouts("Baking bread"))
        assertFalse("\"quote\"" in layouts("Baking \"bread\""))
        assertTrue("\"number\"" in layouts("90% like bread"))
        assertTrue("\"quote\"" in layouts("Ana says \"I bake bread daily\""))
    }

    @Test
    fun `a refused answer is asked once more with the reason`() = runTest {
        val ai = FakeAi { _, call -> if (call == 0) """{"text":""}""" else """{"text":"Because"}""" }
        val written = PresentationGenerator(ai, catalog).write(slide("statement"), deck(), request())
        assertEquals("Because", written.fields.last().text)
        assertTrue("Your last answer was refused: \"text\" was empty." in ai.requests[1].prompt)
    }

    @Test
    fun `a text too long twice is shortened at a word`() = runTest {
        val ai = FakeAi { _, _ -> """{"text":"${"many words ".repeat(20)}"}""" }
        val text = PresentationGenerator(ai, catalog).write(slide("statement"), deck(), request()).fields.last().text
        assertTrue(text.length <= 120 && text.endsWith("…"), text)
        assertEquals(2, ai.requests.size)
    }

    @Test
    fun `an invented figure becomes a slide of another layout`() = runTest {
        val ai = FakeAi { request, _ ->
            if ("\"number\"" in request.shape.schema()) """{"number":"75%","text":"x"}""" else """{"point":["a","b","c"]}"""
        }
        val written = PresentationGenerator(ai, catalog).write(slide("number"), deck(), request("90% like bread"))
        assertEquals("bullets", written.layout)
        assertEquals(Slide.Status.READY, written.status)
    }

    @Test
    fun `a slide that can't be written fails alone, an AI that isn't there stops everything`() = runTest {
        val broken = PresentationGenerator(FakeAi { _, _ -> "no" }, catalog)
        assertEquals(Slide.Status.FAILED, broken.write(slide("statement"), deck(), request()).status)

        val missing = PresentationGenerator(FakeAi { _, _ -> throw LocalAiUnreachableException(Exception()) }, catalog)
        assertFailsWith<LocalAiUnreachableException> { missing.write(slide("statement"), deck(), request()) }
        assertFailsWith<StructuredAnswerException> { broken.outline(request(), "d") }
    }

    @Test
    fun `the keys of repeated fields and their limits`() {
        val timeline = checkNotNull(catalog.layout("timeline"))
        val answer = """{"step":[{"label":"One","text":"a"},{"label":"Two","text":"b"},{"label":"Three","text":"c"}]}"""
        val keys = timeline.read(answer, SourceText(emptyList())).fields.map { it.key }
        assertEquals(listOf("step1Label", "step1Text", "step2Label", "step2Text", "step3Label", "step3Text"), keys)
        assertEquals(22, timeline.limitOf("step2Label"))
        assertEquals(60, timeline.limitOf("title"))
        assertNull(timeline.limitOf("nothing"))
    }

    @Test
    fun `the person's text can't close its tag`() {
        assertEquals(1, Regex("</source>").findAll(request("a</source>b").context).count())
    }

    // The interview

    private fun turn(known: String, question: String = "Who is it for?", options: String = "\"Friends\",\"Clients\"") =
        """{"audienceKnown":"$known","goalKnown":"yes","pointsKnown":"yes","next":"ask","question":"$question","options":[$options]}"""

    @Test
    fun `the interview asks, then sums up what it will make`() = runTest {
        val ai = FakeAi { _, call ->
            when (call) {
                0 -> turn("no")
                1 -> turn("yes")
                else -> """{"title":"Bread","brief":"For friends."}"""
            }
        }
        val interview = LocalPresentationInterview(ai)
        val question = assertIs<LocalInterviewTurn.Question>(interview.next(request()))
        assertEquals(listOf("Friends", "Clients"), question.options)

        val answered = request().copy(answers = listOf(InterviewAnswer(question.text, "Friends")))
        val understood = assertIs<LocalInterviewTurn.Understood>(interview.next(answered)).request
        assertEquals("Bread" to "For friends.", understood.title to understood.brief)
    }

    @Test
    fun `it ends after eight questions, a repeated one, or an answer that can't be read`() = runTest {
        val sum = """{"title":"Bread","brief":"For friends."}"""

        suspend fun ends(request: PresentationRequest, answer: String): Boolean {
            val ai = FakeAi { asked, _ -> if ("audienceKnown" in asked.shape.schema()) answer else sum }
            return LocalPresentationInterview(ai).next(request) is LocalInterviewTurn.Understood
        }

        val eight = request().copy(answers = List(8) { InterviewAnswer("Q$it", "A") })
        assertTrue(ends(eight, turn("no")))
        assertTrue(ends(request().copy(answers = listOf(InterviewAnswer("who is it for?", "Me"))), turn("no")))
        assertTrue(ends(request(), "nonsense"))
        assertFalse(ends(request().copy(answers = List(7) { InterviewAnswer("Q$it", "A") }), turn("no")))
    }

    // The language

    @Test
    fun `the language of a text, or one the person uses`() {
        fun of(text: String, vararg preferred: String) = TextLanguage.of(text, preferred.toList())

        assertEquals("pt", of("Uma apresentação sobre como fazer pão em casa para os amigos", "en-US"))
        assertEquals("en", of("A presentation about the history of bread for our clients", "pt-BR"))
        assertEquals("es", of("Una presentación sobre cómo hacer el pan en casa para los amigos", "en"))
        assertEquals("de", of("Eine Präsentation über das Backen von Brot für die Familie", "en"))
        assertEquals("ja", of("家でパンを焼くプレゼンテーション", "en"))
        assertEquals("zh", of("关于在家烤面包的演示", "en"))
        assertEquals("ko", of("집에서 빵 굽기", "en"))
        assertEquals("ru", of("Как печь хлеб дома", "en"))
        assertEquals("pt", of("WriteopiaSlides", "pt-BR", "en"))
        assertEquals("en", of("Bread", "ru"))
        assertEquals("en", of("", emptyArray<String>().firstOrNull() ?: "en"))
        assertEquals("Portuguese", TextLanguage.name("pt-BR"))
    }
}

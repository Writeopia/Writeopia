package io.writeopia.localpresentations

import io.writeopia.structured.LocalAiUnreachableException
import kotlinx.coroutines.test.runTest
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PresentationGeneratorTest {

    @Test
    fun theFrameworkIsTheOneThatWasBuilt() {
        val lines = SlidesFramework.read("checksums.txt").decodeToString().trim().lines()
        assertEquals(6, lines.size)
        lines.forEach { line ->
            val (sum, file) = line.split(Regex("\\s+"))
            val digest = MessageDigest.getInstance("SHA-256").digest(SlidesFramework.read(file))
            assertEquals(sum, digest.joinToString("") { "%02x".format(it) }, "$file was changed by hand")
        }
    }

    @Test
    fun anExportCannotCloseItsScript() {
        val deck = Deck("d", "</script><b>", "en", Deck.Theme("mono"), emptyList())
        val page = SlidesFramework.export(deck) { ByteArray(0) }
        assertTrue("id=\"writeopia-content\">{" in page)
        assertFalse("</script><b>" in page)
    }

    @Test
    fun theSchemaFixesTheFirstAndLastSlides() = runTest {
        val model = FakeModel(NO_COUNT, OUTLINE)
        val deck = PresentationGenerator(model, catalog).outline(garden, "d")

        val schema = model.requests[1].shape.schema().toString()
        assertTrue(""""cover":{"type":"object","properties":{"layout":{"type":"string","enum":["cover"]}""" in schema, schema)
        assertTrue(""""closing":{"type":"object","properties":{"layout":{"type":"string","enum":["closing"]}""" in schema)
        assertEquals("pt", deck.language)
        assertEquals("mono", deck.theme.id)
        assertEquals(
            listOf("cover", "timeline", "bullets", "closing"),
            deck.slides.map { it.layout },
            "the same layout twice in a row is changed"
        )
        assertTrue(deck.slides.all { it.status == Slide.Status.PENDING })
    }

    @Test
    fun aNumberOfSlidesAskedForIsInTheSchema() = runTest {
        val model = FakeModel("""{"slides":"4"}""", OUTLINE)
        val deck = PresentationGenerator(model, catalog).outline(garden, "d")
        assertEquals(4, deck.slides.size)
        assertTrue(""""slides":{"type":"array","minItems":2,"maxItems":2""" in model.requests[1].shape.schema().toString())
    }

    @Test
    fun figuresAndQuotesNeedASourceThatHasThem() {
        fun offered(vararg texts: String, slidesAsked: Int? = null): Set<String> =
            catalog.layouts(SlideCatalog.Position.MIDDLE, SourceText(texts.toList(), slidesAsked))
                .map { it.id }.toSet().intersect(setOf("number", "quote"))

        assertEquals(emptySet(), offered("A garden for the school"))
        assertEquals(emptySet(), offered("5 slides about the garden", slidesAsked = 5))
        assertEquals(setOf("number"), offered("5 slides about 5 gardens", slidesAsked = 5))
        assertEquals(emptySet(), offered("The \"Green Team\" helps"), "a name")
        assertEquals(setOf("quote"), offered("Ana said: “we eat what we plant”"))
        assertEquals(setOf("number"), offered("A garden", "It grew 12%"), "an answer counts too")
    }

    @Test
    fun whatIsNotInTheSourceIsNoticed() {
        val source = SourceText(listOf("Revenue grew 12 percent to $1,200. Ana said: “we eat what we plant”."))
        listOf("12%", "$1,200").forEach { assertTrue(source.has(it, SlideCatalog.SourceKind.NUMBER), it) }
        listOf("13%", "2%", "many").forEach { assertFalse(source.has(it, SlideCatalog.SourceKind.NUMBER), it) }
        listOf("“We eat what we plant.”", "Ana").forEach { assertTrue(source.has(it, SlideCatalog.SourceKind.WORDS), it) }
        listOf("we eat what we grow", "An", "”").forEach { assertFalse(source.has(it, SlideCatalog.SourceKind.WORDS), it) }
    }

    private suspend fun write(
        layout: String,
        model: FakeModel,
        request: PresentationRequest =
            PresentationRequest("Revenue grew 12 percent. Ana said: “we eat what we plant”."),
    ): Slide {
        val slide = Slide("s2", layout, Slide.Status.PENDING, fields("title" to "Growth"))
        val deck = Deck("d", "Review", "en", Deck.Theme("mono"), listOf(slide))
        return PresentationGenerator(model, catalog).write(slide, deck, request)
    }

    @Test
    fun aLongLineIsReadQuickly() {
        val text = "The \"Green Team\" " + "helps the school and ".repeat(750)
        val start = System.nanoTime()
        assertFalse(SourceText(listOf(text)).offers(SlideCatalog.SourceKind.WORDS))
        assertTrue(System.nanoTime() - start < 2_000_000_000, "it took minutes")
    }

    @Test
    fun theCoverHasTheWholeApprovedTitle() = runTest {
        val title = "A".repeat(70)
        val deck = PresentationGenerator(FakeModel(NO_COUNT, OUTLINE), catalog).outline(garden.copy(title = title), "d")
        assertEquals(title, deck.slides.first().title)
    }

    @Test
    fun rewritingShowsTheModelWhatTheSlideSays() = runTest {
        val slide = Slide("s2", "bullets", Slide.Status.READY, fields("title" to "Plan", "point1" to "Dig the beds"))
        val deck = Deck("d", "Review", "en", Deck.Theme("mono"), listOf(slide))
        val model = FakeModel(POINTS)
        PresentationGenerator(model, catalog).write(slide, deck, garden, "Shorter")
        assertTrue("The slide says now:\nDig the beds" in model.requests.single().prompt)
    }

    @Test
    fun aMadeUpFigureBecomesAnotherLayout() = runTest {
        val invented = """{"number":"40%","text":"more revenue"}"""
        val model = FakeModel(invented, invented, POINTS)
        val slide = write("number", model)
        assertTrue("not in the source" in model.requests[1].prompt)
        assertEquals("bullets", slide.layout)
        assertEquals(Slide.Status.READY, slide.status)
        assertEquals(listOf("title", "point1", "point2", "point3"), slide.fields.map { it.key })

        val kept = write("number", FakeModel("""{"number":"12%","text":"more revenue"}"""))
        assertEquals("number", kept.layout)
        assertEquals("12%", kept.text("number"))
    }

    @Test
    fun anUnknownAuthorIsLeftOut() = runTest {
        val slide = write("quote", FakeModel("""{"quote":"We eat what we plant","author":"none"}"""))
        assertEquals(Slide.Status.READY, slide.status)
        assertEquals(listOf("title", "quote"), slide.fields.map { it.key })
        assertEquals("Ana", write("quote", FakeModel("""{"quote":"We eat what we plant","author":"Ana"}""")).text("author"))
    }

    @Test
    fun textsGetTheKeysOfTheFramework() = runTest {
        val slide = write("timeline", FakeModel(STEPS))
        assertEquals(Slide.Status.READY, slide.status)
        assertEquals(
            listOf("title", "step1Label", "step1Text", "step2Label", "step2Text", "step3Label", "step3Text"),
            slide.fields.map { it.key }
        )
        assertEquals("Semear", slide.text("step2Text"))
    }

    @Test
    fun aBadAnswerIsAskedAgainWithTheReason() = runTest {
        val model = FakeModel("""{"step":[]}""", STEPS)
        assertEquals(Slide.Status.READY, write("timeline", model).status)
        assertTrue("at least 3 items" in model.requests[1].prompt)
        assertTrue(model.requests[1].prompt.startsWith(model.requests[0].prompt), "the start stays, so it isn't read again")
    }

    @Test
    fun twoBadAnswersFailOnlyTheSlide() = runTest {
        val slide = write("timeline", FakeModel("{", FakeModel.TOO_LONG))
        assertEquals(Slide.Status.FAILED, slide.status)
        assertEquals("Growth", slide.title)
    }

    @Test
    fun aTextStillTooLongEndsAtAWord() = runTest {
        val long = STEPS.replace("Semear", "palavra ".repeat(30))
        val model = FakeModel(long, long)
        val text = write("timeline", model).text("step2Text").orEmpty()
        assertEquals(2, model.requests.size)
        assertTrue(text.length <= 80)
        assertTrue(text.endsWith("palavra…"), text)
        assertEquals(10, "字".repeat(50).shortened(10).length)
    }

    @Test
    fun anUnreachableModelIsNotAFailedSlide() = runTest {
        assertFailsWith<LocalAiUnreachableException> { write("timeline", FakeModel()) }
    }

    @Test
    fun theSourceSizeIsLimited() {
        assertTrue(PresentationRequest.isTooLong("字".repeat(6000)))
        assertFalse(PresentationRequest.isTooLong("a".repeat(6000)))
    }

    @Test
    fun theLanguageComesFromTheTextOrFromTheComputer() {
        fun language(text: String) = Languages.of(text, listOf("pt-BR", "en-US"))
        assertEquals("en", language("Why small coffee shops should start a loyalty program"))
        assertEquals("pt", language("Uma apresentação sobre a horta da escola, para os pais"))
        assertEquals("es", language("Por qué las tiendas pequeñas necesitan un programa para los clientes"))
        assertEquals("de", language("Warum unsere Schule einen Garten für die Kinder braucht und wie das geht"))
        assertEquals("ja", language("コーヒーショップの会員プログラムについて"))
        assertEquals("zh", language("为什么小咖啡店需要会员计划"))
        assertEquals("ru", language("Почему небольшим кофейням нужна программа лояльности"))
        assertEquals("pt", language("OKR 2027"))
        assertTrue("Write in Portuguese" in garden.context)
    }
}

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.PlannedSlide
import io.writeopia.api.documents.webpresentation.generation.SlideChanges
import io.writeopia.api.documents.webpresentation.generation.SlidePlan
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import io.writeopia.sdk.serialization.request.EditedSlideApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SlideChangesTest {

    private fun slide(id: String, vararg texts: Pair<String, String>) =
        WebPresentationSlideApi(id, texts.map { (key, text) -> WebPresentationFieldApi(key, text) })

    private val original = WebPresentationContentApi(
        listOf(
            slide("s1", "title" to "Fight club"),
            slide("s2", "title" to "Rules", "point1" to "Don't talk about it"),
            slide("s3", "title" to "Thanks"),
        )
    )

    private fun kept(slide: WebPresentationSlideApi) = EditedSlideApi(slide.id, slide.fields)

    private fun new(instruction: String = "") = EditedSlideApi(instruction = instruction)

    private fun plan(vararg slides: EditedSlideApi): SlidePlan =
        assertIs<SlideChanges.Planned.Ok>(SlideChanges.plan(original, slides.toList())).plan

    private fun refusal(vararg slides: EditedSlideApi): String =
        assertIs<SlideChanges.Planned.Refused>(SlideChanges.plan(original, slides.toList())).message

    @Test
    fun `new slides get the next free ids, removed and edited slides are planned`() {
        val (s1, s2, s3) = original.slides
        val edited = s1.copy(fields = listOf(WebPresentationFieldApi("title", "Book club")))
        val plan = plan(EditedSlideApi(s1.id, edited.fields), new("who comes"), kept(s3), new())

        assertEquals(listOf("s1", "s4", "s3", "s5"), plan.slides.map { it.id })
        assertEquals("who comes", (plan.slides[1] as PlannedSlide.New).instruction)
        assertEquals(listOf(s2), plan.removed)
        assertEquals(listOf(edited, s2, s3), plan.withTexts(original).slides)
        // Around the changes: the new slides, and where the slide after the removed one ends.
        assertEquals(listOf(1, 2, 3), plan.changedPositions(original))
    }

    @Test
    fun `plans that aren't the original with slides added and removed are refused`() {
        val (s1, s2, s3) = original.slides
        assertTrue(refusal(kept(s3), kept(s1)).contains("may have changed"))
        assertTrue(refusal(kept(s1), kept(s1), new()).contains("may have changed"))
        assertTrue(refusal(EditedSlideApi("s9", s1.fields), new()).contains("may have changed"))
        assertTrue(refusal(EditedSlideApi(s2.id, s2.fields.take(1)), new()).contains("may have changed"))
        assertTrue(refusal().contains("at least one slide"))
        assertTrue(refusal(kept(s1), kept(s2), kept(s3)).contains("only texts"))
        assertTrue(refusal(kept(s1), new("x".repeat(SlideChanges.MAX_INSTRUCTION_LENGTH + 1))).contains("longer"))
    }

    @Test
    fun `a page with exactly the planned slides has no problems`() {
        val (s1, _, s3) = original.slides
        val plan = plan(kept(s1), new("who"), kept(s3))

        val edited = WebPresentationContentApi(listOf(s1, slide("s4", "title" to "Who comes"), s3))
        assertEquals(emptyList(), SlideChanges.problems(plan, edited))
    }

    @Test
    fun `each way a page can differ from the plan is told`() {
        val (s1, s2, s3) = original.slides
        val plan = plan(kept(s1), new("who"), kept(s3))
        fun problems(vararg slides: WebPresentationSlideApi) = SlideChanges.problems(plan, WebPresentationContentApi(slides.toList()))

        assertTrue(problems(s1, s3).single().contains("new slides are not in the content block: s4"))
        assertTrue(problems(s1, slide("s4", "title" to "Who"), s2, s3).single().contains("must be removed"))
        assertTrue(problems(s1, slide("s4", "title" to "Who")).single().contains("must stay in the content block: s3"))
        assertTrue(problems(s1, slide("s4", "title" to "Who"), s3, slide("s9", "t" to "x")).single().contains("must not be"))
        assertTrue(problems(slide("s1", "title" to "Fight club!"), slide("s4", "title" to "Who"), s3).single().contains("exactly"))
        assertTrue(problems(s1, slide("s4", "title" to " "), s3).single().contains("none of them empty"))
        assertTrue(problems(slide("s4", "title" to "Who"), s1, s3).single().contains("in this order"))
    }
}

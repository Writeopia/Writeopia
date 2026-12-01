package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.SlideChange
import io.writeopia.api.documents.webpresentation.generation.SlideChanges
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    @Test
    fun `a new slide gets the next free number`() {
        assertEquals("s4", SlideChanges.newSlideId(original))
        val odd = WebPresentationContentApi(listOf(slide("intro", "t" to "a"), slide("s9", "t" to "b")))
        assertEquals("s10", SlideChanges.newSlideId(odd))
    }

    @Test
    fun `a slide added where asked, the others untouched, has no problems`() {
        val edited = original.copy(slides = original.slides.take(2) + slide("s4", "title" to "Who") + original.slides.drop(2))

        assertEquals(emptyList(), SlideChanges.problems(original, SlideChange.Add("s2", "who comes"), "s4", edited))
    }

    @Test
    fun `a slide added at the wrong place, empty, or with another slide changed is caught`() {
        val misplaced = original.copy(slides = original.slides + slide("s4", "title" to "Who"))
        assertTrue(SlideChanges.problems(original, SlideChange.Add("s2", ""), "s4", misplaced).single().contains("right after \"s2\""))

        val empty = original.copy(slides = listOf(slide("s4", "title" to " ")) + original.slides)
        assertTrue(SlideChanges.problems(original, SlideChange.Add(null, ""), "s4", empty).single().contains("none of them empty"))

        val changedOther = original.copy(
            slides = listOf(slide("s4", "title" to "Hi"), slide("s1", "title" to "Fight club!")) + original.slides.drop(1)
        )
        assertTrue(SlideChanges.problems(original, SlideChange.Add(null, ""), "s4", changedOther).single().contains("s1"))

        val missing = original.copy(slides = original.slides + slide("s5", "title" to "Who"))
        val problems = SlideChanges.problems(original, SlideChange.Add("s3", ""), "s4", missing)
        assertTrue(problems.any { it.contains("\"s4\"") })
        assertTrue(problems.any { it.contains("s5") })
    }

    @Test
    fun `a removed slide must be gone and the others stay as they were, in order`() {
        val removed = original.copy(slides = listOf(original.slides[0], original.slides[2]))
        assertEquals(emptyList(), SlideChanges.problems(original, SlideChange.Remove("s2"), "s4", removed))

        assertTrue(
            SlideChanges.problems(original, SlideChange.Remove("s2"), "s4", original).single().contains("still in the content block")
        )
        val reordered = original.copy(slides = listOf(original.slides[2], original.slides[0]))
        assertTrue(SlideChanges.problems(original, SlideChange.Remove("s2"), "s4", reordered).single().contains("order"))
        val tooMany = original.copy(slides = listOf(original.slides[0]))
        assertTrue(SlideChanges.problems(original, SlideChange.Remove("s2"), "s4", tooMany).single().contains("s3"))
    }

    @Test
    fun `changes that can't be made are refused before the AI`() {
        assertNull(SlideChanges.refusal(original, SlideChange.Add(null, "")))
        assertNotNull(SlideChanges.refusal(original, SlideChange.Add("s9", "")))
        assertNotNull(SlideChanges.refusal(original, SlideChange.Add("s1", "x".repeat(SlideChanges.MAX_INSTRUCTION_LENGTH + 1))))
        assertNotNull(SlideChanges.refusal(original, SlideChange.Remove("s9")))
        assertNotNull(SlideChanges.refusal(original.copy(slides = original.slides.take(1)), SlideChange.Remove("s1")))
    }
}

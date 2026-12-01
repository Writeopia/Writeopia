package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresentationContentTest {

    private val content = WebPresentationContentApi(
        listOf(
            WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "Create your fight club!"))),
            WebPresentationSlideApi(
                "s2",
                listOf(WebPresentationFieldApi("title", "When"), WebPresentationFieldApi("point1", "Every Friday at 15:00!"))
            ),
        )
    )

    private val page =
        "<!doctype html><html><head><style>h2{color:red}</style>" +
            "<script type=\"application/json\" id=\"writeopia-content\">${PresentationContent.encode(content)}</script>" +
            "</head><body><h1 data-wr=\"s1.title\"></h1><h2 data-wr='s2.title'></h2><p data-wr=\"s2.point1\"></p></body></html>"

    @Test
    fun `the content is read back from the page`() {
        assertEquals(content, PresentationContent.extract(page))
        assertEquals(setOf("s1.title", "s2.title", "s2.point1"), PresentationContent.keys(content))
        assertEquals(PresentationContent.keys(content), PresentationContent.boundKeys(page))
        assertNull(PresentationContent.extract("<html><body>no block</body></html>"))
        assertNull(PresentationContent.extract("<script id=\"writeopia-content\">{not json</script>"))
    }

    @Test
    fun `replacing the texts changes the block and nothing else`() {
        val edited = content.copy(
            slides = content.slides.map { slide ->
                slide.copy(fields = slide.fields.map { it.copy(text = it.text.uppercase()) })
            }
        )

        val updated = PresentationContent.replace(page, edited)

        assertEquals(edited, PresentationContent.extract(updated))
        assertEquals(PresentationContent.withoutBlock(page), PresentationContent.withoutBlock(updated))
    }

    @Test
    fun `a text can't close the block or open a script`() {
        val evil = content.copy(
            slides = listOf(WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "</script><script>alert(1)</script><!--"))))
        )

        val updated = PresentationContent.replace(page, evil)

        assertFalse(updated.contains("</script><script>alert(1)"))
        assertFalse(updated.contains("<!--"))
        assertEquals(evil, PresentationContent.extract(updated))
    }

    @Test
    fun `only texts may change`() {
        val renamed = content.copy(slides = content.slides.reversed())
        val newKey = content.copy(slides = listOf(content.slides[0].copy(fields = listOf(WebPresentationFieldApi("headline", "x"))), content.slides[1]))
        val newText = content.copy(slides = listOf(content.slides[0].copy(fields = listOf(WebPresentationFieldApi("title", "Other"))), content.slides[1]))

        assertFalse(PresentationContent.sameStructure(content, renamed))
        assertFalse(PresentationContent.sameStructure(content, newKey))
        assertTrue(PresentationContent.sameStructure(content, newText))
    }

    @Test
    fun `limits and names are checked`() {
        assertEquals(emptyList(), PresentationContent.problems(content))
        assertNotNull(PresentationContent.problems(WebPresentationContentApi()).firstOrNull())
        val long = WebPresentationContentApi(listOf(WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "x".repeat(2_001))))))
        assertTrue(PresentationContent.problems(long).single().contains("longer"))
        val twice = WebPresentationContentApi(listOf(WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("a", ""), WebPresentationFieldApi("a", "")))))
        assertTrue(PresentationContent.problems(twice).single().contains("same key"))
        val badId = WebPresentationContentApi(listOf(WebPresentationSlideApi("s 1\"", listOf(WebPresentationFieldApi("a", "")))))
        assertTrue(PresentationContent.problems(badId).single().contains("Slide ids"))
    }
}

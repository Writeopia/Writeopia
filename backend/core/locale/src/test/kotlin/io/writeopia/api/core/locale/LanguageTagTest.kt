package io.writeopia.api.core.locale

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LanguageTagTest {

    @Test
    fun `tags are read leniently`() {
        assertEquals(LanguageTag("pt", "BR"), LanguageTag.parse("pt-BR"))
        assertEquals(LanguageTag("pt", "BR"), LanguageTag.parse("pt_br"))
        assertEquals(LanguageTag("sr", "ME"), LanguageTag.parse("sr-Latn-ME"))
        assertEquals(LanguageTag("es", "419"), LanguageTag.parse("es-419"))
        assertEquals(LanguageTag("en", null), LanguageTag.parse(" en "))
    }

    @Test
    fun `what is no tag is null`() {
        assertNull(LanguageTag.parse(""))
        assertNull(LanguageTag.parse("*"))
        assertNull(LanguageTag.parse("12-BR"))
        assertNull(LanguageTag.parse("pt-" + "x".repeat(40)))
    }

    @Test
    fun `a list keeps its order, skips what it can't read, and ignores weights`() {
        assertEquals(
            listOf(LanguageTag("pt", "BR"), LanguageTag("en", null)),
            LanguageTag.parseList("pt-BR, *, en;q=0.8"),
        )
        assertEquals(emptyList(), LanguageTag.parseList(null))
    }

    @Test
    fun `a long list is cut`() {
        assertEquals(LanguageTag.MAX_TAGS, LanguageTag.parseList(List(50) { "en" }.joinToString(",")).size)
    }
}

package io.writeopia.api.core.locale

import kotlin.test.Test
import kotlin.test.assertEquals

class DateFormatTest {

    // 2026-12-31T02:00:00Z: still December 30 in São Paulo.
    private val lateNightUtc = 1_798_682_400_000L

    @Test
    fun `the day is written in the language of the client`() {
        assertEquals("December 31, 2026", DateFormat.format(lateNightUtc, LanguageTag.parseList("en-US"), null))
        assertEquals("31 de dezembro de 2026", DateFormat.format(lateNightUtc, LanguageTag.parseList("pt-BR"), "UTC"))
    }

    @Test
    fun `the day is the one of the client's time zone`() {
        assertEquals(
            "30 de dezembro de 2026",
            DateFormat.format(lateNightUtc, LanguageTag.parseList("pt-BR"), "America/Sao_Paulo"),
        )
    }

    @Test
    fun `an unknown time zone or language falls back to UTC and English`() {
        assertEquals("December 31, 2026", DateFormat.format(lateNightUtc, LanguageTag.parseList("xx"), "Mars/Base"))
    }
}

package io.writeopia.api.core.locale

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Writes a day the way a language writes it: "31 de dezembro de 2026" for pt-BR, "December 31,
 * 2026" for en-US. Like [PriceFormat], so that the apps show the text as it is.
 */
object DateFormat {

    /**
     * The day of [epochMillis] in [timeZone] (an IANA id such as "America/Sao_Paulo"; UTC when
     * null or unknown), written for the first of [languages] that is a known language.
     */
    fun format(epochMillis: Long, languages: List<LanguageTag>, timeZone: String?): String {
        val zone = timeZone?.let { runCatching { ZoneId.of(it.trim()) }.getOrNull() } ?: ZoneOffset.UTC
        val day = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(localeOf(languages)).format(day)
    }
}

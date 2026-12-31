package io.writeopia.structured

import io.ktor.http.Url

/**
 * The computer [url] leads to, when it isn't this one: what is sent there leaves this computer. An
 * address that can't be read counts as another computer. Read as the requests read it.
 */
internal fun otherComputerOf(url: String): String? {
    val host = runCatching { Url(url).host }.getOrNull().orEmpty().removeSurrounding("[", "]").lowercase()
    return if (host == "localhost" || host == "::1" || host == "0.0.0.0" || LOOPBACK.matches(host)) null else host.ifEmpty { url }
}

/** 127.0.0.0/8, written out whole: `127.example.com` is a name like any other. */
private val LOOPBACK = Regex("""127\.\d{1,3}\.\d{1,3}\.\d{1,3}""")

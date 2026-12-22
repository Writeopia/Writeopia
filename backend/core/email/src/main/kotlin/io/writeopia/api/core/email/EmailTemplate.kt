package io.writeopia.api.core.email

import java.util.concurrent.ConcurrentHashMap

/**
 * An email whose words live in `src/main/resources/emails/<name>/`: `subject.txt`, `body.txt`
 * and `body.html`. A `{{key}}` in them is replaced by the value given for it, escaped in the
 * HTML. Edit the words there, not in code.
 *
 * The files are resources of this module's jar, registered for GraalVM native images by its own
 * META-INF/native-image/io.writeopia/email/resource-config.json, so auth and communication find
 * them in their native images too.
 */
class EmailTemplate private constructor(
    val name: String,
    private val subject: String,
    private val text: String,
    private val html: String,
) {
    /** The email with [values] in place. Fails when a file asks for a key [values] lacks. */
    fun render(values: Map<String, String>): RenderedEmail =
        RenderedEmail(
            subject = fill(subject, values, escape = false),
            text = fill(text, values, escape = false),
            html = fill(html, values, escape = true),
        )

    private fun fill(template: String, values: Map<String, String>, escape: Boolean): String =
        PLACEHOLDER.replace(template) { match ->
            val key = match.groupValues[1]
            val value = values[key]
                ?: throw IllegalArgumentException("Email template '$name' needs a value for {{$key}}")
            if (escape) escapeHtml(value) else value
        }

    companion object {
        private val PLACEHOLDER = Regex("""\{\{\s*([A-Za-z0-9_]+)\s*\}\}""")
        private val cache = ConcurrentHashMap<String, EmailTemplate>()

        /** The template in `emails/<name>/`, read once. */
        fun named(name: String): EmailTemplate = cache.computeIfAbsent(name, ::load)

        private fun load(name: String): EmailTemplate =
            EmailTemplate(
                name = name,
                subject = read(name, "subject.txt").trim(),
                text = read(name, "body.txt").trimEnd(),
                html = read(name, "body.html").trimEnd(),
            )

        private fun read(name: String, file: String): String {
            val path = "emails/$name/$file"
            val stream = EmailTemplate::class.java.classLoader.getResourceAsStream(path)
                ?: throw IllegalStateException("Email template file $path not found")
            return stream.use { it.readBytes().decodeToString() }
        }

        private fun escapeHtml(value: String): String =
            buildString(value.length) {
                value.forEach { c ->
                    when (c) {
                        '&' -> append("&amp;")
                        '<' -> append("&lt;")
                        '>' -> append("&gt;")
                        '"' -> append("&quot;")
                        '\'' -> append("&#39;")
                        else -> append(c)
                    }
                }
            }
    }
}

data class RenderedEmail(val subject: String, val text: String, val html: String)

/** Renders the template [name] with [values] and sends it to [toEmail]. */
internal suspend fun EmailSender.sendTemplate(
    name: String,
    toEmail: String,
    values: Map<String, String>,
): Boolean {
    val email = EmailTemplate.named(name).render(values)
    return send(toEmail = toEmail, subject = email.subject, text = email.text, html = email.html)
}

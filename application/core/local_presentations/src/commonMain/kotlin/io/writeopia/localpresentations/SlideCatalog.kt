package io.writeopia.localpresentations

import io.writeopia.ai.structured.JsonShape
import io.writeopia.ai.structured.StructuredAnswerException
import io.writeopia.localpresentations.Slide.Companion.TITLE_KEY
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * What the bundled framework can draw (`catalog.json`). The prompts and the shapes of the answers
 * are made from it, so a new layout of the framework needs no change here.
 */
@Serializable
data class SlideCatalog(
    val format: Int,
    val frameworkVersion: String,
    val layouts: List<Layout>,
    val themes: List<Theme>,
    val transitions: List<String>,
) {
    @Serializable
    data class Layout(
        val id: String,
        val use: String,
        val position: Position,
        val image: Boolean,
        /** Fits any content, so it can replace a layout that repeats or that can't be written. */
        val general: Boolean = false,
        val fields: List<Field>,
    )

    @Serializable
    enum class Position {
        @SerialName("first")
        FIRST,

        @SerialName("middle")
        MIDDLE,

        @SerialName("last")
        LAST,
    }

    @Serializable
    data class Field(
        val key: String,
        val words: Int? = null,
        val maxChars: Int? = null,
        /** Must come from the person's own text, or the model would make it up. */
        val fromSource: SourceKind? = null,
        /** The slide works without it. */
        val optional: Boolean = false,
        /** The least and the most items, for a field that repeats. */
        val repeat: List<Int>? = null,
        /** The texts of each item, when it has several. */
        val parts: List<Part>? = null,
    ) {
        val count: IntRange? get() = repeat?.takeIf { it.size == 2 && it[0] <= it[1] }?.let { it[0]..it[1] }
    }

    @Serializable
    data class Part(val key: String, val words: Int, val maxChars: Int) {
        /** The property of the answer: `Label` → `label`. */
        val name: String get() = key.replaceFirstChar { it.lowercase() }
    }

    @Serializable
    enum class SourceKind {
        /** A figure. */
        @SerialName("number")
        NUMBER,

        /** Exact words. */
        @SerialName("words")
        WORDS,
    }

    @Serializable
    data class Theme(val id: String, val use: String)

    fun layout(id: String): Layout? = layouts.firstOrNull { it.id == id }

    /** The layouts for a position that [source] has what they need for. */
    internal fun layouts(position: Position, source: SourceText): List<Layout> = layouts.filter { layout ->
        layout.position == position &&
            layout.fields.all { it.optional || it.fromSource == null || source.offers(it.fromSource) }
    }

    /** A layout for any content, other than [others] when there is one. */
    internal fun general(vararg others: String?): Layout? {
        val general = layouts.filter { it.general && it.position == Position.MIDDLE }
        return general.firstOrNull { it.id !in others } ?: general.firstOrNull()
    }

    companion object {
        fun parse(json: String): SlideCatalog = Deck.json.decodeFromString(serializer(), json)
    }
}

/** The title comes from the outline; the model writes the rest. */
private val SlideCatalog.Layout.written: List<SlideCatalog.Field> get() = fields.filter { it.key != TITLE_KEY }

internal val SlideCatalog.Layout.titleLimit: Int get() = fields.firstOrNull { it.key == TITLE_KEY }?.maxChars ?: 60

/** How many characters fit in the text with this key (`title`, `point2`, `step1Label`). */
internal fun SlideCatalog.Layout.limitOf(key: String): Int? {
    for (field in fields) {
        if (field.count == null) {
            if (field.key == key) return field.maxChars
            continue
        }
        val rest = key.removePrefix(field.key)
        if (rest == key || rest.firstOrNull()?.isDigit() != true) continue
        val parts = field.parts ?: return field.maxChars
        return parts.firstOrNull { it.key == rest.dropWhile(Char::isDigit) }?.maxChars
    }
    return null
}

internal fun SlideCatalog.Layout.shape(): JsonShape = JsonShape.Object(
    written.map { field ->
        val item = field.parts?.let { parts -> JsonShape.Object(parts.map { it.name to JsonShape.Text }) } ?: JsonShape.Text
        field.key to (field.count?.let { JsonShape.Items(item, it) } ?: item)
    }
)

/** How long each text may be, in words for the model. */
internal fun SlideCatalog.Layout.instructions(): String = written.joinToString("\n") { field ->
    val count = field.count?.let { "${it.first} to ${it.last} items, each " }.orEmpty()
    val origin = when (field.fromSource) {
        SlideCatalog.SourceKind.NUMBER -> ", only the figure with its unit or currency sign, copied from the source"
        SlideCatalog.SourceKind.WORDS ->
            if (field.optional) {
                ", copied from the source, or \"none\" when it isn't there"
            } else {
                ", copied from the source word for word"
            }
        null -> ""
    }
    val size = field.parts?.joinToString(" and ") { "\"${it.name}\" at most ${it.words} words" }
        ?: "at most ${field.words ?: 12} words"
    "- \"${field.key}\": $count$size$origin"
}

/** The texts of an answer, keyed as the framework wants them, and what didn't fit. */
internal class WrittenFields(val fields: List<Slide.Field>, val tooLong: List<String>)

/** Reads [answer]. Throws [StructuredAnswerException] when it doesn't have the shape of [shape]. */
internal fun SlideCatalog.Layout.read(answer: String, source: SourceText): WrittenFields {
    val answered = answerObject(answer) ?: throw StructuredAnswerException("The answer was not a JSON object.")
    val fields = mutableListOf<Slide.Field>()
    val tooLong = mutableListOf<String>()

    fun add(value: JsonElement?, key: String, limit: Int?) {
        val text = value.text() ?: throw StructuredAnswerException("\"$key\" was empty.")
        val most = limit ?: 90
        if (text.length > most) tooLong += "\"$key\" had ${text.length} characters; at most $most fit."
        fields += Slide.Field(key, text.shortened(most))
    }

    fun addItem(value: JsonElement?, field: SlideCatalog.Field, key: String) {
        val parts = field.parts ?: return add(value, key, field.maxChars)
        parts.forEach { part -> add((value as? JsonObject)?.get(part.name), key + part.key, part.maxChars) }
    }

    for (field in written) {
        val count = field.count
        val value = answered[field.key]
        if (count == null) {
            if (field.fromSource != null && !source.has(value.text().orEmpty(), field.fromSource)) {
                if (field.optional) continue
                throw StructuredAnswerException("\"${field.key}\" was not in the source. Copy it from there.")
            }
            addItem(value, field, field.key)
        } else {
            val items = (value as? JsonArray)?.takeIf { it.size >= count.first }
                ?: throw StructuredAnswerException("\"${field.key}\" needs at least ${count.first} items.")
            items.take(count.last).forEachIndexed { index, item -> addItem(item, field, "${field.key}${index + 1}") }
        }
    }
    return WrittenFields(fields, tooLong)
}

internal fun answerObject(answer: String): JsonObject? =
    runCatching { Deck.json.parseToJsonElement(answer) as? JsonObject }.getOrNull()

/** The text of a JSON string without the space around it; null when it is empty or something else. */
internal fun JsonElement?.text(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

/** At most [limit] characters, ending at a word, with "…" when something was left out. */
internal fun String.shortened(limit: Int): String {
    if (length <= limit) return this
    val start = take(limit - 1).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
    // Languages written without spaces have no word to end at.
    val end = start.indexOfLast(Char::isWhitespace).takeIf { it > limit / 2 } ?: start.length
    return start.take(end).trim { it.isWhitespace() || it in ".,;:!?-–—、。" } + "…"
}

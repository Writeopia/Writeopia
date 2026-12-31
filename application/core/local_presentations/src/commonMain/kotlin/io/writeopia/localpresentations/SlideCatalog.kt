package io.writeopia.localpresentations

import io.writeopia.structured.JsonShape
import io.writeopia.structured.StructuredAnswerException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
    enum class Position {
        @SerialName("first")
        FIRST,

        @SerialName("middle")
        MIDDLE,

        @SerialName("last")
        LAST,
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

    @Serializable
    data class Part(val key: String, val words: Int, val maxChars: Int) {
        /** The property of the answer: `Label` → `label`. */
        internal val name: String get() = key.replaceFirstChar { it.lowercase() }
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
        internal val count: IntRange?
            get() = repeat?.takeIf { it.size == 2 && it[0] <= it[1] }?.let { it[0]..it[1] }
    }

    @Serializable
    data class Layout(
        val id: String,
        val use: String,
        val position: Position,
        val fields: List<Field>,
        /** Fits any content, so it can replace a layout that repeats or that can't be written. */
        val general: Boolean = false,
    ) {
        /** The title comes from the outline; the model writes the rest. */
        private val written: List<Field> get() = fields.filter { it.key != TITLE_KEY }

        internal val titleLimit: Int get() = fields.firstOrNull { it.key == TITLE_KEY }?.maxChars ?: 60

        internal val needsSource: Boolean get() = fields.any { it.fromSource != null }

        internal val shape: JsonShape
            get() = JsonShape.Fields(
                written.map { field ->
                    val item = field.parts?.let { parts -> JsonShape.Fields(parts.map { it.name to JsonShape.Text }) }
                        ?: JsonShape.Text
                    field.key to (field.count?.let { JsonShape.Items(item, it) } ?: item)
                }
            )

        /** How long each text may be, in words for the model. */
        internal val instructions: String
            get() = written.joinToString("\n") { field ->
                val count = field.count?.let { "${it.first} to ${it.last} items, each " }.orEmpty()
                val origin = when (field.fromSource) {
                    SourceKind.NUMBER -> ", only the figure with its unit or currency sign, copied from the source"
                    SourceKind.WORDS ->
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

        /** How many characters fit in the text with this key (`title`, `point2`, `step1Label`). */
        internal fun limit(key: String): Int? {
            for (field in fields) {
                if (field.count == null) {
                    if (field.key == key) return field.maxChars
                    continue
                }
                val rest = key.removePrefix(field.key)
                if (rest == key || rest.firstOrNull()?.isDigit() != true) continue
                val part = rest.dropWhile { it.isDigit() }
                return if (field.parts != null) field.parts.firstOrNull { it.key == part }?.maxChars else field.maxChars
            }
            return null
        }

        /**
         * The keys of the next text there is room for after those in [keys]; empty when it is full.
         */
        internal fun missingKeys(keys: Set<String>): List<String> {
            for (field in fields) {
                val count = field.count
                if (count == null) {
                    if (field.key !in keys) return listOf(field.key)
                    continue
                }
                for (number in 1..count.last) {
                    val item = field.parts?.map { "${field.key}$number${it.key}" } ?: listOf("${field.key}$number")
                    if (item.none { it in keys }) return item
                }
            }
            return emptyList()
        }

        /**
         * The texts of [answer], keyed as the framework wants them (`point1`, `step2Label`), and
         * which were too long (they are cut). Throws when the answer doesn't have the shape of [shape].
         */
        internal fun read(answer: String, source: SourceText): WrittenFields {
            val answered = answer.toJsonObject()
            val texts = mutableListOf<Slide.Field>()
            val tooLong = mutableListOf<String>()

            fun add(value: JsonElement?, key: String, limit: Int?) {
                val text = value.text() ?: throw StructuredAnswerException("\"$key\" was empty.")
                val max = limit ?: DEFAULT_LIMIT
                if (text.length > max) tooLong += "\"$key\" had ${text.length} characters; at most $max fit."
                texts += Slide.Field(key, text.shortened(max))
            }

            fun addItem(value: JsonElement?, field: Field, key: String) {
                if (field.parts == null) return add(value, key, field.maxChars)
                field.parts.forEach { part -> add((value as? JsonObject)?.get(part.name), key + part.key, part.maxChars) }
            }

            for (field in written) {
                val value = answered[field.key]
                val count = field.count
                if (count == null) {
                    if (field.fromSource != null && !source.has(value.text().orEmpty(), field.fromSource)) {
                        if (field.optional) continue
                        throw StructuredAnswerException("\"${field.key}\" was not in the source. Copy it from there.")
                    }
                    addItem(value, field, field.key)
                    continue
                }
                val items = value as? JsonArray
                if (items == null || items.size < count.first) {
                    throw StructuredAnswerException("\"${field.key}\" needs at least ${count.first} items.")
                }
                items.take(count.last).forEachIndexed { index, item -> addItem(item, field, "${field.key}${index + 1}") }
            }
            return WrittenFields(texts, tooLong)
        }
    }

    internal class WrittenFields(val fields: List<Slide.Field>, val tooLong: List<String>)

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
        const val TITLE_KEY = "title"
        private const val DEFAULT_LIMIT = 90
    }
}

internal val PresentationJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

/** The object of a model's answer; refused when it isn't one. */
internal fun String.toJsonObject(): JsonObject =
    runCatching { PresentationJson.parseToJsonElement(this) as? JsonObject }.getOrNull()
        ?: throw StructuredAnswerException("The answer was not a JSON object.")

/** A text of a model's answer, trimmed; null when it is empty or something else. */
internal fun JsonElement?.text(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

package io.writeopia.localpresentations

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The presentations of one workspace, each in its folder: `info.json`, `deck.json` and `assets/`. */
internal class PresentationFiles(private val folder: File, private val remove: (File) -> Boolean = File::delete) {

    fun all(): List<LocalPresentation> =
        folder.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull(::read).sortedByDescending { it.info.createdAt }

    private fun read(folder: File): LocalPresentation? {
        val info = folder.resolve(INFO).decode<LocalPresentation.Info>() ?: return null
        return LocalPresentation(folder.name, info, folder.resolve(DECK).decode<Deck>())
    }

    private inline fun <reified T> File.decode(): T? =
        runCatching { PresentationJson.decodeFromString<T>(readText()) }.getOrNull()

    fun save(presentation: LocalPresentation) {
        val folder = folder.resolve(presentation.id)
        folder.resolve(INFO).replace(PresentationJson.encodeToString(presentation.info).encodeToByteArray())
        presentation.deck?.let { deck ->
            folder.resolve(DECK).replace(PresentationJson.encodeToString(deck).encodeToByteArray())
        }
    }

    fun asset(name: String, id: String): File = folder.resolve(id).resolve(ASSETS).resolve(name)

    fun saveAsset(data: ByteArray, name: String, id: String) = asset(name, id).replace(data)

    /** Deletes the images that were removed from the slides. */
    fun deleteUnusedAssets(presentation: LocalPresentation) {
        // Without a deck that can be read, nothing says which are unused.
        val deck = presentation.deck ?: return
        val used = deck.slides.mapNotNull { it.image?.name }.toSet()
        folder.resolve(presentation.id).resolve(ASSETS).listFiles().orEmpty()
            .filter { it.name !in used }
            .forEach { it.delete() }
    }

    /** False when something of it is still there. */
    fun delete(id: String): Boolean {
        val folder = folder.resolve(id)
        val info = folder.resolve(INFO)
        // What makes it a presentation goes last, so one deleted half way is still listed, to try again.
        val others = folder.walkBottomUp().filter { it != folder && it != info }.toList()
        return (others + info + folder).all { remove(it) || !it.exists() }
    }

    /** The file is replaced whole, so quitting the app never leaves half of one. */
    private fun File.replace(data: ByteArray) {
        Files.createDirectories(parentFile.toPath())
        val temporary = Files.createTempFile(parentFile.toPath(), name, ".tmp")
        try {
            Files.write(temporary, data)
            try {
                Files.move(temporary, toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private companion object {
        const val INFO = "info.json"
        const val DECK = "deck.json"
        const val ASSETS = "assets"
    }
}

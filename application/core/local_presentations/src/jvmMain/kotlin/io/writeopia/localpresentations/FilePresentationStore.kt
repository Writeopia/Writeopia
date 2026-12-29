package io.writeopia.localpresentations

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Each presentation in a folder of [root]: `info.json`, `deck.json` and `assets/`. */
class FilePresentationStore(private val root: File) : PresentationStore {

    override suspend fun all(): List<LocalPresentation> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull(::read)
            .sortedByDescending { it.info.createdAt }
            .onEach(::deleteUnusedImages)
    }

    private fun read(folder: File): LocalPresentation? {
        val info = runCatching {
            Deck.json.decodeFromString(LocalPresentation.Info.serializer(), File(folder, INFO).readText())
        }.getOrNull()?.takeIf { it.id == folder.name } ?: return null
        val deck = runCatching { Deck.json.decodeFromString(Deck.serializer(), File(folder, DECK).readText()) }.getOrNull()
        return LocalPresentation(info, deck)
    }

    private fun deleteUnusedImages(presentation: LocalPresentation) {
        // Without a deck that can be read, nothing says which are unused.
        val used = presentation.deck?.slides?.mapNotNull { it.image?.name }?.toSet() ?: return
        File(folder(presentation.id), ASSETS).listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    override suspend fun save(presentation: LocalPresentation) = withContext(Dispatchers.IO) {
        val folder = folder(presentation.id)
        folder.mkdirs()
        val info = Deck.json.encodeToString(LocalPresentation.Info.serializer(), presentation.info)
        File(folder, INFO).replaceWith(info.encodeToByteArray())
        presentation.deck?.let { File(folder, DECK).replaceWith(it.toJson().encodeToByteArray()) }
        Unit
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        folder(id).deleteRecursively()
        Unit
    }

    override suspend fun saveImage(id: String, image: ByteArray): String = withContext(Dispatchers.IO) {
        val file = SlideImageFile.of(image)
        val folder = File(folder(id), ASSETS)
        folder.mkdirs()
        File(folder, file.name).replaceWith(file.data)
        file.name
    }

    override suspend fun image(id: String, name: String): ByteArray? = withContext(Dispatchers.IO) {
        // A name, never a path that leads elsewhere.
        if (File(name).name != name) return@withContext null
        File(File(folder(id), ASSETS), name).takeIf { it.isFile }?.readBytes()
    }

    private fun folder(id: String) = File(root, id)

    /** Replaced whole, so quitting the app never leaves half a file. */
    private fun File.replaceWith(data: ByteArray) {
        val new = File(parentFile, "$name.new")
        new.writeBytes(data)
        Files.move(new.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        const val INFO = "info.json"
        const val DECK = "deck.json"
        const val ASSETS = "assets"
    }
}

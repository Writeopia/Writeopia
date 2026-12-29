package io.writeopia.localpresentations

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The parts that only the desktop has: files, images, the page and the server. */
class SlidesOnThisComputerTest {
    private val folder: File = Files.createTempDirectory("presentations").toFile()

    @AfterTest
    fun tearDown() {
        folder.deleteRecursively()
    }

    private val image = SlideImage("assets/a.png", "A loaf", SlideImage.Place.SIDE)
    private val deck = Deck(
        id = "d1",
        title = "</script><b>",
        language = "en",
        theme = Deck.Theme("paper"),
        slides = listOf(
            Slide("s1", "cover", Slide.Status.READY, fields = listOf(Slide.Field("title", "One\nTwo")), image = image)
        ),
    )

    @Test
    fun `the bundled framework is the released one`() {
        val sums = SlidesFramework.file("checksums.txt").decodeToString().lines().filter { it.isNotBlank() }
        assertEquals(6, sums.size)
        sums.forEach { line ->
            val (sum, name) = line.split(Regex("\\s+"))
            val digest = MessageDigest.getInstance("SHA-256").digest(SlidesFramework.file(name))
            assertEquals(sum, digest.joinToString("") { "%02x".format(it) }, name)
        }
    }

    @Test
    fun `the exported page has the deck and its images, and no text can close the script`() = runBlocking {
        val page = SlidesFramework.export(deck) { byteArrayOf(1, 2, 3) }
        assertFalse("</script><b>" in page)
        assertTrue("\\u003c/script>" in page)
        assertTrue("data:image/png;base64,AQID" in page)
    }

    // Files

    private fun kept(deck: Deck?) = LocalPresentation(
        LocalPresentation.Info("d1", "w", "root", request(), createdAt = 1),
        deck
    )

    @Test
    fun `presentations are read back, without the images nothing uses`() = runBlocking {
        val store = FilePresentationStore(folder)
        val used = store.saveImage("d1", picture(10, 10))
        val unused = store.saveImage("d1", picture(10, 10))
        val slides = deck.slides.map { it.copy(image = image.copy(src = "assets/$used")) }
        store.save(kept(deck.copy(slides = slides)))
        File(folder, "broken").mkdirs()

        assertEquals(listOf(kept(deck.copy(slides = slides))), store.all())
        assertTrue(store.image("d1", used) != null)
        assertNull(store.image("d1", unused))
        assertNull(store.image("d1", "../info.json"))
        store.delete("d1")
        assertEquals(emptyList(), store.all())
    }

    // Images

    private fun picture(width: Int, height: Int, format: EncodedImageFormat = EncodedImageFormat.PNG): ByteArray {
        val surface = Surface.makeRasterN32Premul(width, height)
        // The left half is red; the right one is left empty, or black in a JPEG.
        surface.canvas.drawRect(Rect.makeWH(width / 2f, height.toFloat()), Paint().apply { color = 0xFFFF0000.toInt() })
        return checkNotNull(surface.makeImageSnapshot().encodeToData(format)).bytes
    }

    @Test
    fun `a large photo becomes a smaller JPEG, a transparent image stays a PNG`() {
        val photo = SlideImageFile.of(picture(4000, 1000, EncodedImageFormat.JPEG))
        assertTrue(photo.name.endsWith(".jpg"))
        Image.makeFromEncoded(photo.data).let { assertEquals(2560 to 640, it.width to it.height) }
        assertTrue(SlideImageFile.of(picture(10, 10)).name.endsWith(".png"))
    }

    @Test
    fun `a photo is turned the way the camera was held, and forgets the rest`() {
        val turned = SlideImageFile.of(withExif(picture(40, 20, EncodedImageFormat.JPEG), orientation = 6))
        Image.makeFromEncoded(turned.data).let { assertEquals(20 to 40, it.width to it.height) }
        assertFalse("Exif" in turned.data.decodeToString())
    }

    /** [jpeg] with an EXIF block that says only how the camera was held. */
    private fun withExif(jpeg: ByteArray, orientation: Int): ByteArray {
        val tiff = byteArrayOf(0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)
        val exif = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
        val size = exif.size + 2
        return jpeg.copyOfRange(0, 2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, size.toByte()) + exif + jpeg.copyOfRange(2, jpeg.size)
    }

    @Test
    fun `what isn't an image is refused, SVG too`() {
        listOf("hello", "", "<svg xmlns='http://www.w3.org/2000/svg' width='9' height='9'/>").forEach {
            assertFailsWith<UnreadableImageException> { SlideImageFile.of(it.encodeToByteArray()) }
        }
    }

    // The server

    private fun serve(port: Int = 0, test: suspend (SlidesServer, FakeDecks, MutableStateFlow<Deck>) -> Unit) = runBlocking {
        val updates = MutableStateFlow(deck)
        val decks = FakeDecks(deck, updates, mapOf("a.png" to byteArrayOf(1, 2, 3)))
        val server = SlidesServer(preferredPort = port, browse = {}).also { it.connect(decks) }
        try {
            test(server, decks, updates)
        } finally {
            server.stop()
        }
    }

    private fun get(url: String, method: String = "GET") =
        (URI(url).toURL().openConnection() as HttpURLConnection).apply { requestMethod = method }

    @Test
    fun `it serves the page, the deck and its images, and nothing else`() = serve { server, _, _ ->
        val url = server.url("d1")
        assertTrue(url.startsWith("http://127.0.0.1:"))
        val page = get(url)
        assertEquals(200, page.responseCode)
        assertTrue(page.getHeaderField("Content-Security-Policy").startsWith("default-src 'none'"))
        assertContentEquals(SlidesFramework.file("index.html"), page.inputStream.readBytes())
        assertTrue(get(url + "slides.js").contentType.startsWith("text/javascript"))
        assertEquals(deck.toJson(), get(url + "deck.json").inputStream.readBytes().decodeToString())
        assertContentEquals(byteArrayOf(1, 2, 3), get(url + "assets/a.png").inputStream.readBytes())

        val root = url.removeSuffix("d1/")
        listOf(
            url + "assets/b.png",
            url + "assets/..%2f..%2finfo.json",
            url + "catalog.json",
            url + "../d1/none",
            root + "d2/",
            root,
            "http://127.0.0.1:${URI(url).port}/wrong/d1/deck.json",
        ).forEach { assertEquals(404, get(it).responseCode, it) }
        assertEquals(405, get(url, "POST").responseCode)
    }

    @Test
    fun `a site that points its name here is refused`() = serve { server, _, _ ->
        val url = URI(server.url("d1"))
        Socket("127.0.0.1", url.port).use { socket ->
            socket.getOutputStream().write(
                "GET ${url.path} HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n".encodeToByteArray()
            )
            assertTrue("403" in socket.getInputStream().bufferedReader().readLine())
        }
    }

    @Test
    fun `an open page gets each change`() = serve { server, decks, updates ->
        val connection = get(server.url("d1") + "events")
        val lines = connection.inputStream.bufferedReader()

        fun next(): String {
            assertEquals("event: deck", lines.readLine())
            return lines.readLine().removePrefix("data: ").also { assertEquals("", lines.readLine()) }
        }
        assertEquals(deck.toJson(), next())
        assertEquals(1, decks.shown)
        val changed = deck.copy(title = "Changed")
        updates.value = changed
        assertEquals(changed.toJson(), next())
        connection.disconnect()
    }

    @Test
    fun `it takes another port when its own is taken`() {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { taken ->
            serve(taken.localPort) { server, _, _ ->
                assertNotEquals(taken.localPort, URI(server.url("d1")).port)
                assertEquals(200, get(server.url("d1")).responseCode)
            }
        }
    }
}

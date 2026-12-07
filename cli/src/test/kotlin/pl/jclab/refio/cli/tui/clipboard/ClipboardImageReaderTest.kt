package pl.jclab.refio.cli.tui.clipboard

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.Random
import javax.imageio.ImageIO
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A terminal pastes only text, so the TUI asks the system for the clipboard image. These tests
 * replace the system tools with recorded answers.
 */
class ClipboardImageReaderTest {

    @TempDir
    lateinit var tmp: Path

    private val png: ByteArray = pngBytes(4, 3)

    private fun reader(os: String, env: Map<String, String> = emptyMap(), answers: (List<String>) -> CommandOutput?) =
        ClipboardImageReader(osName = os, env = { env[it] }, exec = CommandExec(answers), awtFallback = { null })

    private fun ok(text: String) = CommandOutput(0, text.toByteArray())
    private fun ok(bytes: ByteArray) = CommandOutput(0, bytes)
    private val failed = CommandOutput(1, ByteArray(0))

    @Test
    fun `macOS screenshot in the clipboard is read from the osascript hex dump`() {
        val hex = png.joinToString("") { "%02X".format(it) }
        val result = reader("Mac OS X") { cmd ->
            if (cmd.last().contains("PNGf")) ok("«data PNGf$hex»\n") else failed
        }.read()

        val found = assertIs<ClipboardImage.Found>(result)
        assertEquals("image/png", found.mediaType)
        assertContentEquals(png, found.bytes)
    }

    @Test
    fun `macOS image file copied in Finder is read from its path`() {
        val file = tmp.resolve("shot.png").also { Files.write(it, png) }
        val result = reader("Mac OS X") { cmd ->
            if (cmd.last().contains("furl")) ok("$file\n") else failed
        }.read()

        assertContentEquals(png, assertIs<ClipboardImage.Found>(result).bytes)
    }

    @Test
    fun `macOS clipboard with only text says there is no image`() {
        val result = reader("Mac OS X") { failed }.read()
        assertEquals(ClipboardImage.Missing(ClipboardImageReader.NO_IMAGE), result)
    }

    @Test
    fun `Wayland picks an offered image type`() {
        val asked = mutableListOf<List<String>>()
        val result = reader("Linux", mapOf("WAYLAND_DISPLAY" to "wayland-0")) { cmd ->
            asked += cmd
            when {
                "--list-types" in cmd -> ok("text/plain\nimage/png\n")
                cmd.last() == "image/png" -> ok(png)
                else -> failed
            }
        }.read()

        assertContentEquals(png, assertIs<ClipboardImage.Found>(result).bytes)
        assertEquals(listOf("wl-paste", "--no-newline", "--type", "image/png"), asked.last())
    }

    @Test
    fun `X11 reads a copied image file from the uri list`() {
        val file = tmp.resolve("diagram.png").also { Files.write(it, png) }
        val result = reader("Linux", mapOf("DISPLAY" to ":0")) { cmd ->
            when {
                "TARGETS" in cmd -> ok("TARGETS\ntext/uri-list\n")
                cmd.contains("text/uri-list") -> ok("${file.toUri()}\n")
                else -> failed
            }
        }.read()

        assertContentEquals(png, assertIs<ClipboardImage.Found>(result).bytes)
    }

    @Test
    fun `Linux without wl-paste or xclip tells the user what to install`() {
        val result = reader("Linux", mapOf("DISPLAY" to ":0", "WAYLAND_DISPLAY" to "wayland-0")) { null }.read()
        assertEquals(ClipboardImage.Missing(ClipboardImageReader.LINUX_TOOLS_MISSING), result)
    }

    @Test
    fun `Windows image comes back as base64 from PowerShell`() {
        val result = reader("Windows 11") { ok("IMG:" + Base64.getEncoder().encodeToString(png)) }.read()
        assertContentEquals(png, assertIs<ClipboardImage.Found>(result).bytes)
    }

    @Test
    fun `data that is not an image is not attached`() {
        val result = reader("Linux", mapOf("WAYLAND_DISPLAY" to "w")) { cmd ->
            if ("--list-types" in cmd) ok("image/png\n") else ok("not an image".toByteArray())
        }.read()
        assertIs<ClipboardImage.Missing>(result)
    }

    @Test
    fun `system tools failing falls back to AWT`() {
        val result = ClipboardImageReader(
            osName = "Linux", env = { null }, exec = CommandExec { null },
            awtFallback = { ClipboardImage.Found(png, "image/png") },
        ).read()
        assertContentEquals(png, assertIs<ClipboardImage.Found>(result).bytes)
    }

    @Test
    fun `an image over the size limit is scaled down to fit`() {
        val big = noisePng(600, 400)
        val limit = big.size / 3

        val fitted = assertIs<ClipboardImage.Found>(ClipboardImageReader.fit(ClipboardImage.Found(big, "image/png"), limit))

        assertTrue(fitted.bytes.size <= limit, "size ${fitted.bytes.size} over $limit")
        assertTrue(ImageIO.read(fitted.bytes.inputStream()) != null)
    }

    private fun pngBytes(width: Int, height: Int): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()

    /** Random pixels compress badly, so the PNG is large and a JPEG of it much smaller. */
    private fun noisePng(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val random = Random(7)
        for (x in 0 until width) for (y in 0 until height) image.setRGB(x, y, random.nextInt())
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}

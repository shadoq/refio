package pl.jclab.refio.cli.tui.clipboard

import mu.KotlinLogging
import pl.jclab.refio.core.services.ImagePreparationService
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

private val logger = KotlinLogging.logger {}

/** What the clipboard gave: an image ready to save, or why there is none. */
sealed interface ClipboardImage {
    class Found(val bytes: ByteArray, val mediaType: String) : ClipboardImage
    data class Missing(val reason: String) : ClipboardImage
}

/** Output of a finished command; [stdout] as raw bytes because some tools print image data. */
class CommandOutput(val exitCode: Int, val stdout: ByteArray) {
    val text: String get() = String(stdout, Charsets.UTF_8)
}

/** Runs a command; null when it could not be started (not installed) or did not finish in time. */
fun interface CommandExec {
    fun run(command: List<String>): CommandOutput?
}

/**
 * Reads an image from the system clipboard for the TUI. A terminal pastes only text, so the TUI
 * asks the system itself: `osascript` on macOS, `wl-paste` or `xclip` on Linux, PowerShell on
 * Windows; AWT is the fallback when that gives nothing. A copied image file (for example from
 * Finder or Explorer) counts as an image too. Images over the size limit are scaled down.
 */
class ClipboardImageReader(
    private val osName: String = System.getProperty("os.name") ?: "",
    private val env: (String) -> String? = System::getenv,
    private val exec: CommandExec = ProcessCommandExec(),
    private val awtFallback: () -> ClipboardImage? = ::readWithAwt,
) {

    fun read(): ClipboardImage {
        val os = osName.lowercase()
        val fromSystem = try {
            when {
                os.contains("mac") -> readMac()
                os.contains("win") -> readWindows()
                else -> readLinux()
            }
        } catch (e: Exception) {
            logger.debug(e) { "Reading the clipboard image through system tools failed" }
            null
        }
        if (fromSystem is ClipboardImage.Found) return fit(fromSystem)
        val fromAwt = try {
            awtFallback()
        } catch (e: Exception) {
            logger.debug(e) { "Reading the clipboard image through AWT failed" }
            null
        }
        if (fromAwt is ClipboardImage.Found) return fit(fromAwt)
        return fromSystem ?: fromAwt ?: ClipboardImage.Missing(NO_IMAGE)
    }

    private fun readMac(): ClipboardImage? {
        for (clipboardClass in listOf("PNGf", "JPEG", "GIFf")) {
            val out = exec.run(listOf("osascript", "-e", "the clipboard as «class $clipboardClass»")) ?: return null
            if (out.exitCode == 0) {
                decodeAppleScriptData(out.text)?.let { bytes -> found(bytes)?.let { return it } }
            }
        }
        val file = exec.run(listOf("osascript", "-e", "POSIX path of (the clipboard as «class furl»)"))
        if (file != null && file.exitCode == 0) {
            imageFile(file.text.trim())?.let { return it }
        }
        return ClipboardImage.Missing(NO_IMAGE)
    }

    private fun readWindows(): ClipboardImage? {
        val out = exec.run(listOf("powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command", WINDOWS_SCRIPT)) ?: return null
        if (out.exitCode != 0) return null
        val text = out.text.trim()
        return when {
            text.startsWith("IMG:") -> found(Base64.getDecoder().decode(text.removePrefix("IMG:").trim()))
            text.startsWith("FILE:") -> imageFile(text.removePrefix("FILE:").trim())
            else -> null
        } ?: ClipboardImage.Missing(NO_IMAGE)
    }

    private fun readLinux(): ClipboardImage? {
        if (!env("WAYLAND_DISPLAY").isNullOrBlank()) {
            val types = exec.run(listOf("wl-paste", "--list-types"))
            if (types != null) {
                return readLinuxTypes(types) { type -> exec.run(listOf("wl-paste", "--no-newline", "--type", type)) }
            }
        }
        if (!env("DISPLAY").isNullOrBlank()) {
            val types = exec.run(listOf("xclip", "-selection", "clipboard", "-t", "TARGETS", "-o"))
            if (types != null) {
                return readLinuxTypes(types) { type -> exec.run(listOf("xclip", "-selection", "clipboard", "-t", type, "-o")) }
            }
        }
        return ClipboardImage.Missing(LINUX_TOOLS_MISSING)
    }

    private fun readLinuxTypes(types: CommandOutput, readType: (String) -> CommandOutput?): ClipboardImage {
        val offered = types.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        IMAGE_TYPES.firstOrNull { it in offered }?.let { type ->
            val out = readType(type)
            if (out != null && out.exitCode == 0) {
                found(out.stdout)?.let { return it }
            }
        }
        if ("text/uri-list" in offered) {
            val out = readType("text/uri-list")
            if (out != null && out.exitCode == 0) {
                out.text.lines().map { it.trim() }.firstOrNull { it.startsWith("file://") }?.let { uri ->
                    val path = runCatching { Path.of(java.net.URI(uri)).toString() }.getOrNull()
                    path?.let { imageFile(it) }?.let { return it }
                }
            }
        }
        return ClipboardImage.Missing(NO_IMAGE)
    }

    private fun imageFile(path: String): ClipboardImage.Found? {
        if (path.isBlank()) return null
        val file = Path.of(path)
        if (!Files.isRegularFile(file)) return null
        val mediaType = MEDIA_TYPES_BY_EXTENSION[file.fileName.toString().substringAfterLast('.', "").lowercase()] ?: return null
        return ClipboardImage.Found(Files.readAllBytes(file), mediaType)
    }

    companion object {
        const val NO_IMAGE = "The clipboard has no image. Copy an image or a screenshot first."
        const val LINUX_TOOLS_MISSING =
            "Cannot read images from the clipboard: install wl-clipboard (Wayland) or xclip (X11)."

        private val IMAGE_TYPES = listOf("image/png", "image/jpeg", "image/gif", "image/webp")
        private val MEDIA_TYPES_BY_EXTENSION = mapOf(
            "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif", "webp" to "image/webp",
        )

        /** Prints `IMG:<base64 png>` for an image, `FILE:<path>` for a copied file, nothing otherwise. */
        private const val WINDOWS_SCRIPT = "Add-Type -AssemblyName System.Windows.Forms; Add-Type -AssemblyName System.Drawing; " +
            "\$img = [System.Windows.Forms.Clipboard]::GetImage(); " +
            "if (\$img) { \$ms = New-Object System.IO.MemoryStream; \$img.Save(\$ms, [System.Drawing.Imaging.ImageFormat]::Png); " +
            "[Console]::Out.Write('IMG:' + [Convert]::ToBase64String(\$ms.ToArray())) } " +
            "else { \$files = [System.Windows.Forms.Clipboard]::GetFileDropList(); " +
            "if (\$files.Count -gt 0) { [Console]::Out.Write('FILE:' + \$files[0]) } }"

        /** `osascript` prints clipboard data as `«data PNGf89504E47…»`; returns the bytes, or null. */
        internal fun decodeAppleScriptData(output: String): ByteArray? {
            val start = output.indexOf("«data ")
            if (start < 0) return null
            val end = output.indexOf('»', start)
            if (end < 0) return null
            val hex = output.substring(start + "«data ".length + 4, end).trim()
            if (hex.isEmpty() || hex.length % 2 != 0) return null
            return runCatching { ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() } }.getOrNull()
        }

        /** The image type read from the first bytes, or null when the data is not a supported image. */
        internal fun sniffMediaType(bytes: ByteArray): String? {
            fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
            return when {
                at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "image/png"
                at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> "image/jpeg"
                at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 -> "image/gif"
                bytes.size >= 12 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
                    String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
                else -> null
            }
        }

        private fun found(bytes: ByteArray): ClipboardImage.Found? =
            sniffMediaType(bytes)?.let { ClipboardImage.Found(bytes, it) }

        /**
         * Keeps an image within the size limit for attached images: a larger one is scaled so its
         * longer side is at most the limit's dimension and saved as PNG, or JPEG if PNG is still too big.
         */
        internal fun fit(image: ClipboardImage.Found, maxBytes: Int = ImagePreparationService.MAX_IMAGE_BYTES): ClipboardImage {
            if (image.bytes.size <= maxBytes) return image
            val decoded = runCatching { ImageIO.read(image.bytes.inputStream()) }.getOrNull()
                ?: return ClipboardImage.Missing("The clipboard image is larger than ${maxBytes / (1024 * 1024)} MB and cannot be scaled down.")
            val scale = minOf(1.0, ImagePreparationService.MAX_DIMENSION.toDouble() / maxOf(decoded.width, decoded.height))
            val width = maxOf(1, (decoded.width * scale).toInt())
            val height = maxOf(1, (decoded.height * scale).toInt())
            val png = encode(decoded, width, height, "png", BufferedImage.TYPE_INT_ARGB)
            if (png.size <= maxBytes) return ClipboardImage.Found(png, "image/png")
            val jpeg = encode(decoded, width, height, "jpg", BufferedImage.TYPE_INT_RGB)
            if (jpeg.size <= maxBytes) return ClipboardImage.Found(jpeg, "image/jpeg")
            return ClipboardImage.Missing("The clipboard image is larger than ${maxBytes / (1024 * 1024)} MB even after scaling down.")
        }

        private fun encode(source: BufferedImage, width: Int, height: Int, format: String, type: Int): ByteArray {
            val target = BufferedImage(width, height, type)
            val g = target.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                if (type == BufferedImage.TYPE_INT_RGB) {
                    g.color = java.awt.Color.WHITE
                    g.fillRect(0, 0, width, height)
                }
                g.drawImage(source, 0, 0, width, height, null)
            } finally {
                g.dispose()
            }
            return ByteArrayOutputStream().also { ImageIO.write(target, format, it) }.toByteArray()
        }

        /** AWT clipboard: an image, or the first copied file that is an image. Null when AWT is unavailable. */
        private fun readWithAwt(): ClipboardImage? {
            if (GraphicsEnvironment.isHeadless()) return null
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                val image = clipboard.getData(DataFlavor.imageFlavor) as? Image ?: return null
                val buffered = image as? BufferedImage ?: BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB).also {
                    val g = it.createGraphics()
                    g.drawImage(image, 0, 0, null)
                    g.dispose()
                }
                val bytes = ByteArrayOutputStream().also { ImageIO.write(buffered, "png", it) }.toByteArray()
                return ClipboardImage.Found(bytes, "image/png")
            }
            if (clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
                val files = clipboard.getData(DataFlavor.javaFileListFlavor) as? List<*> ?: return null
                val file = files.filterIsInstance<File>().firstOrNull() ?: return null
                val mediaType = MEDIA_TYPES_BY_EXTENSION[file.extension.lowercase()] ?: return null
                return ClipboardImage.Found(file.readBytes(), mediaType)
            }
            return null
        }
    }
}

/** Runs a process with a time limit, reading all of stdout; stderr is discarded. */
class ProcessCommandExec(private val timeoutSeconds: Long = 10) : CommandExec {
    override fun run(command: List<String>): CommandOutput? {
        val process = try {
            ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (_: Exception) {
            return null
        }
        process.outputStream.close()
        val reader = StreamRead { process.inputStream.readAllBytes() }.also { it.start() }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        return CommandOutput(process.exitValue(), reader.result())
    }
}

/** A background read of a process stream, so a full pipe cannot block `waitFor`. */
private class StreamRead(private val read: () -> ByteArray) : Thread() {
    @Volatile
    private var bytes: ByteArray = ByteArray(0)

    init {
        isDaemon = true
    }

    override fun run() {
        bytes = runCatching { read() }.getOrDefault(ByteArray(0))
    }

    fun result(): ByteArray {
        join(5_000)
        return bytes
    }
}

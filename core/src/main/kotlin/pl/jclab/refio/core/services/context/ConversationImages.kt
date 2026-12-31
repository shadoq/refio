package pl.jclab.refio.core.services.context

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.ContextType
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.llm.LLMContentPart
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.ModelDefinitions
import pl.jclab.refio.core.llm.adapters.InfergenicAdapter
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.ImagePreparationService
import pl.jclab.refio.core.tools.staysInProject
import pl.jclab.refio.core.utils.GsonInstance
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap

private val logger = dualLogger("ConversationImages")

/**
 * Images the user attached to a message (`@image:<path>`, a pasted image, an ACP image block).
 *
 * The message keeps only the path and media type in its metadata; the file is read again whenever
 * the history is sent. Only the newest images go to the model as images - each one costs a lot of
 * input tokens - and the older ones, like every image sent to a model without vision, become a
 * `[image: <path>]` line, so the model still knows an image was there.
 */
object ConversationImages {

    const val METADATA_KEY = "images"

    data class Attachment(val path: String, val mediaType: String)

    private val MEDIA_TYPES = mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
    )

    /** Extensions an image attachment may have. */
    val EXTENSIONS: Set<String> get() = MEDIA_TYPES.keys

    private val imagePreparation = ImagePreparationService()

    /** Tasks already warned that their model gets image placeholders, so the log says it once. */
    private val warnedTasks = ConcurrentHashMap.newKeySet<String>()

    fun mediaTypeOf(path: String): String? = MEDIA_TYPES[path.substringAfterLast('.', "").lowercase()]

    fun placeholder(path: String): String = "[image: $path]"

    fun fromRefs(refs: List<ContextReference>): List<Attachment> =
        refs.filter { it.type == ContextType.IMAGE }
            .mapNotNull { ref -> mediaTypeOf(ref.path)?.let { Attachment(ref.path, it) } }
            .distinct()

    /** [metadata] with [images] added under [METADATA_KEY]; unchanged when there is nothing to add. */
    fun withImages(metadata: String?, images: List<Attachment>): String? {
        if (images.isEmpty()) {
            return metadata
        }
        val target = if (metadata.isNullOrBlank()) {
            JsonObject()
        } else {
            val parsed = runCatching { GsonInstance.gson.fromJson(metadata, JsonElement::class.java) }.getOrNull()
            if (parsed == null || !parsed.isJsonObject) {
                logger.warn { "[IMAGES] Message metadata is not a JSON object; images not recorded" }
                return metadata
            }
            parsed.asJsonObject
        }
        val array = JsonArray()
        images.forEach { image ->
            array.add(JsonObject().apply {
                addProperty("path", image.path)
                addProperty("media_type", image.mediaType)
            })
        }
        target.add(METADATA_KEY, array)
        return GsonInstance.gson.toJson(target)
    }

    fun fromMetadata(metadata: String?): List<Attachment> {
        if (metadata.isNullOrBlank() || !metadata.contains(METADATA_KEY)) {
            return emptyList()
        }
        return try {
            val element = GsonInstance.gson.fromJson(metadata, JsonElement::class.java)
            val array = element?.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonArray(METADATA_KEY) ?: return emptyList()
            array.mapNotNull { item ->
                val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val path = obj.get("path")?.asString ?: return@mapNotNull null
                val mediaType = obj.get("media_type")?.asString ?: mediaTypeOf(path) ?: return@mapNotNull null
                Attachment(path, mediaType)
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Folder, under the project root, where pasted and received images are kept. */
    const val IMAGES_DIR = ".refio/images"

    /**
     * Saves an image that has no file yet (pasted from the clipboard, sent by an IDE over ACP) to
     * [IMAGES_DIR] and returns its path relative to [projectRoot], ready for an image reference.
     */
    fun save(projectRoot: Path, bytes: ByteArray, mediaType: String): String {
        val extension = MEDIA_TYPES.entries.firstOrNull { it.value == mediaType }?.key
            ?: throw IllegalArgumentException("Unsupported image type: $mediaType")
        require(bytes.size <= ImagePreparationService.MAX_IMAGE_BYTES) { "Image too large: ${bytes.size} bytes" }
        val dir = projectRoot.resolve(IMAGES_DIR)
        require(staysInProject(projectRoot, dir)) {
            "Image not saved: $IMAGES_DIR is a link that leads outside the project"
        }
        Files.createDirectories(dir)
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        var file = dir.resolve("$stamp.$extension")
        var counter = 1
        // A link with no target yet does not "exist", and writing to it would create the target.
        while (Files.exists(file) || Files.isSymbolicLink(file)) {
            file = dir.resolve("$stamp-${counter++}.$extension")
        }
        Files.write(file, bytes)
        return "$IMAGES_DIR/${file.fileName}"
    }

    /**
     * What to tell the user when this message attaches images but the model cannot read them, or
     * null when there is nothing to say. The model then gets only `[image: <path>]` lines.
     */
    fun visionNotice(refs: List<ContextReference>, provider: String?, model: String?): String? {
        val images = fromRefs(refs)
        if (images.isEmpty() || visionAllowed(provider, model)) {
            return null
        }
        val what = if (images.size == 1) "the attached image" else "the ${images.size} attached images"
        if (takesTextOnly(provider)) {
            return "Infergenic does not accept images: the model gets only the file path of $what. Pick a model with vision from another provider to send the image itself."
        }
        return "${model ?: "This model"} cannot read images: it gets only the file path of $what. Pick a model with vision to send the image itself."
    }

    /** Infergenic refuses image parts for every model, also one that has vision at another provider. */
    private fun takesTextOnly(provider: String?): Boolean =
        provider.equals(InfergenicAdapter.PROVIDER, ignoreCase = true)

    /** False for a provider that takes text only and a model known to lack vision; an unknown model may try. */
    fun visionAllowed(provider: String?, model: String?): Boolean {
        if (provider.isNullOrBlank() || model.isNullOrBlank()) {
            return true
        }
        if (takesTextOnly(provider)) {
            return false
        }
        val definition = ModelDefinitions.getDefinition(provider, model) ?: return true
        return definition.supportsVision
    }

    /**
     * Decides, for a whole history, which attached images the model sees as images: the newest
     * [maxInHistory] when [visionAllowed], none otherwise. Built once per request, then
     * [Plan.userMessage] renders each user message.
     */
    fun plan(
        history: List<ChatMessage>,
        maxInHistory: Int,
        visionAllowed: Boolean,
        projectRoot: Path?,
        taskId: String? = null,
    ): Plan {
        val attached = history.filter { it.role == MessageRole.USER }
            .associate { it.id to fromMetadata(it.metadata) }
            .filterValues { it.isNotEmpty() }
        if (attached.isEmpty()) {
            return Plan.NONE
        }
        if (!visionAllowed && taskId != null && warnedTasks.add(taskId)) {
            logger.warn { "[IMAGES] The model of task $taskId does not support images; they are sent as text placeholders" }
        }

        var budget = if (visionAllowed) maxInHistory.coerceAtLeast(0) else 0
        val sentAsImage = mutableSetOf<Pair<String, Int>>()
        history.asReversed().forEach { message ->
            val images = attached[message.id] ?: return@forEach
            for (index in images.indices.reversed()) {
                if (budget <= 0) {
                    return@forEach
                }
                sentAsImage += message.id to index
                budget--
            }
        }

        val parts = attached.mapValues { (messageId, images) ->
            images.mapIndexed { index, image ->
                val loaded = if ((messageId to index) in sentAsImage) load(image, projectRoot) else null
                loaded ?: LLMContentPart.Text(placeholder(image.path))
            }
        }
        return Plan(parts)
    }

    private fun load(image: Attachment, projectRoot: Path?): LLMContentPart.Image? = try {
        val raw = Paths.get(image.path)
        val file = if (raw.isAbsolute || projectRoot == null) raw else projectRoot.resolve(raw)
        if (!Files.isRegularFile(file) || Files.size(file) > ImagePreparationService.MAX_IMAGE_BYTES) {
            logger.warn { "[IMAGES] Image not readable or too large, sending a placeholder: ${image.path}" }
            null
        } else {
            val prepared = imagePreparation.prepare(Files.readAllBytes(file), image.mediaType)
            LLMContentPart.Image(prepared.mediaType, prepared.base64Data)
        }
    } catch (e: Exception) {
        logger.warn { "[IMAGES] Could not read image ${image.path}: ${e.message}" }
        null
    }

    /** What each user message of one history carries next to its text. */
    class Plan internal constructor(private val partsByMessage: Map<String, List<LLMContentPart>>) {

        /** The user message [message] with its images, or placeholders for them; [content] is its text. */
        fun userMessage(message: ChatMessage, content: String = message.content): LLMMessage {
            val extra = partsByMessage[message.id] ?: return LLMMessage(role = "user", content = content)
            val placeholders = extra.filterIsInstance<LLMContentPart.Text>().joinToString("\n") { it.text }
            val text = listOf(content, placeholders).filter { it.isNotBlank() }.joinToString("\n")
            val images = extra.filterIsInstance<LLMContentPart.Image>()
            if (images.isEmpty()) {
                return LLMMessage(role = "user", content = text)
            }
            val parts = buildList {
                if (text.isNotBlank()) add(LLMContentPart.Text(text))
                addAll(images)
            }
            return LLMMessage(role = "user", content = text, parts = parts)
        }

        companion object {
            val NONE = Plan(emptyMap())
        }
    }
}

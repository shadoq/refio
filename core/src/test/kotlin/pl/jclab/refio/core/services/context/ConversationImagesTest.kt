package pl.jclab.refio.core.services.context

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.api.models.ContextReference
import pl.jclab.refio.api.models.ContextType
import pl.jclab.refio.api.models.UserContextMetadata
import pl.jclab.refio.core.context.ContextRefSpec
import pl.jclab.refio.core.db.ChatMessage
import pl.jclab.refio.core.db.MessageRole
import pl.jclab.refio.core.llm.LLMContentPart
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.adapters.OllamaAdapter
import pl.jclab.refio.core.prompts.PromptInputProcessor
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Images the user attaches: `@image:` in the prompt and on the command line, kept on the message as a
 * path, sent to the model as an image only while it is among the newest few, and as a text line to a
 * model without vision. Each image costs a lot of input tokens, so the limit matters as much as the
 * delivery.
 */
class ConversationImagesTest {

    @TempDir
    lateinit var project: Path

    private fun png(name: String): String {
        val file = project.resolve(name)
        ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", file.toFile())
        return name
    }

    private fun userMessage(id: String, text: String, vararg images: String) = ChatMessage(
        id = id,
        taskId = "t1",
        role = MessageRole.USER,
        content = text,
        metadata = ConversationImages.withImages(null, images.map { ConversationImages.Attachment(it, "image/png") }),
        toolCalls = null,
        toolCallId = null,
        tokensIn = null,
        tokensOut = null,
        cost = null,
        createdAt = 0,
    )

    private fun imagesIn(message: LLMMessage) = message.parts.filterIsInstance<LLMContentPart.Image>()

    @Test
    fun `mentions inside pasted code are not context references`() {
        val prompt = "Why does @file:src/App.kt fail?\n```kotlin\n@file:JvmName(\"Utils\")\npackage x\n```\nand `@diff` is fine"

        val refs = PromptInputProcessor.extractInlineContextRefs(prompt)

        assertEquals(listOf(ContextType.FILE to "src/App.kt"), refs.map { it.type to it.path })
    }

    @Test
    fun `@image in the prompt and on the command line becomes an image reference`() {
        val inline = PromptInputProcessor.extractInlineContextRefs("What is wrong here? @image:shots/error.png thanks")
        val cli = ContextRefSpec.parse("@image:shots/error.png")

        assertEquals(listOf(ContextType.IMAGE to "shots/error.png"), inline.map { it.type to it.path })
        assertEquals(ContextType.IMAGE, cli.type)
        assertEquals("shots/error.png", cli.path)
    }

    @Test
    fun `images go into the message metadata next to the context refs, as paths`() {
        val withRefs = UserContextMetadata.toJson(listOf(ContextReference.file("A.kt")), "Added 1 file")
        val refs = listOf(ContextReference.image("shots/error.png"), ContextReference.file("A.kt"))

        val metadata = ConversationImages.withImages(withRefs, ConversationImages.fromRefs(refs))

        assertEquals(listOf(ConversationImages.Attachment("shots/error.png", "image/png")), ConversationImages.fromMetadata(metadata))
        assertEquals(1, UserContextMetadata.fromJson(metadata)!!.contextRefs.size, "the context refs stay readable")
        assertFalse(metadata!!.contains("base64"))
    }

    @Test
    fun `only the newest images reach the model as images, older ones as a placeholder line`() {
        val history = listOf(
            userMessage("m1", "First screen", png("one.png")),
            userMessage("m2", "Second screen", png("two.png")),
            userMessage("m3", "Third screen", png("three.png")),
        )

        val plan = ConversationImages.plan(history, maxInHistory = 2, visionAllowed = true, projectRoot = project)
        val rendered = history.map { plan.userMessage(it) }

        assertTrue(imagesIn(rendered[0]).isEmpty())
        assertTrue(rendered[0].content.contains("[image: one.png]"))
        assertEquals(1, imagesIn(rendered[1]).size)
        assertEquals(1, imagesIn(rendered[2]).size)
        assertEquals("image/png", imagesIn(rendered[2]).single().mediaType)
    }

    @Test
    fun `the agent history builder hands the user message its image`() {
        val history = listOf(userMessage("m1", "Look", png("one.png")))
        val plan = ConversationImages.plan(history, maxInHistory = 3, visionAllowed = true, projectRoot = project)

        val message = ConversationContextBuilder().convertChatMessageToLLMMessage(history.single(), { it.content }, images = plan)!!

        assertEquals(1, imagesIn(message).size)
        assertEquals(LLMContentPart.Text("Look"), message.parts.first())
    }

    @Test
    fun `a model without vision gets placeholders instead of images`() {
        val history = listOf(userMessage("m1", "Look at this", png("one.png")))

        val message = ConversationImages.plan(history, maxInHistory = 3, visionAllowed = false, projectRoot = project, taskId = "t1")
            .userMessage(history.single())

        assertTrue(imagesIn(message).isEmpty())
        assertEquals("Look at this\n[image: one.png]", message.content)
    }

    @Test
    fun `a missing image file becomes a placeholder instead of failing the turn`() {
        val history = listOf(userMessage("m1", "Look", "gone.png"))

        val message = ConversationImages.plan(history, 3, visionAllowed = true, projectRoot = project).userMessage(history.single())

        assertTrue(imagesIn(message).isEmpty())
        assertTrue(message.content.endsWith("[image: gone.png]"))
    }

    @Test
    fun `the user is told when the model cannot read the attached image`() {
        val refs = listOf(pl.jclab.refio.api.models.ContextReference.image("screen.png"))

        val notice = ConversationImages.visionNotice(refs, "openai", "gpt-5.4-nano")

        assertTrue(notice != null && notice.contains("gpt-5.4-nano") && notice.contains("cannot read images"), notice)
        assertEquals(null, ConversationImages.visionNotice(refs, "ollama", "some-local-model:7b"), "an unknown model may try, no notice")
        assertEquals(null, ConversationImages.visionNotice(emptyList(), "openai", "gpt-5.4-nano"), "no image, no notice")
    }

    @Test
    fun `the user is told that Infergenic takes no images, whatever the model can do`() {
        val refs = listOf(pl.jclab.refio.api.models.ContextReference.image("screen.png"))

        val notice = ConversationImages.visionNotice(refs, "infergenic", "qwen4:35b-a3b")

        assertTrue(notice != null && notice.contains("Infergenic") && notice.contains("another provider"), notice)
    }

    @Test
    fun `an unknown model may try images`() {
        assertTrue(ConversationImages.visionAllowed("ollama", "some-local-model:7b"))
    }

    @Test
    fun `ollama sends image parts in the message images field`() {
        val message = LLMMessage(
            role = "user",
            content = "Inspect attachment",
            parts = listOf(LLMContentPart.Text("Inspect attachment"), LLMContentPart.Image("image/png", "Zm9v")),
        )

        val rendered = OllamaAdapter(model = "llava:7b").toOllamaMessages(emptyList(), listOf(message)).single()

        assertEquals("Inspect attachment", rendered["content"])
        assertEquals(listOf("Zm9v"), rendered["images"])
    }

    @Test
    fun `a saved pasted image lands in the project images folder`() {
        val path = ConversationImages.save(project, byteArrayOf(1, 2, 3), "image/png")

        assertTrue(path.startsWith(".refio/images/") && path.endsWith(".png"))
        assertTrue(project.resolve(path).toFile().isFile)
    }
}

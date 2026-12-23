package pl.jclab.refio.core.llm.adapters

import io.ktor.client.HttpClient
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.llm.ReasoningEffort
import pl.jclab.refio.core.llm.ModelDefinitions
import pl.jclab.refio.core.llm.ReasoningLevels
import pl.jclab.refio.core.services.ConfigService

open class ZAIAdapter(
    model: String = "glm-4.5",
    configService: ConfigService? = null,
    taskId: String? = null,
    subtaskId: String? = null,
    source: String? = null,
    httpClientOverride: HttpClient? = null
) : GenericOpenAIAdapter(
    model = model,
    providerName = "zai",
    configService = configService,
    taskId = taskId,
    subtaskId = subtaskId,
    source = source,
    requireApiKey = true,
    defaultBaseUrl = configService?.getTyped(ConfigKeys.PROVIDER_ZAI_BASE_URL) ?: ZAIUrls.DEFAULT,
    httpClientOverride = httpClientOverride
) {
    override suspend fun listModels() = super.listModels()

    /**
     * GLM 4.5+ models think by default, so "thinking OFF" has to be sent explicitly as
     * `thinking.type=disabled`; omitting the field leaves reasoning on and lets it eat the
     * whole output budget before any tool call is emitted.
     */
    override fun buildRequestBody(
        requestMessages: List<Map<String, Any>>,
        effectiveMaxTokens: Int,
        temperature: Double,
        streaming: Boolean,
        kwargs: Map<String, Any>,
        requestId: String,
    ): Map<String, Any> = super.buildRequestBody(
        requestMessages, effectiveMaxTokens, temperature, streaming, kwargs, requestId,
    ) + reasoningFields(ReasoningEffort.fromThinkingKwarg(kwargs["thinking"]))

    /**
     * GLM 5.2 and later also take a level and think at their strongest one when none is sent;
     * GLM 5.3 and later cannot stop thinking, so OFF asks them for a low level.
     */
    private fun reasoningFields(effort: ReasoningEffort): Map<String, Any> {
        val definition = ModelDefinitions.getDefinition("zai", model)
        val levels = definition?.reasoningLevels
        if (levels == null && (definition != null || !effort.isOn)) return thinkingType(effort.isOn)
        val level = ReasoningLevels.resolve(effort, levels)
        if (level == ReasoningLevels.NONE) return thinkingType(on = false)
        return thinkingType(on = true) + ("reasoning_effort" to level)
    }

    private fun thinkingType(on: Boolean): Map<String, Any> =
        mapOf("thinking" to mapOf("type" to if (on) "enabled" else "disabled"))
}

package pl.jclab.refio.core.services

import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.llm.getModelConfigFromCache
import pl.jclab.refio.core.llm.getProviderModelFromCache
import pl.jclab.refio.core.llm.providerOfBareModel
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_EMBEDDING_MODEL
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_EMBEDDING_PROVIDER
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_MODEL
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_PROVIDER
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_WEAK_MODEL
import pl.jclab.refio.core.services.ConfigService.Companion.FALLBACK_WEAK_PROVIDER
import pl.jclab.refio.core.services.ConfigService.Companion.INHERIT_MODEL_VALUE
import pl.jclab.refio.core.utils.GsonInstance.gson

/**
 * Model-selection logic extracted from [ConfigService].
 *
 * Owns:
 * - Logical-slot resolution (`getModel`, `getDefaultModel`, `getStrongModel`, `getWeakModel`, `getEmbeddingModel`).
 * - Slot writers (`setDefaultModel`, `setDefaultModelAllModes`, `setEmbeddingModel`).
 * - Model dropdown visibility (`getModel*Visibility`, `setModel*Visibility`).
 * - The small parsing/inheritance helpers for `provider/model` strings and `inherit` sentinels.
 *
 * Kept in the same package as [ConfigService] so it can use the `internal` access points
 * (`configRepository`, `yamlLoader`, `getConfigWithPrecedence`, `invalidateConfigCache`,
 * `setTyped`) without widening them to the whole module.
 */
internal class ModelSelectionService(private val configService: ConfigService) {
    private val logger = dualLogger("ModelSelectionService")

    fun getModel(
        operation: ModelOperation,
        taskId: String? = null,
        projectId: String? = null
    ): Pair<String, String> {
        if (operation == ModelOperation.DECISION) {
            // The chat-model override must not leak into the decision slot: a chat model cannot
            // answer the decision API.
            return getDefaultModel(operation, taskId, projectId)
        }
        val selectedModel = configService.get(
            key = ConfigKeys.UI_SELECTED_MODEL.key,
            taskId = taskId,
            projectId = projectId
        )

        if (selectedModel != null && selectedModel.isNotBlank() && !selectedModel.equals("auto", ignoreCase = true)) {
            val (providerFromString, modelIdFromString) = parseModelString(selectedModel)
            // Demoted to DEBUG: called 4-5× per turn (per LLM call + per context build) and
            // the result is the same every time the user hasn't switched models. INFO-level
            // floods the log without adding signal.
            logger.debug { "Using user-selected model for $operation: $modelIdFromString (provider=$providerFromString)" }
            return Pair(modelIdFromString, providerFromString)
        }

        return getDefaultModel(operation, taskId, projectId)
    }

    fun getDefaultModel(
        operation: ModelOperation,
        taskId: String? = null,
        projectId: String? = null
    ): Pair<String, String> {
        if (operation == ModelOperation.DECISION) {
            return getDecisionModel(taskId, projectId)
                ?: throw IllegalStateException("DECISION model not configured and has no fallback")
        }
        val key = configKeyForOperation(operation)
        val config = configService.getConfigWithPrecedence(key = key, taskId = taskId, projectId = projectId)
        val label = operation.name.lowercase()

        if (operation == ModelOperation.EMBEDDING) {
            if (config?.value != null) {
                val (provider, model) = parseModelString(config.value)
                logger.debug { "Using embedding model from DB: $model (provider=$provider)" }
                return Pair(model, provider)
            }
            val yamlModel = configService.yamlLoader.getDefaultEmbeddingModel()
            if (yamlModel != null) {
                val (provider, model) = parseModelString(yamlModel)
                logger.debug { "Using embedding model from YAML: $model (provider=$provider)" }
                return Pair(model, provider)
            }
            return fallbackModelForOperation(operation)
        }

        val data = config?.let { parseModelConfig(it.value, label) }
        if (data != null) {
            if (operation != ModelOperation.DEFAULT && isInheritedModelConfig(data)) {
                logger.debug { "Using inherited $label model -> default model" }
                return getDefaultModel(ModelOperation.DEFAULT, taskId, projectId)
            }
            if (data.modelId != null && data.provider != null) {
                logger.debug { "Using $label model from DB: ${data.modelId}" }
                return Pair(data.modelId, data.provider)
            }
        }

        val yamlModel = when (operation) {
            ModelOperation.DEFAULT -> configService.yamlLoader.getDefaultChatModel()
            ModelOperation.PLAN -> configService.yamlLoader.getDefaultPlanModel()
            ModelOperation.CODING -> configService.yamlLoader.getDefaultCodingModel()
            ModelOperation.WEAK -> configService.yamlLoader.getDefaultWeakModel()
            ModelOperation.STRONG -> configService.yamlLoader.getDefaultStrongModel()
            ModelOperation.EMBEDDING, ModelOperation.DECISION -> error("unreachable")
        }
        if (yamlModel != null) {
            val (provider, model) = parseModelString(yamlModel)
            logger.debug { "Using $label model from YAML: $model (provider=$provider)" }
            return Pair(model, provider)
        }

        if (operation == ModelOperation.STRONG) {
            throw IllegalStateException("STRONG model not configured and has no fallback")
        }

        val fallback = fallbackModelForOperation(operation)
        logger.debug { "No config found for $operation, using fallback: ${fallback.first}" }
        return fallback
    }

    fun getStrongModel(
        taskId: String? = null,
        projectId: String? = null
    ): Pair<String, String>? {
        val config = configService.getConfigWithPrecedence(key = ConfigKeys.STRONG_MODEL.key, taskId = taskId, projectId = projectId)
        val data = config?.let { parseModelConfig(it.value, "strong") }
        if (data != null) {
            if (isInheritedModelConfig(data)) {
                logger.debug { "Using inherited strong model -> default model" }
                return getDefaultModel(ModelOperation.DEFAULT, taskId, projectId)
            }
            if (data.modelId != null && data.provider != null) {
                logger.debug { "Using strong model from DB: ${data.modelId}" }
                return Pair(data.modelId, data.provider)
            }
        }

        val yamlModel = configService.yamlLoader.getDefaultStrongModel()
        if (yamlModel != null) {
            val (provider, model) = parseModelString(yamlModel)
            logger.debug { "Using strong model from YAML: $model (provider=$provider)" }
            return Pair(model, provider)
        }

        return null
    }

    /**
     * The decision model for the completion judge, or null when none is configured. `inherit`
     * (what the settings UI stores for "Not configured") also means none: unlike the chat slots,
     * this slot must never fall back to the chat model.
     */
    fun getDecisionModel(
        taskId: String? = null,
        projectId: String? = null
    ): Pair<String, String>? {
        val config = configService.getConfigWithPrecedence(key = ConfigKeys.DECISION_MODEL.key, taskId = taskId, projectId = projectId)
        val raw = config?.value?.trim()
        if (raw != null && raw.isNotEmpty() && !raw.startsWith("{")) {
            // The typed form, e.g. `--config default_model.decision=ollama/nimble:9b`.
            if (raw.equals(INHERIT_MODEL_VALUE, ignoreCase = true)) {
                return null
            }
            val (provider, model) = parseModelString(raw)
            return Pair(model, provider)
        }
        val data = raw?.let { parseModelConfig(it, "decision") }
        if (data != null) {
            if (isInheritedModelConfig(data)) {
                return null
            }
            if (data.modelId != null && data.provider != null) {
                return Pair(data.modelId, data.provider)
            }
        }
        val yamlModel = configService.yamlLoader.getDefaultDecisionModel()?.takeIf { it.isNotBlank() }
            ?: return null
        val (provider, model) = parseModelString(yamlModel)
        return Pair(model, provider)
    }

    @Suppress("UNUSED_PARAMETER")
    fun setDefaultModel(
        operation: ModelOperation,
        modelId: String,
        provider: String,
        taskId: String? = null,
        _userId: String? = null
    ) {
        if (operation != ModelOperation.EMBEDDING) {
            if (isListedOnlyByOthers(modelId, provider)) {
                return
            }
        }

        if (operation == ModelOperation.EMBEDDING) {
            setEmbeddingModel("$provider/$modelId")
            logger.info { "Set embedding model to $provider/$modelId" }
            return
        }

        val key = configKeyForOperation(operation)
        val scope = if (operation != ModelOperation.WEAK && operation != ModelOperation.DECISION && taskId != null) {
            ConfigScope.TASK
        } else {
            ConfigScope.APP
        }
        val effectiveTaskId = if (scope == ConfigScope.TASK) taskId else null
        val description = if (operation == ModelOperation.WEAK) {
            "Cheap model for auxiliary operations"
        } else if (operation == ModelOperation.DECISION) {
            "Decision model for the completion judge"
        } else {
            "Default model for $operation operation"
        }
        configService.configRepository.set(
            key = key,
            value = gson.toJson(ModelConfigData(modelId, provider)),
            scope = scope,
            taskId = effectiveTaskId,
            description = description
        )
        configService.invalidateConfigCache(key)
        logger.info { "Set ${scope.name} config $key = $modelId" }
    }

    /** Two providers can list the same name, so a match elsewhere alone does not make [provider] wrong. */
    private fun isListedOnlyByOthers(modelId: String, provider: String): Boolean {
        val listed = getModelConfigFromCache(modelId) ?: return false
        val onlyByOthers = listed.provider != provider && getProviderModelFromCache(provider, modelId) == null
        if (onlyByOthers) {
            logger.warn { "Model $modelId not saved: $provider does not list it, ${listed.provider} does" }
        }
        return onlyByOthers
    }

    fun setDefaultModelAllModes(
        modelId: String,
        provider: String,
        taskId: String? = null,
        userId: String? = null
    ) {
        if (isListedOnlyByOthers(modelId, provider)) {
            return
        }

        for (operation in listOf(ModelOperation.DEFAULT, ModelOperation.PLAN, ModelOperation.CODING)) {
            setDefaultModel(
                operation = operation,
                modelId = modelId,
                provider = provider,
                taskId = taskId,
                _userId = userId
            )
        }

        logger.info { "Set default model for ALL modes: $modelId (provider=$provider)" }
    }

    fun getModelVisibility(modelId: String): Boolean {
        val config = configService.configRepository.get(ConfigKeys.MODELS_VISIBILITY.key, ConfigScope.APP)
        if (config != null) {
            @Suppress("UNCHECKED_CAST")
            val visibilityMap = gson.fromJson(config.value, Map::class.java) as? Map<String, Boolean>
            return visibilityMap?.get(modelId) ?: true
        }
        return true
    }

    fun setModelVisibility(modelId: String, showInDropdown: Boolean) {
        setModelsVisibility(getModelsVisibility().toMutableMap().apply { put(modelId, showInDropdown) })
        logger.info { "Updated model visibility: $modelId -> $showInDropdown" }
    }

    fun setModelsVisibility(visibilityMap: Map<String, Boolean>) {
        val valueJson = gson.toJson(visibilityMap)
        configService.configRepository.set(
            key = ConfigKeys.MODELS_VISIBILITY.key,
            value = valueJson,
            scope = ConfigScope.APP,
            taskId = null,
            description = "Model visibility settings"
        )

        logger.info { "Updated model visibility for ${visibilityMap.size} models" }
        configService.invalidateConfigCache(ConfigKeys.MODELS_VISIBILITY.key)
    }

    fun getModelsVisibility(): Map<String, Boolean> {
        val config = configService.configRepository.get(ConfigKeys.MODELS_VISIBILITY.key, ConfigScope.APP)
        if (config != null) {
            @Suppress("UNCHECKED_CAST")
            val visibilityMap = gson.fromJson(config.value, Map::class.java) as? Map<String, Boolean>
            if (visibilityMap != null && visibilityMap.isNotEmpty()) {
                return visibilityMap
            }
        }

        val yamlVisibility = configService.yamlLoader.getModelsVisibility()
        if (yamlVisibility != null && yamlVisibility.isNotEmpty()) {
            return yamlVisibility
        }

        return emptyMap()
    }

    fun getWeakModel(): Pair<String, String> = getDefaultModel(ModelOperation.WEAK)

    fun getEmbeddingModel(): String {
        val (modelId, provider) = getDefaultModel(ModelOperation.EMBEDDING)
        return "$provider/$modelId"
    }

    fun setEmbeddingModel(model: String) {
        configService.setTyped(ConfigKeys.EMBEDDING_MODEL, model)
    }

    /**
     * Parse model string that might be in format "provider/model" or just "model".
     *
     * Examples:
     * - "ollama/qwen2.5:7b" -> ("ollama", "qwen2.5:7b")
     * - "qwen2.5:7b" -> ("ollama", "qwen2.5:7b") // fallback to ollama
     * - "gpt-4.1-mini" -> ("openai", "gpt-4.1-mini") // fallback to openai
     */
    fun parseModelString(modelString: String): Pair<String, String> {
        if (modelString.contains("/")) {
            val parts = modelString.split("/", limit = 2)
            // Provider is canonicalized to lowercase so the same model isn't split across
            // casings in metrics/logs/filters; the model id keeps its original casing.
            return Pair(parts[0].lowercase(), parts[1])
        }

        return Pair(providerOfBareModel(modelString, FALLBACK_PROVIDER), modelString)
    }

    private fun configKeyForOperation(operation: ModelOperation): String = when (operation) {
        ModelOperation.DEFAULT -> ConfigKeys.DEFAULT_MODEL_CHAT.key
        ModelOperation.PLAN -> ConfigKeys.DEFAULT_MODEL_PLAN.key
        ModelOperation.CODING -> ConfigKeys.DEFAULT_MODEL_AGENT.key
        ModelOperation.WEAK -> ConfigKeys.WEAK_MODEL.key
        ModelOperation.EMBEDDING -> ConfigKeys.EMBEDDING_MODEL.key
        ModelOperation.STRONG -> ConfigKeys.STRONG_MODEL.key
        ModelOperation.DECISION -> ConfigKeys.DECISION_MODEL.key
    }

    /**
     * Model slots are stored as a `{modelId, provider}` document. A value in any other shape
     * (a hand-written config override, a hand-edited row) is reported and treated as absent, so
     * selection falls through to the YAML/fallback chain instead of failing the whole turn.
     */
    private fun parseModelConfig(raw: String, label: String): ModelConfigData? =
        runCatching { gson.fromJson(raw, ModelConfigData::class.java) }
            .onFailure { logger.warn { "Ignoring malformed $label model config '$raw': ${it.message}" } }
            .getOrNull()

    private fun isInheritedModelConfig(data: ModelConfigData): Boolean {
        return data.modelId.equals(INHERIT_MODEL_VALUE, ignoreCase = true) &&
                data.provider.equals(INHERIT_MODEL_VALUE, ignoreCase = true)
    }

    private fun fallbackModelForOperation(operation: ModelOperation): Pair<String, String> = when (operation) {
        ModelOperation.DEFAULT,
        ModelOperation.PLAN,
        ModelOperation.CODING -> Pair(FALLBACK_MODEL, FALLBACK_PROVIDER)
        ModelOperation.WEAK -> Pair(FALLBACK_WEAK_MODEL, FALLBACK_WEAK_PROVIDER)
        ModelOperation.EMBEDDING -> Pair(FALLBACK_EMBEDDING_MODEL, FALLBACK_EMBEDDING_PROVIDER)
        ModelOperation.STRONG -> throw IllegalStateException("STRONG model has no fallback — must be explicitly configured")
        ModelOperation.DECISION -> throw IllegalStateException("DECISION model has no fallback - must be explicitly configured")
    }

    /** JSON storage format for model selection entries in DB. */
    internal data class ModelConfigData(
        val modelId: String? = null,
        val provider: String? = null
    )
}

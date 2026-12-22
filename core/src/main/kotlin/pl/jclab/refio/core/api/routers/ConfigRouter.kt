package pl.jclab.refio.core.api.routers

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import pl.jclab.refio.core.api.*
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ConfigScope
import pl.jclab.refio.core.db.repositories.ConfigRepository
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.LLMMessage
import pl.jclab.refio.core.llm.ModelConfig
import pl.jclab.refio.core.llm.ModelWindow
import pl.jclab.refio.core.llm.ResolvedContextWindow
import pl.jclab.refio.core.llm.clearModelsCache
import pl.jclab.refio.core.llm.clearModelsCacheForProvider
import pl.jclab.refio.core.llm.getAllModels
import pl.jclab.refio.core.llm.getModelsByProvider
import pl.jclab.refio.core.api.ModelOperation
import pl.jclab.refio.core.security.SecureLogger
import pl.jclab.refio.core.services.ConfigService
import pl.jclab.refio.core.services.ModelPreset
import pl.jclab.refio.core.services.ModelVisibilityDefaults
import pl.jclab.refio.core.logging.dualLogger

private val logger = dualLogger("ConfigRouter")

/** The model choice that means "no specific model, use the configured default". */
private const val AUTO_MODEL = "auto"

/** Providers served from the user's own machine, where listing models proves the server is up. */
private val LOCAL_PROVIDERS = setOf("ollama", "lmstudio", "infergenic")

/**
 * Router for configuration operations.
 * Handles model configuration, visibility settings, and orchestration settings.
 *
 * This router is responsible for:
 * - Model selection and configuration
 * - Model visibility management
 * - Orchestration settings
 * - Application-level and task-level configuration
 *
 * @property configService Configuration management service
 * @property llmClient LLM client for provider testing
 * @property configRepository Configuration storage repository
 */
class ConfigRouter(
    private val configService: ConfigService,
    private val llmClient: pl.jclab.refio.core.llm.LLMClient,
    private val configRepository: ConfigRepository
) : Router {

    override suspend fun initialize() {
        logger.info { "[ConfigRouter] Initialized" }
    }

    override suspend fun shutdown() {
        logger.info { "[ConfigRouter] Shutting down" }
    }

    // ===== Model Configuration =====

    /**
     * Get list of available models.
     *
     * @param provider Optional provider filter (ollama, openai, anthropic)
     * @return List of available models with full configuration
     */
    suspend fun getModels(provider: String? = null): GetModelsResponse {
        logger.info { "[ConfigRouter] Getting models: provider=${provider ?: "all"}" }

        val models = if (provider != null) {
            getModelsByProvider(provider, configService)
        } else {
            getAllModels(configService)
        }

        return GetModelsResponse(
            models = models,
            count = models.size
        )
    }

    /**
     * Get list of available models with visibility settings applied.
     *
     * @param provider Optional provider filter (ollama, openai, anthropic)
     * @return List of ModelInfo with visibility settings
     */
    suspend fun getModelsWithVisibility(
        provider: String? = null,
        fetchIfMissing: Boolean = true
    ): List<ModelInfo> {
        logger.info { "[ConfigRouter] Getting models with visibility: provider=${provider ?: "all"}, fetchIfMissing=$fetchIfMissing" }

        val models = if (provider != null) {
            getModelsByProvider(provider, configService)
        } else {
            getAllModels(configService, fetchIfMissing = fetchIfMissing)
        }

        val visibilityMap = configService.getModelsVisibility()
        return models.map { it.toModelInfo(visibilityMap) }
    }

    /**
     * A model the user has shown or hidden keeps that choice; any other model, including one a
     * provider adds later, follows [ModelVisibilityDefaults].
     */
    private fun ModelConfig.toModelInfo(visibilityMap: Map<String, Boolean>): ModelInfo {
        val pricing = ModelPricing(inputPer1MTokens = costPer1mInput, outputPer1MTokens = costPer1mOutput)
        return ModelInfo(
            id = id,
            provider = provider,
            name = name,
            contextSize = maxContext,
            capabilities = capabilities,
            pricing = pricing,
            showInDropdown = visibilityMap[id] ?: ModelVisibilityDefaults.isShownByDefault(provider, id, pricing)
        )
    }

    /** Built-in model presets followed by the ones defined under `models.presets` in config.yaml. */
    fun listModelPresets(): List<ModelPreset> {
        val custom = try {
            configService.getYamlConfig().models?.presets.orEmpty().map { ModelPreset.fromConfig(it) }
        } catch (e: Exception) {
            logger.warn(e) { "Failed to load YAML model presets" }
            emptyList()
        }
        return ModelPreset.PRESETS + custom
    }

    /**
     * Apply a preset: put its models in the model slots and show them in the pickers. A slot whose
     * model is not available falls back to inherit (the default model); such models are reported in
     * [ApplyModelPresetResult.missingModels]. A non-empty [ModelPreset.visibleModels] replaces the
     * visibility of every known model.
     */
    suspend fun applyModelPreset(preset: ModelPreset): ApplyModelPresetResult {
        logger.info { "[ConfigRouter] Applying model preset: ${preset.name}" }
        val allModels = getModelsWithVisibility(fetchIfMissing = false)
        fun find(fullId: String): ModelInfo? {
            val provider = fullId.substringBefore('/', "")
            val modelId = fullId.substringAfter('/')
            if (provider.isEmpty()) return null
            return allModels.find { it.provider.equals(provider, ignoreCase = true) && (it.id == modelId || it.id.equals(fullId, ignoreCase = true)) }
        }

        val missing = mutableListOf<String>()
        val used = mutableSetOf<String>()
        val slots = listOf(
            ModelOperation.DEFAULT to preset.defaultModel,
            ModelOperation.PLAN to preset.planModel,
            ModelOperation.CODING to preset.codingModel,
            ModelOperation.WEAK to preset.weakModel,
            ModelOperation.STRONG to preset.strongModel
        )
        // Every other slot falls back to the default model; without it the preset would only wipe the
        // current setup (e.g. a cloud preset whose provider has no API key yet), so it changes nothing.
        if (find(preset.defaultModel) == null) {
            logger.warn { "Preset ${preset.name} not applied: its default model ${preset.defaultModel} is not available" }
            val notAvailable = slots.map { it.second }.distinct().filter { find(it) == null }
            return ApplyModelPresetResult(preset.name, notAvailable, applied = false)
        }
        for ((operation, fullId) in slots) {
            val match = find(fullId)
            when {
                match != null -> {
                    configService.setDefaultModel(operation, match.id, match.provider, null)
                    used += match.id
                }
                else -> configService.setDefaultModel(
                    operation, ConfigService.INHERIT_MODEL_VALUE, ConfigService.INHERIT_MODEL_VALUE, null
                )
            }
            if (match == null && fullId !in missing) missing += fullId
        }

        if (preset.visibleModels.isNotEmpty()) {
            val visible = preset.visibleModels.mapNotNull { find(it)?.id }.toSet() + used
            updateModelsVisibility(allModels.associate { it.id to (it.id in visible) })
        } else if (used.isNotEmpty()) {
            setModelsShown(used, shown = true)
        }
        return ApplyModelPresetResult(preset.name, missing)
    }

    /** Show or hide the given models, keeping the saved choice for every other model. */
    suspend fun setModelsShown(modelIds: Collection<String>, shown: Boolean) {
        updateModelsVisibility(configService.getModelsVisibility() + modelIds.associateWith { shown })
    }

    /**
     * Get the logical model to use for a request.
     * Centralizes model selection logic - if explicit model is provided, use it; otherwise use default.
     *
     * @param operation Model operation type (DEFAULT, PLAN, CODING, etc.)
     * @param taskId Optional task ID for task-level config
     * @return Model configuration to use
     */
    fun getModel(
        operation: ModelOperation,
        taskId: String? = null
    ): GetDefaultModelResponse {
        logger.info { "[ConfigRouter] Getting model: operation=$operation, taskId=${taskId ?: "none"}" }

        val (modelId, resolvedProvider) = configService.getModel(
            operation = operation,
            taskId = taskId
        )

        return GetDefaultModelResponse(
            operation = operation.name,
            modelId = modelId,
            provider = resolvedProvider
        )
    }

    /**
     * Get default model for given operation.
     *
     * @param operation Model operation type
     * @param taskId Optional task ID for task-level override
     * @return Default model configuration
     */
    fun getDefaultModel(operation: ModelOperation, taskId: String? = null): GetDefaultModelResponse {
        logger.info { "[ConfigRouter] Getting default model: operation=$operation, taskId=${taskId ?: "none"}" }

        val (modelId, provider) = configService.getDefaultModel(operation, taskId)

        return GetDefaultModelResponse(
            operation = operation.name,
            modelId = modelId,
            provider = provider
        )
    }

    /**
     * Set default model for given operation.
     *
     * @param request Request with operation, model ID, and provider
     * @param taskId Optional task ID for task-level config
     * @return Confirmation response
     */
    fun setDefaultModel(request: SetDefaultModelRequest, taskId: String? = null): SetDefaultModelResponse {
        logger.info {
            "[ConfigRouter] Setting default model: operation=${request.operation}, modelId=${request.modelId}, " +
                    "provider=${request.provider}, taskId=${taskId ?: "none"}"
        }

        configService.setDefaultModel(
            operation = request.operation,
            modelId = request.modelId,
            provider = request.provider,
            taskId = taskId
        )

        return SetDefaultModelResponse(
            operation = request.operation.name,
            modelId = request.modelId,
            provider = request.provider,
            scope = if (taskId != null) "task" else "app"
        )
    }

    /**
     * Set default model for ALL operations in one request.
     *
     * @param request Request with model ID and provider
     * @param taskId Optional task ID for task-level config
     * @return Confirmation response
     */
    fun setDefaultModelAllModes(
        request: SetDefaultModelAllModesRequest,
        taskId: String? = null
    ): SetDefaultModelAllModesResponse {
        logger.info {
            "[ConfigRouter] Setting default model for ALL modes: modelId=${request.modelId}, " +
                    "provider=${request.provider}, taskId=${taskId ?: "none"}"
        }

        configService.setDefaultModelAllModes(
            modelId = request.modelId,
            provider = request.provider,
            taskId = taskId
        )

        return SetDefaultModelAllModesResponse(
            modelId = request.modelId,
            provider = request.provider,
            scope = if (taskId != null) "task" else "app",
            modes = listOf(
                ModelOperation.DEFAULT.name,
                ModelOperation.PLAN.name,
                ModelOperation.CODING.name
            )
        )
    }

    /**
     * The context window a UI shows for [taskId], with the step that produced the number.
     *
     * Same resolution as the plugin's status bar: the DEFAULT slot model (a user-selected model
     * wins over the configured default), then [ModelWindow]. [model] ("provider/model") stands in
     * for that lookup when the UI holds a model choice that config does not have yet; blank or
     * "auto" is ignored. Errors are not swallowed: the caller decides what to show instead.
     */
    fun resolveContextWindow(taskId: String?, model: String? = null): ResolvedContextWindow {
        val modelOverride = model?.takeIf { it.isNotBlank() && !it.equals(AUTO_MODEL, ignoreCase = true) }
        val (modelId, provider) = if (modelOverride != null) {
            val (parsedProvider, parsedModel) = configService.parseModelString(modelOverride)
            parsedModel to parsedProvider
        } else {
            configService.getModel(ModelOperation.DEFAULT, taskId)
        }
        return ModelWindow.resolveWithSource(provider, modelId, configService, taskId)
    }

    // ===== Provider Management =====

    /**
     * Test connection to LLM provider.
     *
     * @param provider Provider name (ollama, anthropic, openai, openrouter)
     * @param config Provider configuration (api_key, base_url, etc.)
     * @return Test result with success status and details
     */
    suspend fun testProviderConnection(provider: String, config: Map<String, String>): TestConnectionResult {
        logger.info { "[ConfigRouter] Testing connection to provider: $provider config=${SecureLogger.redactMap(config)}" }

        val startTime = System.currentTimeMillis()

        try {
            return withTimeout(30_000L) {
                val apiKey = config["api_key"]
                val baseUrl = config["base_url"]
                var resolvedBaseUrl = baseUrl
                if (provider.equals("lmstudio", ignoreCase = true) && resolvedBaseUrl.isNullOrEmpty()) {
                    resolvedBaseUrl = "http://localhost:1234/v1"
                }
                if (provider.equals("generic_openai", ignoreCase = true) && resolvedBaseUrl.isNullOrEmpty()) {
                    resolvedBaseUrl = configService.getTyped(ConfigKeys.PROVIDER_CUSTOM_OPENAI_BASE_URL)
                }
                if (provider.equals("zai", ignoreCase = true)) {
                    resolvedBaseUrl = pl.jclab.refio.core.llm.adapters.ZAIUrls.normalize(resolvedBaseUrl)
                }

                when (provider.lowercase()) {
                    "ollama" -> {
                        if (resolvedBaseUrl.isNullOrEmpty()) {
                            return@withTimeout TestConnectionResult(
                                success = false,
                                latencyMs = 0,
                                message = "Base URL is required for Ollama",
                                details = null
                            )
                        }
                    }
                    "anthropic", "openai", "openrouter", "gemini", "zai" -> {
                        if (apiKey.isNullOrEmpty()) {
                            return@withTimeout TestConnectionResult(
                                success = false,
                                latencyMs = 0,
                                message = "API key is required for $provider",
                                details = null
                            )
                        }
                    }
                    "lmstudio" -> {
                        resolvedBaseUrl = resolvedBaseUrl ?: "http://localhost:1234/v1"
                    }
                    "generic_openai" -> {
                        if (resolvedBaseUrl.isNullOrEmpty()) {
                            return@withTimeout TestConnectionResult(
                                success = false,
                                latencyMs = 0,
                                message = "Base URL is required for $provider",
                                details = null
                            )
                        }
                    }
                }

                val tempConfigKey = when (provider.lowercase()) {
                    "ollama" -> ConfigKeys.PROVIDER_OLLAMA_ENDPOINT.key to (baseUrl ?: "")
                    "anthropic" -> ConfigKeys.PROVIDER_ANTHROPIC_API_KEY.key to (apiKey ?: "")
                    "openai" -> ConfigKeys.PROVIDER_OPENAI_API_KEY.key to (apiKey ?: "")
                    "openrouter" -> ConfigKeys.PROVIDER_OPENROUTER_API_KEY.key to (apiKey ?: "")
                    "gemini" -> ConfigKeys.PROVIDER_GEMINI_API_KEY.key to (apiKey ?: "")
                    "lmstudio" -> ConfigKeys.PROVIDER_LM_STUDIO_API_KEY.key to (apiKey ?: "")
                    // An empty address keeps the daemon's own discovery (INFERGENIC_ADDR, daemon.addr).
                    "infergenic" -> ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT.key to (baseUrl ?: "")
                    "generic_openai" -> ConfigKeys.PROVIDER_CUSTOM_OPENAI_API_KEY.key to (apiKey ?: "")
                    "zai" -> ConfigKeys.PROVIDER_ZAI_API_KEY.key to (apiKey ?: "")
                    else -> null
                }

                when (provider.lowercase()) {
                    "generic_openai" -> {
                        resolvedBaseUrl?.let { configService.set(ConfigKeys.PROVIDER_CUSTOM_OPENAI_BASE_URL.key, it, ConfigScope.APP) }
                        config["model"]?.takeIf { it.isNotBlank() }?.let {
                            configService.set(ConfigKeys.PROVIDER_CUSTOM_OPENAI_MODEL.key, it, ConfigScope.APP)
                        }
                    }
                    "zai" -> {
                        resolvedBaseUrl?.let { configService.set(ConfigKeys.PROVIDER_ZAI_BASE_URL.key, it, ConfigScope.APP) }
                    }
                }

                val originalValue = tempConfigKey?.let { (key, value) ->
                    val original = configService.get(key, ConfigScope.APP)
                    if (value.isNotEmpty()) {
                        configService.set(key, value, ConfigScope.APP)
                        logger.debug { "Temporarily saved $key for testing" }
                    }
                    original
                }

                if (apiKey != null) {
                    when (provider.lowercase()) {
                        "anthropic" -> System.setProperty("ANTHROPIC_API_KEY", apiKey)
                        "openai" -> System.setProperty("OPENAI_API_KEY", apiKey)
                        "openrouter" -> System.setProperty("OPENROUTER_API_KEY", apiKey)
                        "lmstudio" -> System.setProperty("LM_STUDIO_API_KEY", apiKey)
                        "generic_openai" -> System.setProperty("CUSTOM_OPENAI_API_KEY", apiKey)
                        "zai" -> System.setProperty("ZAI_API_KEY", apiKey)
                    }
                }

                when (provider.lowercase()) {
                    "ollama" -> resolvedBaseUrl?.let { System.setProperty("OLLAMA_BASE_URL", it) }
                    "lmstudio" -> resolvedBaseUrl?.let { System.setProperty("LM_STUDIO_BASE_URL", it) }
                    "generic_openai" -> resolvedBaseUrl?.let { System.setProperty("CUSTOM_OPENAI_BASE_URL", it) }
                    "zai" -> resolvedBaseUrl?.let { System.setProperty("ZAI_BASE_URL", pl.jclab.refio.core.llm.adapters.ZAIUrls.normalize(it)) }
                }

                try {
                    clearModelsCache()
                    logger.debug { "ModelRegistry cache cleared for connection test" }

                    val models = getModelsByProvider(provider, configService)

                    if (models.isEmpty()) {
                        return@withTimeout TestConnectionResult(
                            success = false,
                            latencyMs = 0,
                            message = "No models available for provider: $provider. Please check your API key.",
                            details = null
                        )
                    }

                    val chatModels = models.filter {
                        "chat" in it.capabilities || "CHAT_COMPLETION" in it.capabilities || "TEXT_COMPLETION" in it.capabilities
                    }.filter { !it.id.contains("codex") }

                    if (chatModels.isEmpty()) {
                        return@withTimeout TestConnectionResult(
                            success = false,
                            latencyMs = 0,
                            message = "No chat-capable models available for provider: $provider (found ${models.size} models total)",
                            details = mapOf("total_models" to models.size)
                        )
                    }

                    val latency = (System.currentTimeMillis() - startTime).toInt()

                    // A local server that answered the model list is reachable. A chat probe would
                    // load the first listed model into GPU memory, and a cold load of a large model
                    // can alone outlast the 30 s budget and report a running server as unreachable.
                    if (provider.lowercase() in LOCAL_PROVIDERS) {
                        logger.info { "Connection test successful for $provider (model list): latency=${latency}ms, models=${models.size}" }
                        return@withTimeout TestConnectionResult(
                            success = true,
                            latencyMs = latency,
                            message = "Connected successfully",
                            details = mapOf("models_available" to models.map { it.id })
                        )
                    }

                    val testModel = chatModels.first().id
                    val probeResult = runCatching {
                        llmClient.complete(
                            provider = provider.lowercase(),
                            model = testModel,
                            messages = listOf(LLMMessage(role = "user", content = "test")),
                            maxTokens = 10,
                            temperature = 0.0,
                            source = "TestConnection"
                        )
                    }

                    probeResult.exceptionOrNull()?.let { error ->
                        if (error is RefioError.LLMRateLimit) {
                            logger.warn {
                                "Connection test for $provider hit rate limit after successful model fetch; treating provider as configured"
                            }
                            return@withTimeout buildRateLimitedConnectionResult(provider, models, testModel, latency)
                        }
                        throw error
                    }

                    val response = probeResult.getOrThrow()

                    logger.info { "Connection test successful for $provider: latency=${latency}ms, models=${models.size}" }

                    TestConnectionResult(
                        success = true,
                        latencyMs = latency,
                        message = "Connected successfully",
                        details = mapOf(
                            "models_available" to models.map { it.id },
                            "test_model" to testModel,
                            "response_tokens" to response.usage.outputTokens
                        )
                    )
                } finally {
                    tempConfigKey?.let { (key, _) ->
                        if (originalValue != null) {
                            configService.set(key, originalValue, ConfigScope.APP)
                            logger.debug { "Restored original value for $key after test" }
                        } else {
                            logger.debug { "Temp value for $key will be overwritten by UI auto-save" }
                        }
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            val latency = (System.currentTimeMillis() - startTime).toInt()
            logger.error { "Connection test timed out for $provider after 30 seconds" }

            return TestConnectionResult(
                success = false,
                latencyMs = latency,
                message = "Connection test timed out after 30 seconds. Provider may be unreachable.",
                details = mapOf("error_type" to "Timeout")
            )
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - startTime).toInt()
            logger.error(e) { "Connection test failed for $provider" }

            return TestConnectionResult(
                success = false,
                latencyMs = latency,
                message = e.message ?: "Unknown error",
                details = mapOf("error_type" to (e::class.simpleName ?: "Unknown"))
            )
        }
    }

    @Suppress("UNUSED_PARAMETER")
    internal fun buildRateLimitedConnectionResult(
        provider: String,
        models: List<ModelConfig>,
        testModel: String,
        latency: Int
    ): TestConnectionResult {
        return TestConnectionResult(
            success = true,
            latencyMs = latency,
            message = "Connected successfully, but the probe request was rate limited",
            details = mapOf(
                "models_available" to models.map { it.id },
                "test_model" to testModel,
                "warning" to "rate_limited"
            )
        )
    }

    /**
     * Refresh list of available models for a provider.
     *
     * @param provider Provider name (ollama, anthropic, openai, openrouter)
     * @return List of available models with details
     */
    suspend fun refreshProviderModels(provider: String): List<ModelInfo> {
        logger.info { "[ConfigRouter] Refreshing models for provider: $provider" }

        try {
            // Force fresh fetch for this provider only: its metadata (e.g. Ollama
            // maxContext) depends on current provider config. Do not evict other
            // providers — the UI reads them via cache-only afterwards.
            clearModelsCacheForProvider(provider)

            logger.info { "Fetching models dynamically for $provider" }
            val models = getModelsByProvider(provider, configService)

            val visibilityMap = configService.getModelsVisibility()
            return models.filter { "EMBEDDINGS" !in it.capabilities }.map { it.toModelInfo(visibilityMap) }
        } catch (e: Exception) {
            logger.error(e) { "Failed to refresh models for $provider" }
            throw e
        }
    }

    /**
     * Refresh list of available models for all providers.
     *
     * @return List of available models with details from all providers
     */
    suspend fun refreshAllModels(): List<ModelInfo> {
        logger.info { "[ConfigRouter] Refreshing models for all providers" }

        val allProviders = listOf("ollama", "anthropic", "openai", "openrouter", "gemini", "lmstudio", "generic_openai", "zai", "infergenic")
        val allModels = mutableListOf<ModelInfo>()

        for (provider in allProviders) {
            try {
                val models = refreshProviderModels(provider)
                allModels.addAll(models)
                logger.info { "Refreshed ${models.size} models from $provider" }
            } catch (e: Exception) {
                logger.warn(e) { "Failed to refresh models from $provider (skipping)" }
            }
        }

        logger.info { "Total models refreshed: ${allModels.size}" }
        return allModels
    }

    /**
     * Update model visibility (show in dropdown).
     *
     * @param modelId Model ID to update
     * @param showInDropdown Whether to show model in dropdown
     */
    suspend fun updateModelVisibility(modelId: String, showInDropdown: Boolean) {
        logger.info { "[ConfigRouter] Updating model visibility: $modelId -> $showInDropdown" }

        try {
            configService.setModelVisibility(modelId, showInDropdown)
            logger.info { "Model visibility updated and persisted: $modelId -> $showInDropdown" }
        } catch (e: Exception) {
            logger.error(e) { "Failed to update model visibility: $modelId" }
            throw e
        }
    }

    /**
     * Update visibility for all models in one operation.
     *
     * @param visibilityMap Map of modelId to showInDropdown setting
     */
    suspend fun updateModelsVisibility(visibilityMap: Map<String, Boolean>) {
        logger.info { "[ConfigRouter] Updating visibility for ${visibilityMap.size} models" }

        try {
            configService.setModelsVisibility(visibilityMap)
            logger.info { "Model visibility updated and persisted (batch)" }
        } catch (e: Exception) {
            logger.error(e) { "Failed to update model visibility (batch)" }
            throw e
        }
    }

    // ===== Configuration Management =====

    /**
     * Initialize provider keys on application startup.
     * Syncs all provider API keys from database to System properties.
     */
    fun initializeProviderKeys() {
        logger.info { "[ConfigRouter] Initializing provider keys on startup" }
        syncProviderKeysToSystemProperties()
        clearModelsCache()
    }

    /**
     * Update configuration setting.
     *
     * @param section Configuration section (e.g., "general", "providers", "models")
     * @param scope Scope of configuration ("app", "task", "project")
     * @param taskId Optional task ID for task-scoped config
     * @param settings Map of setting key-value pairs to update
     * @return Update confirmation response
     */
    fun updateConfig(
        section: String,
        scope: String,
        taskId: String?,
        settings: Map<String, Any>
    ): UpdateConfigResponse {
        logger.info {
            "[ConfigRouter] Updating config: section=$section, scope=$scope, taskId=$taskId, settings=${SecureLogger.redactMap(settings)}"
        }

        // Convert scope string to ConfigScope enum
        val configScope = when (scope.lowercase()) {
            "app" -> ConfigScope.APP
            "task" -> ConfigScope.TASK
            else -> {
                logger.warn { "Unknown scope: $scope, defaulting to APP" }
                ConfigScope.APP
            }
        }

        // Save each setting to database
        settings.forEach { (key, value) ->
            val fullKey = "$section.$key"
            val valueStr = value.toString()

            configRepository.set(
                key = fullKey,
                value = valueStr,
                scope = configScope,
                taskId = if (configScope == ConfigScope.TASK) taskId else null,
                description = "Setting for $section"
            )

            // Invalidate ConfigResolver cache — writing via configRepository bypasses it,
            // which would otherwise keep serving the stale value (e.g. Ollama context size
            // staying 32768 after the user bumped it to 65536).
            configService.invalidateConfigCache(fullKey)

            logger.info { "Config updated: $fullKey = $value" }
        }

        // If provider settings were updated, sync to System properties and clear cache
        if (section == "providers" && configScope == ConfigScope.APP) {
            logger.info { "Provider settings updated, syncing to System properties" }
            syncProviderKeysToSystemProperties()

            // Clear ModelRegistry cache to force fresh fetch with new API keys
            clearModelsCache()
            logger.info { "ModelRegistry cache cleared after provider settings update" }
        }

        return UpdateConfigResponse(
            section = section,
            scope = scope,
            updatedKeys = settings.keys.toList(),
            success = true
        )
    }

    /**
     * Get configuration settings for a section.
     *
     * @param section Configuration section (e.g., "general", "providers", "models")
     * @param scope Scope of configuration ("app", "task", "project")
     * @param taskId Optional task ID for task-scoped config
     * @return Configuration response with settings map
     */
    fun getConfig(
        section: String,
        scope: String,
        taskId: String? = null
    ): GetConfigResponse {
        logger.info { "[ConfigRouter] Getting config: section=$section, scope=$scope, taskId=$taskId" }

        // Convert scope string to ConfigScope enum
        val configScope = when (scope.lowercase()) {
            "app" -> ConfigScope.APP
            "task" -> ConfigScope.TASK
            else -> {
                logger.warn { "Unknown scope: $scope, defaulting to APP" }
                ConfigScope.APP
            }
        }

        // Get all configs for this section and scope
        val configList = configRepository.findByScope(
            scope = configScope,
            taskId = if (configScope == ConfigScope.TASK) taskId else null
        )

        // Filter by section prefix and build settings map
        val sectionPrefix = "$section."
        val settings = configList
            .filter { it.key.startsWith(sectionPrefix) }
            .associate { config ->
                // Remove section prefix from key
                val shortKey = config.key.removePrefix(sectionPrefix)
                shortKey to config.value
            }

        logger.info { "Found ${settings.size} settings for section=$section, scope=$scope" }

        return GetConfigResponse(
            section = section,
            scope = scope,
            settings = settings
        )
    }

    /**
     * Get configuration for a section (delegates to version with optional taskId).
     *
     * @param section Configuration section (e.g., "general", "providers", "models")
     * @param scope Scope of configuration ("app", "task", "project")
     * @return Configuration settings for the section
     */
    fun getConfig(section: String, scope: String): GetConfigResponse {
        return getConfig(section, scope, null)
    }

    /**
     * Values the engine uses for the section's typed keys that have no APP database row: the YAML
     * value when a config file sets one, otherwise the key's built-in default. Keys are returned
     * without the section prefix, like [getConfig]. A screen that shows only stored rows would
     * otherwise draw such a flag as off while the engine reads it as on.
     */
    fun getUnstoredValues(section: String): Map<String, UnstoredConfigValue> {
        val prefix = "$section."
        val stored = configRepository.findByScope(scope = ConfigScope.APP, taskId = null).map { it.key }.toSet()
        return ConfigKeys.allKeys()
            .filter { it.key.startsWith(prefix) && it.key !in stored }
            .associate { it.key.removePrefix(prefix) to unstoredValue(it) }
    }

    private fun <T> unstoredValue(key: pl.jclab.refio.core.config.ConfigKey<T>): UnstoredConfigValue {
        val fromYaml = key.yamlAccessor?.invoke(configService.yamlLoader)?.let { key.parser(it.toString()) }
        return if (fromYaml != null) UnstoredConfigValue(key.serializer(fromYaml), fromYaml = true)
        else UnstoredConfigValue(key.serializer(key.default), fromYaml = false)
    }

    /**
     * Reset all settings to defaults.
     *
     * Resets all configuration settings across all sections to their default values.
     *
     * @return Reset confirmation response
     */
    fun resetAllSettingsToDefaults(): ResetConfigResponse {
        logger.info { "[ConfigRouter] Resetting all settings to defaults" }

        val affectedSections = listOf(
            "general", "providers", "models", "prompts",
            "tools", "index", "docs", "limits", "advanced"
        )

        // Delete all APP-scope config entries (user overrides via Settings UI)
        val deletedApp = configRepository.deleteByScope(pl.jclab.refio.core.db.ConfigScope.APP)
        // Delete all PROJECT-scope config entries
        val deletedProject = configRepository.deleteByScope(pl.jclab.refio.core.db.ConfigScope.PROJECT)

        logger.info { "Reset completed: deleted $deletedApp APP + $deletedProject PROJECT config entries" }

        // Re-initialize defaults from code
        configService.initializeDefaults()

        return ResetConfigResponse(
            success = true,
            message = "All settings reset to defaults (removed ${deletedApp + deletedProject} overrides)",
            affectedSections = affectedSections
        )
    }

    // ===== Helper Functions =====

    /**
     * Sync provider API keys from database to System properties.
     * This ensures that LLM adapters can access the API keys via System.getProperty().
     */
    private fun syncProviderKeysToSystemProperties() {
        try {
            logger.info { "Syncing provider API keys to System properties" }

            // Get all provider settings from database
            val providerConfigs = configRepository.search("${ConfigService.KEY_PREFIX_PROVIDERS}%", ConfigScope.APP)

            providerConfigs.forEach { config ->
                // config.key format: "providers.anthropic.anthropic_api_key"
                // Extract: provider name and setting type
                val keyParts = config.key.removePrefix("providers.").split(".")
                if (keyParts.size != 2) {
                    logger.debug { "Skipping invalid provider key: ${config.key}" }
                    return@forEach
                }

                val providerName = keyParts[0].lowercase() // "anthropic", "openai", etc.
                val settingType = keyParts[1] // "anthropic_api_key", "ollama_endpoint", etc.

                // Map to System property names
                when {
                    providerName == "anthropic" && settingType == "anthropic_api_key" -> {
                        System.setProperty("ANTHROPIC_API_KEY", config.value)
                        logger.debug { "Set ANTHROPIC_API_KEY from database" }
                    }

                    providerName == "openai" && settingType == "openai_api_key" -> {
                        System.setProperty("OPENAI_API_KEY", config.value)
                        logger.debug { "Set OPENAI_API_KEY from database" }
                    }

                    providerName == "openrouter" && settingType == "openrouter_api_key" -> {
                        System.setProperty("OPENROUTER_API_KEY", config.value)
                        logger.debug { "Set OPENROUTER_API_KEY from database" }
                    }

                    providerName == "ollama" && settingType == "ollama_endpoint" -> {
                        System.setProperty("OLLAMA_BASE_URL", config.value)
                        logger.debug { "Set OLLAMA_BASE_URL from database" }
                    }

                    providerName == "gemini" && settingType == "gemini_api_key" -> {
                        System.setProperty("GEMINI_API_KEY", config.value)
                        logger.debug { "Set GEMINI_API_KEY from database" }
                    }

                    providerName == "lmstudio" && settingType == "lmstudio_api_key" -> {
                        System.setProperty("LM_STUDIO_API_KEY", config.value)
                        logger.debug { "Set LM_STUDIO_API_KEY from database" }
                    }

                    providerName == "lmstudio" && settingType == "lmstudio_base_url" -> {
                        System.setProperty("LM_STUDIO_BASE_URL", config.value)
                        logger.debug { "Set LM_STUDIO_BASE_URL from database" }
                    }

                    providerName == "generic_openai" && settingType == "generic_openai_api_key" -> {
                        System.setProperty("CUSTOM_OPENAI_API_KEY", config.value)
                        logger.debug { "Set CUSTOM_OPENAI_API_KEY from database" }
                    }

                    providerName == "generic_openai" && settingType == "generic_openai_base_url" -> {
                        System.setProperty("CUSTOM_OPENAI_BASE_URL", config.value)
                        logger.debug { "Set CUSTOM_OPENAI_BASE_URL from database" }
                    }

                    providerName == "zai" && settingType == "zai_api_key" -> {
                        System.setProperty("ZAI_API_KEY", config.value)
                        logger.debug { "Set ZAI_API_KEY from database" }
                    }

                    providerName == "zai" && settingType == "zai_base_url" -> {
                        System.setProperty("ZAI_BASE_URL", pl.jclab.refio.core.llm.adapters.ZAIUrls.normalize(config.value))
                        logger.debug { "Set ZAI_BASE_URL from database" }
                    }

                    else -> {
                        logger.debug { "Unknown provider setting: ${config.key}" }
                    }
                }
            }

            logger.info { "Provider API keys synced to System properties successfully" }
        } catch (e: Exception) {
            logger.error(e) { "Failed to sync provider keys to System properties: ${e.message}" }
        }
    }
}

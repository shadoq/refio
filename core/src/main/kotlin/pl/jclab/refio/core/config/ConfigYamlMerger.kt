package pl.jclab.refio.core.config

/**
 * Merges two [ConfigYaml] snapshots (user + project) using section-aware rules:
 * scalars use override-wins; visibility maps concatenate; a project hook list replaces the user's
 * list for the same event;
 * MCP servers dedupe by `id`.
 *
 * Lives outside [ConfigYaml] so the data class isn't burdened by 150 LOC of
 * per-section null-coalescing code. Pure function; no hidden state.
 */
internal object ConfigYamlMerger {

    /** Merge two configs — values from [override] take precedence over [base]. */
    fun merge(base: ConfigYaml?, override: ConfigYaml?): ConfigYaml {
        if (base == null) return override ?: ConfigYaml()
        if (override == null) return base

        return ConfigYaml(
            general = mergeGeneral(base.general, override.general),
            providers = mergeProviders(base.providers, override.providers),
            models = mergeModels(base.models, override.models),
            limits = mergeLimits(base.limits, override.limits),
            advanced = mergeAdvanced(base.advanced, override.advanced),
            tools = mergeTools(base.tools, override.tools),
            rag = mergeRag(base.rag, override.rag),
            ui = mergeUi(base.ui, override.ui),
            prompts = mergePrompts(base.prompts, override.prompts),
            mcp = mergeMcp(base.mcp, override.mcp),
            hooks = mergeHooks(base.hooks, override.hooks),
            verify = mergeVerify(base.verify, override.verify),
        )
    }

    private fun mergeVerify(base: VerifyConfig?, override: VerifyConfig?): VerifyConfig? {
        if (base == null) return override
        if (override == null) return base
        return VerifyConfig(
            enabled = override.enabled ?: base.enabled,
            command = override.command ?: base.command,
            maxRepairRounds = override.maxRepairRounds ?: base.maxRepairRounds,
        )
    }

    private fun mergeGeneral(base: GeneralConfig?, override: GeneralConfig?): GeneralConfig? {
        if (base == null) return override
        if (override == null) return base
        return GeneralConfig(
            formatMarkdown = override.formatMarkdown ?: base.formatMarkdown,
            streamingEnabled = override.streamingEnabled ?: base.streamingEnabled,
            advancedView = override.advancedView ?: base.advancedView,
            reviewChanges = override.reviewChanges ?: base.reviewChanges,
            thinkingEnabled = override.thinkingEnabled ?: base.thinkingEnabled,
            reasoningEffort = override.reasoningEffort ?: base.reasoningEffort,
            noEgressEnabled = override.noEgressEnabled ?: base.noEgressEnabled,
            executionMode = override.executionMode ?: base.executionMode,
            nativeToolsMode = override.nativeToolsMode ?: base.nativeToolsMode,
        )
    }

    private fun mergeProviders(base: ProvidersConfig?, override: ProvidersConfig?): ProvidersConfig? {
        if (base == null) return override
        if (override == null) return base
        return ProvidersConfig(
            ollama = field(base.ollama, override.ollama) { b, o ->
                OllamaConfig(o.endpoint ?: b.endpoint, o.contextSize ?: b.contextSize, o.keepAlive ?: b.keepAlive)
            },
            anthropic = field(base.anthropic, override.anthropic) { b, o -> AnthropicConfig(o.apiKey ?: b.apiKey) },
            openai = field(base.openai, override.openai) { b, o -> OpenAIConfig(o.apiKey ?: b.apiKey) },
            openrouter = field(base.openrouter, override.openrouter) { b, o -> OpenRouterConfig(o.apiKey ?: b.apiKey) },
            gemini = field(base.gemini, override.gemini) { b, o -> GeminiConfig(o.apiKey ?: b.apiKey) },
            lmstudio = field(base.lmstudio, override.lmstudio) { b, o ->
                LMStudioConfig(o.apiKey ?: b.apiKey, o.baseUrl ?: b.baseUrl, o.contextSize ?: b.contextSize)
            },
            infergenic = field(base.infergenic, override.infergenic) { b, o ->
                InfergenicConfig(o.endpoint ?: b.endpoint, o.apiKey ?: b.apiKey, o.contextSize ?: b.contextSize, o.api ?: b.api)
            },
            genericOpenai = field(base.genericOpenai, override.genericOpenai) { b, o ->
                GenericOpenAIConfig(
                    o.apiKey ?: b.apiKey, o.baseUrl ?: b.baseUrl, o.model ?: b.model,
                    o.contextSize ?: b.contextSize, o.rawRequest ?: b.rawRequest,
                )
            },
            zai = field(base.zai, override.zai) { b, o -> ZAIConfig(o.apiKey ?: b.apiKey, o.baseUrl ?: b.baseUrl) },
            embeddings = field(base.embeddings, override.embeddings) { b, o ->
                EmbeddingsProviderConfig(o.baseUrl ?: b.baseUrl, o.apiKey ?: b.apiKey)
            },
        )
    }

    /**
     * Provider sections merge field by field: a project section that only sets a model name must not
     * wipe the address or key the user set for that provider (the project's own address and key are
     * dropped before the merge, see ProjectConfigGate).
     */
    private inline fun <T : Any> field(base: T?, override: T?, merge: (T, T) -> T): T? = when {
        base == null -> override
        override == null -> base
        else -> merge(base, override)
    }

    private fun mergeModels(base: ModelsConfig?, override: ModelsConfig?): ModelsConfig? {
        if (base == null) return override
        if (override == null) return base
        return ModelsConfig(
            default = override.default ?: base.default,
            defaults = override.defaults ?: base.defaults,
            visibility = mergeVisibility(base.visibility, override.visibility),
            presets = override.presets ?: base.presets,
        )
    }

    private fun mergeVisibility(base: Map<String, Boolean>?, override: Map<String, Boolean>?): Map<String, Boolean>? {
        if (base == null) return override
        if (override == null) return base
        return base + override
    }

    private fun mergeLimits(base: LimitsConfig?, override: LimitsConfig?): LimitsConfig? {
        if (base == null) return override
        if (override == null) return base
        return LimitsConfig(
            apiCallTimeout = override.apiCallTimeout ?: base.apiCallTimeout,
            toolExecutionTimeout = override.toolExecutionTimeout ?: base.toolExecutionTimeout,
            streamingReadTimeout = override.streamingReadTimeout ?: base.streamingReadTimeout,
            streamingRequestTimeout = override.streamingRequestTimeout ?: base.streamingRequestTimeout,
            maxContextSize = override.maxContextSize ?: base.maxContextSize,
            maxOutputSize = override.maxOutputSize ?: base.maxOutputSize,
            maxFileSize = override.maxFileSize ?: base.maxFileSize,
        )
    }

    private fun mergeAdvanced(base: AdvancedConfig?, override: AdvancedConfig?): AdvancedConfig? {
        if (base == null) return override
        if (override == null) return base
        return AdvancedConfig(
            readOnlyMode = override.readOnlyMode ?: base.readOnlyMode,
            autoOptimizePercentage = override.autoOptimizePercentage ?: base.autoOptimizePercentage,
        )
    }

    private fun mergeRag(base: RagConfig?, override: RagConfig?): RagConfig? {
        if (base == null) return override
        if (override == null) return base
        return RagConfig(
            enabled = override.enabled ?: base.enabled,
            indexOnStartup = override.indexOnStartup ?: base.indexOnStartup,
            autoIndexOnContextBuild = override.autoIndexOnContextBuild ?: base.autoIndexOnContextBuild,
            maxFileSizeMB = override.maxFileSizeMB ?: base.maxFileSizeMB,
            maxChunksPerFile = override.maxChunksPerFile ?: base.maxChunksPerFile,
            indexBatchSize = override.indexBatchSize ?: base.indexBatchSize,
            embeddingsBatchSize = override.embeddingsBatchSize ?: base.embeddingsBatchSize,
            cacheTtlMs = override.cacheTtlMs ?: base.cacheTtlMs,
            maxConcurrentJobs = override.maxConcurrentJobs ?: base.maxConcurrentJobs,
            ignoredDirectories = mergeList(base.ignoredDirectories, override.ignoredDirectories),
            searchSimilarityThreshold = override.searchSimilarityThreshold ?: base.searchSimilarityThreshold,
            searchTopK = override.searchTopK ?: base.searchTopK,
            searchHybridEnabled = override.searchHybridEnabled ?: base.searchHybridEnabled,
            searchSemanticWeight = override.searchSemanticWeight ?: base.searchSemanticWeight,
            searchIncludeContextChunks = override.searchIncludeContextChunks ?: base.searchIncludeContextChunks,
        )
    }

    private fun mergeUi(base: UiConfig?, override: UiConfig?): UiConfig? {
        if (base == null) return override
        if (override == null) return base
        return UiConfig(
            selectedMode = override.selectedMode ?: base.selectedMode,
            selectedModel = override.selectedModel ?: base.selectedModel,
            tuiTheme = override.tuiTheme ?: base.tuiTheme,
        )
    }

    private fun mergeTools(base: ToolsConfig?, override: ToolsConfig?): ToolsConfig? {
        if (base == null) return override
        if (override == null) return base
        val mergedPermissions = (base.permissions ?: emptyMap()) + (override.permissions ?: emptyMap())
        return ToolsConfig(
            permissions = mergedPermissions,
            envPassthrough = override.envPassthrough ?: base.envPassthrough,
        )
    }

    private fun mergePrompts(base: PromptsConfig?, override: PromptsConfig?): PromptsConfig? {
        if (base == null) return override
        if (override == null) return base
        return PromptsConfig(
            systemChat = override.systemChat ?: base.systemChat,
            systemPlan = override.systemPlan ?: base.systemPlan,
            systemAgent = override.systemAgent ?: base.systemAgent,
            commands = mergeList(base.commands, override.commands),
            rules = mergeList(base.rules, override.rules),
        )
    }

    private fun <T> mergeList(base: List<T>?, override: List<T>?): List<T>? {
        if (base == null) return override
        if (override == null) return base
        return base + override
    }

    private fun mergeMcp(base: McpConfig?, override: McpConfig?): McpConfig? {
        if (base == null) return override
        if (override == null) return base
        val mergedServers = (base.servers ?: emptyList()) + (override.servers ?: emptyList())
        return McpConfig(servers = mergedServers.distinctBy { it.id })
    }

    private fun mergeHooks(base: HooksConfig?, override: HooksConfig?): HooksConfig? {
        if (base == null) return override
        if (override == null) return base
        return HooksConfig(
            beforeTurnLoop = override.beforeTurnLoop ?: base.beforeTurnLoop,
            afterTurnLoop = override.afterTurnLoop ?: base.afterTurnLoop,
            beforeTool = override.beforeTool ?: base.beforeTool,
            afterTool = override.afterTool ?: base.afterTool,
            beforeTurnEnd = override.beforeTurnEnd ?: base.beforeTurnEnd,
            onAgentComplete = override.onAgentComplete ?: base.onAgentComplete,
            onAgentError = override.onAgentError ?: base.onAgentError,
            onTurnEnd = override.onTurnEnd ?: base.onTurnEnd,
        )
    }
}

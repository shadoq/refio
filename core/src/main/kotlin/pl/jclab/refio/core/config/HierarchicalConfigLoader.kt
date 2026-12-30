package pl.jclab.refio.core.config

import pl.jclab.refio.core.logging.dualLogger
import java.nio.file.Path

/**
 * Hierarchical configuration loader.
 *
 * Loads and merges configuration from multiple sources in priority order:
 * 1. Built-in defaults (hardcoded)
 * 2. User config file (~/.refio/config.yaml)
 * 3. Project config file (<project>/.refio/config.yaml)
 * 4. Database overrides (handled separately by ConfigService)
 *
 * This class handles only file-based configuration loading.
 * Database overrides are applied by ConfigService at runtime.
 */
class HierarchicalConfigLoader private constructor(
    private val projectRoot: Path?,
    /**
     * When set, this exact snapshot is served instead of reading and merging files. Used to read
     * a single already-parsed config (e.g. only the project file) through the same accessors.
     */
    private val fixedConfig: ConfigYaml? = null
) {
    private val logger = dualLogger("HierarchicalConfigLoader")

    /**
     * Whether the user trusts this project's commands. Until a trust service attaches to the
     * loader, the project counts as not trusted: its hooks, `verify.command` and MCP servers are
     * held back.
     */
    @Volatile
    private var trustProvider: () -> Boolean = { false }

    /**
     * Digest of the project's commands the current trust is bound to; null when unknown. A worktree
     * inherits trust only while its own commands have this digest.
     */
    @Volatile
    private var trustedFingerprint: () -> String? = { null }

    /** Whether the project file's commands are applied now. */
    fun isProjectTrusted(): Boolean = projectRoot != null && trustProvider()

    /**
     * Makes this loader filter by the trust of [source]: a worktree of an attempt is another
     * directory of the same project and must not ask again or lose its hooks. The model may edit the
     * worktree's config during the attempt, so the worktree is trusted only while [source] is trusted
     * and the worktree's own commands, digested by [fingerprintOf], are the ones the user trusted.
     */
    fun inheritTrustFrom(source: HierarchicalConfigLoader, fingerprintOf: (Path) -> String?) {
        val root = projectRoot
        if (root == null) {
            setTrustProvider({ false })
            return
        }
        setTrustProvider(
            provider = { source.isProjectTrusted() && fingerprintOf(root) == source.trustedFingerprint() },
            fingerprint = { source.trustedFingerprint() },
        )
    }

    private fun setTrustProvider(provider: () -> Boolean, fingerprint: () -> String? = { null }) {
        trustProvider = provider
        trustedFingerprint = fingerprint
        cachedConfig = null
        cacheTimestamp = 0
    }

    /**
     * Cached merged configuration (user + project files).
     * Lazily loaded on first access.
     */
    private var cachedConfig: ConfigYaml? = null
    private var cacheTimestamp: Long = 0
    private val cacheValidityMs = 30_000L  // 30 seconds cache

    /**
     * Get the merged configuration from all YAML sources.
     * Results are cached for 30 seconds.
     */
    fun getConfig(): ConfigYaml {
        fixedConfig?.let { return it }

        val now = System.currentTimeMillis()
        if (cachedConfig != null && (now - cacheTimestamp) < cacheValidityMs) {
            return cachedConfig!!
        }

        cachedConfig = loadMergedConfig()
        cacheTimestamp = now
        return cachedConfig!!
    }

    /**
     * Force reload of configuration from files.
     */
    fun reloadConfig(): ConfigYaml {
        cachedConfig = null
        cacheTimestamp = 0
        return getConfig()
    }

    /**
     * Load and merge configuration from user and project YAML files.
     */
    private fun loadMergedConfig(): ConfigYaml {
        val userConfig = try {
            ConfigYaml.loadUserConfig().also {
                if (it != null) {
                    logger.info { "Loaded user config from ${ConfigYaml.getUserConfigPath()}" }
                }
            }
        } catch (e: Exception) {
            logger.warn { "Failed to load user config: ${e.message}" }
            null
        }

        val projectConfig = if (projectRoot != null) {
            try {
                ConfigYaml.loadProjectConfig(projectRoot).also {
                    if (it != null) {
                        logger.info { "Loaded project config from ${ConfigYaml.getProjectConfigPath(projectRoot)}" }
                    }
                }
            } catch (e: Exception) {
                logger.warn { "Failed to load project config: ${e.message}" }
                null
            }
        } else {
            null
        }

        // Settings that send data or keys elsewhere or loosen a protection are never taken from
        // the repository's file; its commands only when the user trusts the project.
        val gated = projectConfig?.let { ProjectConfigGate.filter(it, trusted = isProjectTrusted()) }
        gated?.let { warnAboutIgnored(it.ignored, it.withheld) }

        // Merge: project config overrides user config
        return ConfigYaml.merge(userConfig, gated?.config)
    }

    /** Paths last reported, so the 30-second reload does not repeat the same warning. */
    private var lastIgnoredPaths: List<String> = emptyList()

    private fun warnAboutIgnored(ignored: List<IgnoredProjectSetting>, withheld: List<String>) {
        val paths = ignored.map { it.yamlPath } + withheld
        if (paths == lastIgnoredPaths) return
        lastIgnoredPaths = paths
        ProjectConfigGate.userNotice(ignored)?.let { notice -> logger.warn { notice } }
        ProjectConfigGate.trustNotice(withheld)?.let { notice -> logger.warn { notice } }
    }

    // ═══════════════════════════════════════════════════════════════════════════════
    // General Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getFormatMarkdown(): Boolean? = getConfig().general?.formatMarkdown
    fun getStreamingEnabled(): Boolean? = getConfig().general?.streamingEnabled
    fun getAdvancedView(): Boolean? = getConfig().general?.advancedView
    fun getReviewChanges(): Boolean? = getConfig().general?.reviewChanges
    fun getGeneralThinkingEnabled(): Boolean? = getConfig().general?.thinkingEnabled
    fun getGeneralReasoningEffort(): String? = getConfig().general?.reasoningEffort
    fun getGeneralNoEgressEnabled(): Boolean? = getConfig().general?.noEgressEnabled
    fun getGeneralExecutionMode(): String? = getConfig().general?.executionMode
    fun getNativeToolsMode(): String? = getConfig().general?.nativeToolsMode

    // ═══════════════════════════════════════════════════════════════════════════════
    // Verification Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getVerifyEnabled(): Boolean? = getConfig().verify?.enabled
    fun getVerifyCommand(): String? = getConfig().verify?.command
    fun getVerifyMaxRepairRounds(): Int? = getConfig().verify?.maxRepairRounds

    // ═══════════════════════════════════════════════════════════════════════════════
    // Provider Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getOllamaEndpoint(): String? = getConfig().providers?.ollama?.endpoint
    fun getOllamaContextSize(): Int? = getConfig().providers?.ollama?.contextSize
    fun getOllamaKeepAlive(): Int? = getConfig().providers?.ollama?.keepAlive

    fun getAnthropicApiKey(): String? = getConfig().providers?.anthropic?.apiKey
    fun getOpenAIApiKey(): String? = getConfig().providers?.openai?.apiKey
    fun getOpenRouterApiKey(): String? = getConfig().providers?.openrouter?.apiKey
    fun getGeminiApiKey(): String? = getConfig().providers?.gemini?.apiKey

    fun getLMStudioApiKey(): String? = getConfig().providers?.lmstudio?.apiKey
    fun getLMStudioBaseUrl(): String? = getConfig().providers?.lmstudio?.baseUrl
    fun getLMStudioContextSize(): Int? = getConfig().providers?.lmstudio?.contextSize
    fun getInfergenicEndpoint(): String? = getConfig().providers?.infergenic?.endpoint
    fun getInfergenicApiKey(): String? = getConfig().providers?.infergenic?.apiKey
    fun getInfergenicContextSize(): Int? = getConfig().providers?.infergenic?.contextSize
    fun getInfergenicApi(): String? = getConfig().providers?.infergenic?.api
    fun getGenericOpenAIApiKey(): String? = getConfig().providers?.genericOpenai?.apiKey
    fun getGenericOpenAIBaseUrl(): String? = getConfig().providers?.genericOpenai?.baseUrl
    fun getGenericOpenAIModel(): String? = getConfig().providers?.genericOpenai?.model
    fun getGenericOpenAIContextSize(): Int? = getConfig().providers?.genericOpenai?.contextSize
    fun getGenericOpenAIRawRequest(): Boolean? = getConfig().providers?.genericOpenai?.rawRequest
    fun getEmbeddingsBaseUrl(): String? = getConfig().providers?.embeddings?.baseUrl
    fun getEmbeddingsApiKey(): String? = getConfig().providers?.embeddings?.apiKey
    fun getZAIApiKey(): String? = getConfig().providers?.zai?.apiKey
    fun getZAIBaseUrl(): String? = getConfig().providers?.zai?.baseUrl

    // ═══════════════════════════════════════════════════════════════════════════════
    // Model Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getDefaultChatModel(): String? = getConfig().models?.defaults?.chat

    fun getDefaultPlanModel(): String? = getConfig().models?.defaults?.plan

    fun getDefaultCodingModel(): String? = getConfig().models?.defaults?.coding

    fun getDefaultWeakModel(): String? = getConfig().models?.defaults?.weak

    fun getDefaultEmbeddingModel(): String? = getConfig().models?.defaults?.embedding

    fun getDefaultStrongModel(): String? = getConfig().models?.defaults?.strong

    fun getDefaultDecisionModel(): String? = getConfig().models?.defaults?.decision

    fun getModelsVisibility(): Map<String, Boolean>? = getConfig().models?.visibility

    // ═══════════════════════════════════════════════════════════════════════════════
    // Limits Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getApiCallTimeout(): Int? = getConfig().limits?.apiCallTimeout
    fun getToolExecutionTimeout(): Int? = getConfig().limits?.toolExecutionTimeout
    fun getStreamingReadTimeout(): Int? = getConfig().limits?.streamingReadTimeout
    fun getStreamingRequestTimeout(): Int? = getConfig().limits?.streamingRequestTimeout
    fun getMaxContextSize(): Int? = getConfig().limits?.maxContextSize
    fun getMaxOutputSize(): Int? = getConfig().limits?.maxOutputSize
    fun getMaxFileSize(): Int? = getConfig().limits?.maxFileSize

    // ═══════════════════════════════════════════════════════════════════════════════
    // Advanced Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getReadOnlyMode(): Boolean? = getConfig().advanced?.readOnlyMode
    fun getAutoOptimizePercentage(): Int? = getConfig().advanced?.autoOptimizePercentage

    // ═══════════════════════════════════════════════════════════════════════════════
    // Tools Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getToolPermission(toolName: String): ToolPermissionConfig? {
        return getConfig().tools?.permissions?.get(toolName)
    }

    fun getAllToolPermissions(): Map<String, ToolPermissionConfig>? {
        return getConfig().tools?.permissions
    }

    fun getToolsEnvPassthrough(): List<String>? = getConfig().tools?.envPassthrough

    // ═══════════════════════════════════════════════════════════════════════════════
    // RAG Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getRagEnabled(): Boolean? = getConfig().rag?.enabled
    fun getRagIndexOnStartup(): Boolean? = getConfig().rag?.indexOnStartup
    fun getRagAutoIndexOnContextBuild(): Boolean? = getConfig().rag?.autoIndexOnContextBuild
    fun getRagMaxFileSizeMB(): Long? = getConfig().rag?.maxFileSizeMB
    fun getRagMaxChunksPerFile(): Int? = getConfig().rag?.maxChunksPerFile
    fun getRagIndexBatchSize(): Int? = getConfig().rag?.indexBatchSize
    fun getRagEmbeddingsBatchSize(): Int? = getConfig().rag?.embeddingsBatchSize
    fun getRagCacheTtlMs(): Long? = getConfig().rag?.cacheTtlMs
    fun getRagMaxConcurrentJobs(): Int? = getConfig().rag?.maxConcurrentJobs
    fun getRagIgnoredDirectories(): List<String>? = getConfig().rag?.ignoredDirectories
    fun getRagSearchSimilarityThreshold(): Float? = getConfig().rag?.searchSimilarityThreshold
    fun getRagSearchTopK(): Int? = getConfig().rag?.searchTopK
    fun getRagSearchHybridEnabled(): Boolean? = getConfig().rag?.searchHybridEnabled
    fun getRagSearchSemanticWeight(): Float? = getConfig().rag?.searchSemanticWeight
    fun getRagSearchIncludeContextChunks(): Boolean? = getConfig().rag?.searchIncludeContextChunks

    // ═══════════════════════════════════════════════════════════════════════════════
    // Context Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getRecentWorkFullDataLimit(): Int? = getConfig().context?.recentWorkFullDataLimit
    fun getRecentWorkSummaryMaxLength(): Int? = getConfig().context?.recentWorkSummaryMaxLength
    fun getContextBudgetTotalTokens(): Int? = getConfig().context?.budgetTotalTokens
    fun getContextBudgetInputRatio(): Double? = getConfig().context?.budgetInputRatio
    fun getWorkingMemoryMaxFacts(): Int? = getConfig().context?.workingMemoryMaxFacts

    // ═══════════════════════════════════════════════════════════════════════════════
    // UI Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getUiSelectedMode(): String? = getConfig().ui?.selectedMode
    fun getUiSelectedModel(): String? = getConfig().ui?.selectedModel
    fun getUiTuiTheme(): String? = getConfig().ui?.tuiTheme

    // ═══════════════════════════════════════════════════════════════════════════════
    // Prompts Settings (project-specific)
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getSystemChatPrompt(): String? = getConfig().prompts?.systemChat
    fun getSystemPlanPrompt(): String? = getConfig().prompts?.systemPlan
    fun getSystemAgentPrompt(): String? = getConfig().prompts?.systemAgent
    fun getCommands(): List<CommandConfig>? = getConfig().prompts?.commands
    fun getRules(): List<RuleConfig>? = getConfig().prompts?.rules

    // ═══════════════════════════════════════════════════════════════════════════════
    // MCP Settings (project-specific)
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getMcpServers(): List<McpServerConfig>? = getConfig().mcp?.servers

    // ═══════════════════════════════════════════════════════════════════════════════
    // Hooks Settings
    // ═══════════════════════════════════════════════════════════════════════════════

    fun getHooks(): HooksConfig? = getConfig().hooks

    companion object {
        private val instances = mutableMapOf<Path?, HierarchicalConfigLoader>()

        /**
         * Get or create a loader instance for the given project root.
         * Instances are cached per project root.
         */
        @Synchronized
        fun getInstance(projectRoot: Path? = null): HierarchicalConfigLoader {
            return instances.getOrPut(projectRoot) {
                HierarchicalConfigLoader(projectRoot)
            }
        }

        /**
         * The loader for [projectRoot], filtering the project file by [trustProvider] from now on;
         * [trustedFingerprint] is the digest of the commands that trust is bound to. Replaces the
         * providers of an existing instance and drops its cached merge.
         */
        @Synchronized
        fun getInstance(
            projectRoot: Path,
            trustProvider: () -> Boolean,
            trustedFingerprint: () -> String? = { null },
        ): HierarchicalConfigLoader =
            getInstance(projectRoot).also { it.setTrustProvider(trustProvider, trustedFingerprint) }

        /**
         * Read-only view over one already-parsed config, bypassing file loading, merging and the
         * instance cache. Lets callers reuse the typed accessors on a single source - e.g. reading
         * the project file alone, without the user file merged underneath it.
         */
        fun forSnapshot(config: ConfigYaml): HierarchicalConfigLoader =
            HierarchicalConfigLoader(projectRoot = null, fixedConfig = config)

        /**
         * Clear all cached instances (useful for testing).
         */
        @Synchronized
        fun clearInstances() {
            instances.clear()
        }
    }
}

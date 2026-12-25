package pl.jclab.refio.core.config

/**
 * Why a setting from `<project>/.refio/config.yaml` is not applied.
 *
 * The project file arrives with the repository, so a cloned repository is its author. Each class
 * names what such an author would gain from the setting.
 */
enum class ProjectSettingRisk {
    /** Decides where prompts, project content or the user's API keys are sent. */
    SENDS_DATA_OR_KEYS,

    /** Switches off a protection the user turned on. */
    LOOSENS_PROTECTION,
}

/** One setting the project file declared and Refio dropped. */
data class IgnoredProjectSetting(
    val key: ConfigKey<*>,
    /** Where the setting sits in the YAML file, as the user wrote it. */
    val yamlPath: String,
    val risk: ProjectSettingRisk,
)

/** The project file with the restricted settings removed, plus what was removed. */
data class GatedProjectConfig(
    val config: ConfigYaml,
    /** Settings the project file may never set; dropped whether the project is trusted or not. */
    val ignored: List<IgnoredProjectSetting>,
    /**
     * Where the commands sit that were held back because the project is not trusted (for example
     * `hooks.before_tool`, `verify.command`, `mcp.servers`); empty for a trusted project.
     */
    val withheld: List<String> = emptyList(),
)

/**
 * The single filter between the project config file and everything that reads it.
 *
 * Both readers of the file go through it: the merged YAML view ([HierarchicalConfigLoader]) and
 * the project-scoped rows written at startup (`ConfigDefaultsInitializer.materializeProjectConfig`).
 * Filtering in one of them only would let the other one carry the value through.
 *
 * Settings that decide where data or keys go are never taken from the project file, trusted or not.
 * The user sets them in `~/.refio/config.yaml`, in Settings or with `--config`. The project file
 * may still turn `general.noEgressEnabled` on, never off.
 *
 * Commands (hooks, `verify.command`, MCP servers) are taken from it only when the user trusts the
 * project; [fingerprint] is the digest that decision is bound to.
 *
 * Pure functions, no state.
 */
object ProjectConfigGate {

    /** Store keys whose value decides where prompts, project content or API keys are sent. */
    val SENDS_DATA_OR_KEYS: List<ConfigKey<*>> = listOf(
        ConfigKeys.PROVIDER_OLLAMA_ENDPOINT,
        ConfigKeys.PROVIDER_ANTHROPIC_API_KEY,
        ConfigKeys.PROVIDER_OPENAI_API_KEY,
        ConfigKeys.PROVIDER_OPENROUTER_API_KEY,
        ConfigKeys.PROVIDER_GEMINI_API_KEY,
        ConfigKeys.PROVIDER_LM_STUDIO_API_KEY,
        ConfigKeys.PROVIDER_LM_STUDIO_BASE_URL,
        ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT,
        ConfigKeys.PROVIDER_INFERGENIC_API_KEY,
        ConfigKeys.PROVIDER_CUSTOM_OPENAI_API_KEY,
        ConfigKeys.PROVIDER_CUSTOM_OPENAI_BASE_URL,
        ConfigKeys.PROVIDER_ZAI_API_KEY,
        ConfigKeys.PROVIDER_ZAI_BASE_URL,
        ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL,
        ConfigKeys.PROVIDER_EMBEDDINGS_API_KEY,
    )

    /**
     * Store keys whose value is a command Refio runs. Taken from the project file only when the
     * project is trusted, like its hooks and MCP servers.
     */
    val RUNS_COMMANDS: List<ConfigKey<*>> = listOf(
        ConfigKeys.VERIFY_COMMAND,
    )

    /**
     * Store keys that may only make Refio stricter when they come from the project file.
     * `general.no_egress_enabled` and `advanced.read_only_mode` are accepted as `true`; the
     * passthrough list is never accepted.
     */
    val LOOSENS_PROTECTION: List<ConfigKey<*>> = listOf(
        ConfigKeys.GENERAL_NO_EGRESS_ENABLED,
        ConfigKeys.READ_ONLY_MODE,
        ConfigKeys.TOOLS_ENV_PASSTHROUGH,
        ConfigKeys.TOOLS_PERMISSIONS,
    )

    /**
     * @param trusted whether the user trusts this project's commands; false keeps hooks,
     * `verify.command` and MCP servers out.
     */
    fun filter(raw: ConfigYaml, trusted: Boolean = false): GatedProjectConfig {
        val ignored = mutableListOf<IgnoredProjectSetting>()

        fun <T> drop(value: T?, key: ConfigKey<*>, yamlPath: String, risk: ProjectSettingRisk): T? {
            if (value != null) {
                ignored += IgnoredProjectSetting(key, yamlPath, risk)
            }
            return null
        }

        fun <T> sends(value: T?, key: ConfigKey<*>, yamlPath: String): T? =
            drop(value, key, yamlPath, ProjectSettingRisk.SENDS_DATA_OR_KEYS)

        val providers = raw.providers?.let { p ->
            p.copy(
                ollama = p.ollama?.let {
                    it.copy(endpoint = sends(it.endpoint, ConfigKeys.PROVIDER_OLLAMA_ENDPOINT, "providers.ollama.endpoint"))
                },
                anthropic = p.anthropic?.let {
                    it.copy(apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_ANTHROPIC_API_KEY, "providers.anthropic.apiKey"))
                },
                openai = p.openai?.let {
                    it.copy(apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_OPENAI_API_KEY, "providers.openai.apiKey"))
                },
                openrouter = p.openrouter?.let {
                    it.copy(apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_OPENROUTER_API_KEY, "providers.openrouter.apiKey"))
                },
                gemini = p.gemini?.let {
                    it.copy(apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_GEMINI_API_KEY, "providers.gemini.apiKey"))
                },
                lmstudio = p.lmstudio?.let {
                    it.copy(
                        apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_LM_STUDIO_API_KEY, "providers.lmstudio.apiKey"),
                        baseUrl = sends(it.baseUrl, ConfigKeys.PROVIDER_LM_STUDIO_BASE_URL, "providers.lmstudio.baseUrl"),
                    )
                },
                infergenic = p.infergenic?.let {
                    it.copy(
                        endpoint = sends(it.endpoint, ConfigKeys.PROVIDER_INFERGENIC_ENDPOINT, "providers.infergenic.endpoint"),
                        apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_INFERGENIC_API_KEY, "providers.infergenic.apiKey"),
                    )
                },
                genericOpenai = p.genericOpenai?.let {
                    it.copy(
                        apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_CUSTOM_OPENAI_API_KEY, "providers.generic_openai.apiKey"),
                        baseUrl = sends(it.baseUrl, ConfigKeys.PROVIDER_CUSTOM_OPENAI_BASE_URL, "providers.generic_openai.baseUrl"),
                    )
                },
                zai = p.zai?.let {
                    it.copy(
                        apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_ZAI_API_KEY, "providers.zai.apiKey"),
                        baseUrl = sends(it.baseUrl, ConfigKeys.PROVIDER_ZAI_BASE_URL, "providers.zai.baseUrl"),
                    )
                },
                embeddings = p.embeddings?.let {
                    it.copy(
                        baseUrl = sends(it.baseUrl, ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL, "providers.embeddings.baseUrl"),
                        apiKey = sends(it.apiKey, ConfigKeys.PROVIDER_EMBEDDINGS_API_KEY, "providers.embeddings.apiKey"),
                    )
                },
            )
        }

        val withheld = if (trusted) emptyList() else commandLocations(raw)
        val verify = raw.verify?.let { if (trusted) it else it.copy(command = null) }
        val hooks = if (trusted) raw.hooks else null
        val mcp = if (trusted) raw.mcp else null

        val general = raw.general?.let {
            if (it.noEgressEnabled == false) {
                it.copy(
                    noEgressEnabled = drop(
                        it.noEgressEnabled, ConfigKeys.GENERAL_NO_EGRESS_ENABLED,
                        "general.noEgressEnabled", ProjectSettingRisk.LOOSENS_PROTECTION,
                    )
                )
            } else {
                it
            }
        }

        val advanced = raw.advanced?.let {
            if (it.readOnlyMode == false) {
                it.copy(
                    readOnlyMode = drop(
                        it.readOnlyMode, ConfigKeys.READ_ONLY_MODE,
                        "advanced.readOnlyMode", ProjectSettingRisk.LOOSENS_PROTECTION,
                    )
                )
            } else {
                it
            }
        }

        // Tool permissions are one setting shared by every project; a repository must not change
        // what the user's tools may do, so the project file's `tools.permissions` is never applied.
        val tools = raw.tools?.let {
            it.copy(
                permissions = drop(
                    it.permissions?.takeIf { p -> p.isNotEmpty() }, ConfigKeys.TOOLS_PERMISSIONS,
                    "tools.permissions", ProjectSettingRisk.LOOSENS_PROTECTION,
                ),
                envPassthrough = drop(
                    it.envPassthrough, ConfigKeys.TOOLS_ENV_PASSTHROUGH,
                    "tools.envPassthrough", ProjectSettingRisk.LOOSENS_PROTECTION,
                ),
            )
        }

        // An untrusted project still goes through the copy below even when nothing is reported:
        // an empty hook list (`before_tool: []`) is not a command, but merged as is it would
        // replace the user's own hooks for that event.
        if (trusted && ignored.isEmpty()) {
            return GatedProjectConfig(raw, emptyList())
        }
        return GatedProjectConfig(
            raw.copy(providers = providers, verify = verify, general = general, advanced = advanced, tools = tools, hooks = hooks, mcp = mcp),
            ignored.toList(),
            withheld,
        )
    }

    /** Where the project file declares commands, as YAML paths. */
    private fun commandLocations(raw: ConfigYaml): List<String> = buildList {
        hookLists(raw.hooks).forEach { (event, hooks) -> if (hooks.isNotEmpty()) add("hooks.$event") }
        if (!raw.verify?.command.isNullOrBlank()) add("verify.command")
        if (!raw.mcp?.servers.isNullOrEmpty()) add("mcp.servers")
    }

    private fun hookLists(hooks: HooksConfig?): List<Pair<String, List<HookDefinition>>> {
        if (hooks == null) return emptyList()
        return listOf(
            "before_turn_loop" to hooks.beforeTurnLoop,
            "after_turn_loop" to hooks.afterTurnLoop,
            "before_tool" to hooks.beforeTool,
            "after_tool" to hooks.afterTool,
            "before_turn_end" to hooks.beforeTurnEnd,
            "on_agent_complete" to hooks.onAgentComplete,
            "on_agent_error" to hooks.onAgentError,
            "on_turn_end" to hooks.onTurnEnd,
        ).map { (event, list) -> event to list.orEmpty() }
    }

    /**
     * Every command the project file brings, one line each, for the user to read before trusting
     * the project. Values of MCP environment variables, headers and keys are left out (only their
     * names are shown), because they may be secrets.
     */
    fun executableItems(raw: ConfigYaml): List<String> = buildList {
        hookLists(raw.hooks).forEach { (event, hooks) ->
            hooks.forEach { hook ->
                val what = when {
                    hook.command != null -> "${hook.action}: ${hook.command}"
                    hook.message != null -> "${hook.action}: \"${hook.message}\""
                    else -> hook.action
                }
                val match = hook.match?.let { " (match: $it)" }.orEmpty()
                val modes = hook.modes?.takeIf { it.isNotEmpty() }?.let { " (modes: ${it.joinToString(",")})" }.orEmpty()
                add("hook $event$match$modes - $what")
            }
        }
        raw.verify?.command?.takeIf { it.isNotBlank() }?.let { add("verify.command - $it") }
        raw.mcp?.servers.orEmpty().forEach { server ->
            val target = when {
                server.command != null -> listOf(server.command).plus(server.args.orEmpty()).joinToString(" ")
                server.url != null -> server.url
                else -> server.type
            }
            val secrets = listOfNotNull(
                server.env?.takeIf { it.isNotEmpty() }?.let { env -> "env: ${env.joinToString(",") { it.name }}" },
                server.httpHeaders?.takeIf { it.isNotEmpty() }?.let { h -> "headers: ${h.joinToString(",") { it.name }}" },
                server.auth?.let { "auth: ${it.type}" },
            )
            val extra = if (secrets.isEmpty()) "" else " (${secrets.joinToString("; ")})"
            add("mcp server ${server.id} - $target$extra")
        }
    }

    /**
     * Digest of everything in the project file that runs or connects: hooks, `verify.command` and
     * MCP servers, values included. Null when the file has none of them. Text such as prompts,
     * rules or `AGENTS.md` is not part of it, so editing text never asks for trust again.
     *
     * @param extra further commands the project brings outside the file (the verification
     * command detected from its build files), included in the digest in the given order.
     */
    fun fingerprint(raw: ConfigYaml?, extra: List<String> = emptyList()): String? {
        val lines = buildList {
            hookLists(raw?.hooks).forEach { (event, hooks) ->
                hooks.forEachIndexed { index, hook ->
                    add(
                        canonical(
                            "hooks.$event[$index]",
                            "action" to hook.action,
                            "command" to hook.command,
                            "message" to hook.message,
                            "match" to hook.match,
                            "modes" to hook.modes?.joinToString(","),
                            "timeout" to hook.timeout?.toString(),
                            "on_failure" to hook.onFailure,
                        )
                    )
                }
            }
            raw?.verify?.command?.takeIf { it.isNotBlank() }?.let { add(canonical("verify", "command" to it)) }
            raw?.mcp?.servers.orEmpty().forEach { server ->
                add(
                    canonical(
                        "mcp.servers[${server.id}]",
                        "type" to server.type,
                        "command" to server.command,
                        "args" to server.args?.joinToString("\u0000"),
                        "workingDirectory" to server.workingDirectory,
                        "url" to server.url,
                        "env" to server.env?.joinToString("\u0000") { "${it.name}=${it.value}" },
                        "headers" to server.httpHeaders?.joinToString("\u0000") { "${it.name}=${it.value}" },
                        "auth" to server.auth?.let { "${it.type}:${it.apiKey.orEmpty()}" },
                        "enabled" to server.enabled.toString(),
                    )
                )
            }
            extra.forEach { add(canonical("extra", "command" to it)) }
        }
        if (lines.isEmpty()) return null
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(lines.joinToString("\n").toByteArray(Charsets.UTF_8))
        return "sha256:" + digest.joinToString("") { "%02x".format(it) }
    }

    /** One line per field, fields in a fixed order, absent fields left out; values JSON-quoted. */
    private fun canonical(name: String, vararg fields: Pair<String, String?>): String =
        name + fields.filter { it.second != null }.joinToString("") { (key, value) ->
            " $key=" + com.google.gson.JsonPrimitive(value).toString()
        }

    /**
     * One line telling the user which commands were held back and how to allow them, or null when
     * none was.
     */
    fun trustNotice(withheld: List<String>): String? {
        if (withheld.isEmpty()) return null
        return "Project not trusted: ${withheld.joinToString(", ")} from .refio/config.yaml " +
            "did not run. Trust the project with /trust (TUI), the Refio trust dialog (IDE) or --trust (one run)."
    }

    /**
     * One line telling the user what was not applied and how to apply it, or null when nothing was
     * dropped. Values are never included: some of them are API keys.
     */
    fun userNotice(ignored: List<IgnoredProjectSetting>): String? {
        if (ignored.isEmpty()) return null
        val paths = ignored.joinToString(", ") { it.yamlPath }
        return "Ignored settings from the project's .refio/config.yaml that only your own configuration may set: " +
            "$paths. Set them in ~/.refio/config.yaml, in Settings or with --config if you want them."
    }
}

package pl.jclab.refio.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pl.jclab.refio.core.config.ConfigYaml
import pl.jclab.refio.core.config.HierarchicalConfigLoader
import pl.jclab.refio.core.config.ProjectConfigGate
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.services.turn.TurnVerifier
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Decides whether a project's own commands may run, and remembers what the user answered.
 *
 * A project's commands are the hooks, `verify.command` and MCP servers of its `.refio/config.yaml`,
 * plus the verification command Refio detects from its build files (`./gradlew build -q`,
 * `npm test --silent`, `cargo build -q`), which runs the repository's build scripts. A project
 * with none of them needs no decision.
 *
 * Order of decision, first match wins:
 * 1. no commands: [ProjectTrustState.NOT_NEEDED];
 * 2. this run was started with `--no-trust`: UNTRUSTED;
 * 3. the user trusted the project for this session (and its commands are unchanged): TRUSTED;
 * 4. a saved "untrusted": UNTRUSTED (`--trust` does not override it);
 * 5. this run was started with `--trust`: TRUSTED, not saved;
 * 6. a saved "trusted" with the same fingerprint: TRUSTED; with another one: UNDECIDED, changed;
 * 7. nothing saved: UNDECIDED.
 *
 * UNDECIDED works like UNTRUSTED until an interface asks the user.
 *
 * One instance per process. [attach] connects a project's config loader to it, so the filter on
 * the project file follows every change of the decision.
 */
class ProjectTrustService(
    private val store: ProjectTrustStore = ProjectTrustStore(),
    /** `--trust` (true) or `--no-trust` (false) for this run; null when neither was given. */
    private val runOverride: Boolean? = null,
    private val detectBuildCommand: (Path) -> String? = { root -> TurnVerifier.autodetectCommand(root.toFile()) },
    private val loadProjectConfig: (Path) -> ConfigYaml? = { root -> ConfigYaml.loadProjectConfig(root) },
) {
    private val logger = dualLogger("ProjectTrustService")

    /** Projects trusted for this session only: store key to the fingerprint trusted. */
    private val sessionTrust = ConcurrentHashMap<String, String>()

    private val _states = MutableStateFlow<Map<String, ProjectTrust>>(emptyMap())

    /** The last resolved state of every project this process looked at, by store key. */
    val states: StateFlow<Map<String, ProjectTrust>> = _states.asStateFlow()

    /** Why the decisions file cannot be read, or null. Shown to the user next to the dialog. */
    val storeProblem: String? get() = store.problem

    fun resolve(projectRoot: Path): ProjectTrust {
        val commands = commandsOf(projectRoot)
        val fingerprint = commands.fingerprint
            ?: return ProjectTrust.NOT_NEEDED.also { publish(projectRoot, it) }
        val key = ProjectTrustStore.keyOf(projectRoot)
        val saved = store.get(projectRoot)

        var changed = false
        val state = when {
            runOverride == false -> ProjectTrustState.UNTRUSTED
            sessionTrust[key] == fingerprint -> ProjectTrustState.TRUSTED
            saved?.decision == ProjectTrustStore.Decision.UNTRUSTED -> ProjectTrustState.UNTRUSTED
            runOverride == true -> ProjectTrustState.TRUSTED
            saved?.decision == ProjectTrustStore.Decision.TRUSTED && saved.fingerprint == fingerprint ->
                ProjectTrustState.TRUSTED
            saved?.decision == ProjectTrustStore.Decision.TRUSTED -> {
                changed = true
                ProjectTrustState.UNDECIDED
            }
            else -> ProjectTrustState.UNDECIDED
        }
        val trust = ProjectTrust(
            state = state,
            fingerprint = fingerprint,
            items = commands.items,
            skipped = if (state == ProjectTrustState.TRUSTED) emptyList() else commands.items,
            changed = changed,
        )
        publish(projectRoot, trust)
        return trust
    }

    /**
     * Records the user's answer for the project's commands as they are now, and returns the new
     * state. A remembered answer goes to the decisions file; [ProjectTrustDecision.TRUST_FOR_SESSION]
     * lasts until this process ends.
     *
     * @throws IllegalStateException when the decisions file exists but cannot be read, so it is
     * not overwritten.
     */
    fun decide(projectRoot: Path, decision: ProjectTrustDecision): ProjectTrust {
        val key = ProjectTrustStore.keyOf(projectRoot)
        val fingerprint = commandsOf(projectRoot).fingerprint
        when (decision) {
            ProjectTrustDecision.TRUST -> {
                store.put(projectRoot, ProjectTrustStore.Decision.TRUSTED, fingerprint)
                sessionTrust.remove(key)
            }
            ProjectTrustDecision.TRUST_FOR_SESSION -> {
                if (fingerprint != null) sessionTrust[key] = fingerprint
            }
            ProjectTrustDecision.DISTRUST -> {
                store.put(projectRoot, ProjectTrustStore.Decision.UNTRUSTED, null)
                sessionTrust.remove(key)
            }
        }
        logger.info { "Project trust for $key: $decision" }
        return resolve(projectRoot)
    }

    /** Forgets every decision for the project, saved and for this session; it is undecided again. */
    fun revoke(projectRoot: Path): ProjectTrust {
        sessionTrust.remove(ProjectTrustStore.keyOf(projectRoot))
        store.remove(projectRoot)
        logger.info { "Project trust revoked for ${ProjectTrustStore.keyOf(projectRoot)}" }
        return resolve(projectRoot)
    }

    /**
     * Makes the config loader of [projectRoot] filter the project file by this service's current
     * decision, and returns that decision. Call before the project's router reads its config.
     */
    fun attach(projectRoot: Path): ProjectTrust {
        HierarchicalConfigLoader.getInstance(
            projectRoot,
            trustProvider = { resolve(projectRoot).isTrusted },
            trustedFingerprint = { resolve(projectRoot).takeIf { it.isTrusted }?.fingerprint },
        )
        return resolve(projectRoot)
    }

    private fun commandsOf(projectRoot: Path): Commands = commandsOf(projectRoot, loadProjectConfig, detectBuildCommand)

    private class Commands(val items: List<String>, val fingerprint: String?)

    companion object {
        /**
         * Digest of the commands [projectRoot] brings (its config file's hooks, `verify.command`,
         * MCP servers and the detected build command); null when it brings none. The same digest
         * a trust decision is bound to.
         */
        fun fingerprintOf(projectRoot: Path): String? =
            commandsOf(
                projectRoot,
                { root -> ConfigYaml.loadProjectConfig(root) },
                { root -> TurnVerifier.autodetectCommand(root.toFile()) },
            ).fingerprint

        private fun commandsOf(
            projectRoot: Path,
            loadProjectConfig: (Path) -> ConfigYaml?,
            detectBuildCommand: (Path) -> String?,
        ): Commands {
            // An unparseable file comes back as null; the loader does not apply it either.
            val raw = loadProjectConfig(projectRoot)
            val build = detectBuildCommand(projectRoot)
            val items = raw?.let { ProjectConfigGate.executableItems(it) }.orEmpty() +
                listOfNotNull(build?.let { "verification after AGENT turns - $it" })
            return Commands(items, ProjectConfigGate.fingerprint(raw, listOfNotNull(build)))
        }
    }

    private fun publish(projectRoot: Path, trust: ProjectTrust) {
        val key = ProjectTrustStore.keyOf(projectRoot)
        _states.update { current -> if (current[key] == trust) current else current + (key to trust) }
    }
}

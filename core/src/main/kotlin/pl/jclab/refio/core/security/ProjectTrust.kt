package pl.jclab.refio.core.security

/**
 * Whether the commands that come with a project may run.
 *
 * A project brings commands in two ways: its `.refio/config.yaml` (hooks, `verify.command`, MCP
 * servers) and its build files, which the verification after an AGENT turn runs (`./gradlew`,
 * `npm test`, `cargo build`). Both are the repository author's code running with the user's rights.
 */
enum class ProjectTrustState {
    /** The user trusts the project as it is now: its commands run. */
    TRUSTED,

    /** The user said no, for good or for this run: its commands do not run. */
    UNTRUSTED,

    /**
     * No decision yet, or the commands changed since the user trusted them. Works like
     * [UNTRUSTED] until an interface asks.
     */
    UNDECIDED,

    /** The project brings no command, so there is nothing to decide. */
    NOT_NEEDED,
}

/** The trust state of one project, with what it means for the user. */
data class ProjectTrust(
    val state: ProjectTrustState,
    /** Digest of the project's commands; null when it has none. */
    val fingerprint: String?,
    /** Every command the project brings, one readable line each (secret values left out). */
    val items: List<String>,
    /** The commands that do not run because the project is not trusted; empty when trusted. */
    val skipped: List<String>,
    /** True when the user trusted the project before and its commands changed since. */
    val changed: Boolean = false,
) {
    val isTrusted: Boolean get() = state == ProjectTrustState.TRUSTED

    /** True when an interface should ask the user now. */
    val needsDecision: Boolean get() = state == ProjectTrustState.UNDECIDED

    companion object {
        val NOT_NEEDED = ProjectTrust(ProjectTrustState.NOT_NEEDED, fingerprint = null, items = emptyList(), skipped = emptyList())
    }
}

/** An answer the user gives in a trust dialog or with `/trust`. */
enum class ProjectTrustDecision {
    /** Trust the project's current commands, remembered across runs. */
    TRUST,

    /** Trust the project's current commands until this process ends. */
    TRUST_FOR_SESSION,

    /** Do not trust the project, remembered across runs. */
    DISTRUST,
}

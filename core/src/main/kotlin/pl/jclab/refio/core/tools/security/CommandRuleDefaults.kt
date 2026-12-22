package pl.jclab.refio.core.tools.security

/**
 * Default command rules. Regex-based ALLOW/BLOCK/ASK matcher for terminal commands.
 */
object CommandRuleDefaults {

    /**
     * Hard-blocked patterns — always denied regardless of other rules.
     */
    val BLOCK_RULES = listOf(
        // Destructive filesystem operations
        CommandRule("^rm\\s+-r", RuleAction.BLOCK, "Recursive delete"),
        CommandRule("^rm\\s+.*-f", RuleAction.BLOCK, "Force delete"),
        CommandRule("^mkfs\\b", RuleAction.BLOCK, "Format filesystem"),
        CommandRule("^dd\\b.*of=", RuleAction.BLOCK, "dd with output (disk write)"),
        CommandRule("^format\\b", RuleAction.BLOCK, "Format disk (Windows)"),
        CommandRule(""":\(\)\s*\{""", RuleAction.BLOCK, "Fork bomb"),
        CommandRule("^shred\\b", RuleAction.BLOCK, "Secure file deletion"),

        // Destructive filesystem operations — Windows cmd.exe / PowerShell.
        // The agent runs commands through powershell.exe on Windows, where del/erase/
        // rm/rmdir/rd/ri are all aliases for Remove-Item — none of which the POSIX
        // `rm` rules above catch. Mirror the rm -r / rm -f philosophy: block the
        // recursive/force/quiet mass-delete variants; a plain single-file delete
        // (no flags) stays ASK like plain `rm`.
        CommandRule("^(del|erase)\\s+.*/[fsq]\\b", RuleAction.BLOCK, "del/erase force/recursive/quiet (Windows)"),
        CommandRule("^(rmdir|rd)\\s+.*/s\\b", RuleAction.BLOCK, "Recursive directory delete (Windows)"),
        CommandRule("^(remove-item|ri|del|erase|rmdir|rd|rm)\\s+.*\\s-rec", RuleAction.BLOCK, "Recursive delete (PowerShell)"),
        CommandRule("^(remove-item|ri|del|erase|rmdir|rd|rm)\\s+.*\\s-for", RuleAction.BLOCK, "Force delete (PowerShell)"),
        CommandRule("^(format-volume|clear-disk)\\b", RuleAction.BLOCK, "Disk/volume destruction (PowerShell)"),

        // Destructive git operations
        CommandRule("^git\\s+reset\\s+--hard", RuleAction.BLOCK, "Git hard reset"),
        // Force-clean deletes untracked files. Block it in any flag order/grouping
        // (-fdx, -xfd, -d -x -f, --force) while leaving non-destructive -n/--dry-run alone.
        CommandRule("^git\\s+clean\\b(?=.*\\s-(?:-force\\b|[a-z]*f))", RuleAction.BLOCK, "Git force clean"),
        CommandRule("^git\\s+push\\s+.*--force", RuleAction.BLOCK, "Git force push"),
        CommandRule("^git\\s+push\\s+-f\\b", RuleAction.BLOCK, "Git force push (-f)"),

        // Package publishing
        CommandRule("^npm\\s+publish\\b", RuleAction.BLOCK, "npm publish"),
        CommandRule("^yarn\\s+publish\\b", RuleAction.BLOCK, "yarn publish"),
        CommandRule("^pip\\s+.*upload\\b", RuleAction.BLOCK, "pip upload"),

        // Environment destruction
        CommandRule("^chmod\\s+777", RuleAction.BLOCK, "chmod 777 (insecure)"),
        CommandRule("""^>\s*/dev/sd""", RuleAction.BLOCK, "Overwrite block device"),

        // Credential exposure
        CommandRule("^npm\\s+(adduser|login|token)\\b", RuleAction.BLOCK, "npm credentials"),
        CommandRule("^gh\\s+(repo|org)\\s+delete\\b", RuleAction.BLOCK, "GitHub destructive ops"),
        CommandRule("^docker\\s+system\\s+prune\\s+-a", RuleAction.BLOCK, "Docker prune all"),

        // Database destruction
        CommandRule("^(mysql|psql|mongo).*DROP\\s+DATABASE", RuleAction.BLOCK, "Drop database"),
    )

    /**
     * Programs that only read and print. A command one of them starts runs without asking when the
     * tool is set to ASK, and only if the whole line also passes
     * [CommandPrefixPolicy.runsWithoutAsking] (no chaining, no expansion, no option that runs
     * another program, no path outside the project).
     *
     * A program belongs here only if vetting its NAME says what it will do. `find` (`-exec`,
     * `-delete`), `fd` (`-x`), `tree` (`-o` writes a file), `gh` and `hg` (they change remote
     * state) and `cd` are not here; `git` is allowed only through its read-only subcommands below.
     */
    private val ALLOW_PROGRAMS: List<Pair<String, String>> = listOf(
        "ls" to "List directory",
        "dir" to "List directory (Windows)",
        "cat" to "Print file contents",
        "type" to "Print file contents (Windows)",
        "head" to "Print file head",
        "tail" to "Print file tail",
        "wc" to "Word count",
        "grep" to "Text search",
        "rg" to "Ripgrep search",
        "pwd" to "Print working directory",
        "stat" to "File metadata",
        "file" to "File type detection",
        "which" to "Locate executable",
        "where" to "Locate executable (Windows)",
    )

    val ALLOW_RULES: List<CommandRule> by lazy {
        val rules = ALLOW_PROGRAMS.map { (prog, desc) ->
            CommandRule(
                pattern = "^${Regex.escape(prog)}(\\s+.*)?$",
                action = RuleAction.ALLOW,
                description = desc
            )
        }.toMutableList()

        rules.addAll(listOf(
            // Read-only git subcommands; `--output` (writes a file) is refused by the safety check.
            CommandRule("^git\\s+(status|log|diff|show|rev-parse|ls-files|blame)(\\s+.*)?$", RuleAction.ALLOW, "Read-only git"),
            // Listing branches only: `git branch <name>` creates one, `-d`/`-D` deletes one.
            CommandRule(
                "^git\\s+branch(\\s+(-a|-r|-v|-vv|--all|--remotes|--list|--show-current))*$",
                RuleAction.ALLOW, "List git branches",
            ),
            CommandRule("^echo(\\s+.*)?$", RuleAction.ALLOW, "Echo text"),
            CommandRule("^printf(\\s+.*)?$", RuleAction.ALLOW, "Print formatted"),
            CommandRule("^true$", RuleAction.ALLOW, "Always succeed"),
            CommandRule("^false$", RuleAction.ALLOW, "Always fail"),
        ))

        rules
    }

    /**
     * Commands asked about even when the tool is set to ON: they reach other machines, run as
     * another user or manage the system. A command no rule names follows the tool's own level.
     */
    val ASK_RULES = listOf(
        CommandRule("^docker\\s+.*", RuleAction.ASK, "Docker commands"),
        CommandRule("^podman\\s+.*", RuleAction.ASK, "Podman commands"),
        CommandRule("^kubectl\\s+.*", RuleAction.ASK, "Kubernetes commands"),
        CommandRule("^ssh\\s+.*", RuleAction.ASK, "SSH connections"),
        CommandRule("^scp\\s+.*", RuleAction.ASK, "SCP file transfer"),
        CommandRule("^rsync\\s+.*", RuleAction.ASK, "Rsync sync"),
        CommandRule("^curl\\s+.*", RuleAction.ASK, "curl requests"),
        CommandRule("^wget\\s+.*", RuleAction.ASK, "wget downloads"),
        CommandRule("^sudo\\s+.*", RuleAction.ASK, "Sudo commands"),
        CommandRule("^su(\\s+.*)?$", RuleAction.ASK, "Switch user"),
        CommandRule("^systemctl\\s+.*", RuleAction.ASK, "Systemd management"),
        CommandRule("^service\\s+.*", RuleAction.ASK, "Service management"),
        CommandRule("^git\\s+push(\\s+.*)?$", RuleAction.ASK, "Git push"),
    )

    /**
     * All default rules combined, in priority order.
     */
    val DEFAULT_RULES: List<CommandRule> by lazy {
        BLOCK_RULES + ALLOW_RULES + ASK_RULES
    }

    /**
     * Create a default [CommandRuleMatcher] with all built-in rules, plus the user's own BLOCK
     * rules read on every match.
     */
    fun createDefaultMatcher(userBlockRules: () -> List<CommandRule> = { emptyList() }): CommandRuleMatcher {
        return CommandRuleMatcher(DEFAULT_RULES, userBlockRules)
    }
}

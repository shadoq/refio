package pl.jclab.refio.core.llm

/**
 * User-selectable reasoning strength. Replaces the legacy boolean thinking toggle.
 *
 * OFF means no extended reasoning. LOW/MEDIUM/HIGH scale the provider-native knob:
 * OpenAI / OpenRouter reasoning effort, Anthropic / Gemini token budget, Ollama level
 * name (on/off for models without levels). The translation from a level to that knob is done per adapter.
 */
enum class ReasoningEffort {
    OFF, LOW, MEDIUM, HIGH;

    val isOn: Boolean get() = this != OFF

    /**
     * Wire value handed to adapters via the `thinking` kwarg: `null` for OFF, otherwise the
     * lowercase effort string ("low"/"medium"/"high") that adapters already recognize.
     */
    fun toEffortString(): String? = when (this) {
        OFF -> null
        LOW -> "low"
        MEDIUM -> "medium"
        HIGH -> "high"
    }

    companion object {
        /** Parse a stored config value ("OFF"/"LOW"/...); null if unrecognized (e.g. legacy "true"). */
        fun parse(raw: String?): ReasoningEffort? =
            raw?.trim()?.uppercase()?.let { runCatching { valueOf(it) }.getOrNull() }

        /** Map an adapter-level effort string ("low"/"medium"/"high") back to a level; null otherwise. */
        fun fromEffortString(raw: String?): ReasoningEffort? = when (raw?.trim()?.lowercase()) {
            "low" -> LOW
            "medium" -> MEDIUM
            "high" -> HIGH
            else -> null
        }

        /**
         * Interpret the `thinking` kwarg an adapter receives. It is either a Boolean `true`
         * (legacy on, no magnitude -> MEDIUM), an effort String, or absent/false/blank (OFF).
         * A non-blank String that isn't a known level also means "on" -> MEDIUM.
         */
        fun fromThinkingKwarg(raw: Any?): ReasoningEffort = when (raw) {
            is String -> fromEffortString(raw) ?: if (raw.isNotBlank()) MEDIUM else OFF
            true -> MEDIUM
            else -> OFF
        }
    }
}

/** Provider level names from a comma separated list, as model definitions declare them. */
internal fun levels(names: String): List<String> = names.split(',')

/** Turns the level the user chose into a level name the model accepts. Shared by every provider. */
object ReasoningLevels {

    /** In a model's level list: reasoning can be switched off completely. */
    const val NONE = "none"

    /** Every level name providers use, weakest first. */
    private val ORDER = listOf("minimal", "low", "medium", "high", "xhigh", "max")

    /**
     * The level to send for [effort] to a model that accepts [offered].
     *
     * OFF is [NONE] where the model allows it and otherwise treated as "low". A level the model lacks
     * becomes the next stronger one, or its strongest when nothing stronger exists. A model whose
     * levels are not known gets "low".
     */
    fun resolve(effort: ReasoningEffort, offered: Collection<String>?): String {
        if (!effort.isOn && offered != null && NONE in offered) return NONE
        val wanted = ORDER.indexOf(effort.toEffortString() ?: "low")
        val known = ORDER.withIndex().filter { offered != null && it.value in offered }
        return (known.firstOrNull { it.index >= wanted } ?: known.lastOrNull())?.value ?: "low"
    }
}

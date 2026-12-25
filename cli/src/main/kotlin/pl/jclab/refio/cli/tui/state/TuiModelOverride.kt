package pl.jclab.refio.cli.tui.state

import pl.jclab.refio.cli.withNoEgress
import pl.jclab.refio.cli.withSelectedModel
import pl.jclab.refio.core.config.ConfigKeys
import java.util.concurrent.ConcurrentHashMap

/**
 * The run-scope config overrides of a terminal UI session. `--model` becomes `ui.selected_model`, which
 * every model slot reads (subagents, file editing, plan), as in a headless run. The config reads the
 * overrides on every lookup, so a model picked later in the session replaces it here, for this run only.
 * `--no-egress` works the same way: it becomes `general.no_egress_enabled`, which the network gate reads.
 */
internal class TuiModelOverride(base: Map<String, String>, model: String?, noEgress: Boolean = false) {

    val map: MutableMap<String, String> = ConcurrentHashMap(withSelectedModel(withNoEgress(base, noEgress), model))

    fun modelPicked(selected: String?) {
        if (selected.isNullOrBlank()) map.remove(ConfigKeys.UI_SELECTED_MODEL.key)
        else map[ConfigKeys.UI_SELECTED_MODEL.key] = selected
    }

    fun noEgressChosen(enabled: Boolean) {
        map[ConfigKeys.GENERAL_NO_EGRESS_ENABLED.key] = enabled.toString()
    }
}

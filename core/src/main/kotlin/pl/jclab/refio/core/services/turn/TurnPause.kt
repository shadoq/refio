package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

class TurnPause {
    val activity = TurnActivity()
    enum class State { RUNNING, REQUESTED, PAUSED }
    private val state = MutableStateFlow(State.RUNNING)
    val status get() = state.value

    fun toggle() {
        state.update { if (it == State.RUNNING) State.REQUESTED else State.RUNNING }
    }

    suspend fun checkpoint(timeoutMs: Long = Long.MAX_VALUE, stop: () -> Boolean) {
        state.compareAndSet(State.REQUESTED, State.PAUSED)
        if (status != State.PAUSED || stop()) return
        withTimeoutOrNull(timeoutMs) { state.first { it != State.PAUSED } }
    }

    companion object {
        internal val active = ConcurrentHashMap<String, TurnPause>()
        fun current(id: String?) = id?.let { active[it] }
    }
}

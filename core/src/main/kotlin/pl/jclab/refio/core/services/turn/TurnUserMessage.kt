package pl.jclab.refio.core.services.turn

import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The user chat message a running turn answers. Carried in the turn's coroutine context so every
 * write inside the turn, including the ones a nested subagent makes, can tag its snapshot with the
 * message, and undo can later restore the files turn by turn.
 */
class TurnUserMessage(val messageId: String) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<TurnUserMessage>
}

/** Id of the user message the current turn answers, or null outside a turn. */
suspend fun currentTurnUserMessageId(): String? = currentCoroutineContext()[TurnUserMessage]?.messageId

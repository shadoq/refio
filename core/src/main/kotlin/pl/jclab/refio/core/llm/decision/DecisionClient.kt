package pl.jclab.refio.core.llm.decision

/**
 * Client for "decision models": models that do not write text but answer typed questions about a
 * supplied state with a probability per answer (Ollama `/v1/systemone`, OpenAI `/v1/decisions`).
 *
 * Only yes/no questions are modelled because that is all the callers need; both APIs also offer
 * multiple-choice and score questions.
 */
interface DecisionClient {
    /**
     * Ask every question in [questions] about [state] in one request.
     *
     * @return the probability that each answer is "yes", keyed by question name
     * @throws DecisionCallException when the call fails or an answer is missing
     */
    suspend fun askYesNo(
        model: String,
        state: String,
        questions: Map<String, YesNoQuestion>,
        taskId: String?,
        source: String
    ): DecisionResult
}

/** One yes/no question; [instructions] states what a "yes" means. */
data class YesNoQuestion(val instructions: String)

data class DecisionResult(
    /** Probability (0..1) that the answer is "yes", keyed by question name. */
    val probabilities: Map<String, Double>,
    val inputTokens: Int,
    val latencyMs: Long
)

open class DecisionCallException(
    message: String,
    val httpStatus: Int? = null,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * The provider does not have the configured decision model. Such a call fails the same way every
 * time until the user pulls the model or changes the setting, so the client remembers it and later
 * calls fail at once without a request. [firstReport] is true only for the call that found it, so
 * the caller can tell the user once.
 */
class DecisionModelMissingException(
    message: String,
    val firstReport: Boolean
) : DecisionCallException(message, httpStatus = 404)

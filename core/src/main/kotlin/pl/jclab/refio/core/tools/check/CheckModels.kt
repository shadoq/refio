package pl.jclab.refio.core.tools.check

/**
 * Outcome of one check step. NOT_CHECKED is deliberately separate from CLEAN: a missing compiler
 * or an unsupported file must never read as "no errors", or the model ships broken code believing
 * it was verified.
 */
enum class CheckStatus { ERRORS, CLEAN, NOT_CHECKED }

/** One problem found in a file. [line] and [column] are 1-based; null when the source gave none. */
data class CodeProblem(
    val file: String,
    val line: Int?,
    val column: Int?,
    val message: String,
)

/**
 * Result of one check step (syntax, browser run, compiler) over [files].
 *
 * @property step short name shown to the model: "syntax", "browser", or the compiler command.
 * @property note why the step did not run, or a caveat about its findings.
 */
data class CheckStepResult(
    val step: String,
    val files: List<String>,
    val status: CheckStatus,
    val problems: List<CodeProblem> = emptyList(),
    val note: String? = null,
) {
    companion object {
        fun notChecked(step: String, files: List<String>, reason: String) =
            CheckStepResult(step, files, CheckStatus.NOT_CHECKED, note = reason)

        fun of(step: String, files: List<String>, problems: List<CodeProblem>, note: String? = null) =
            CheckStepResult(
                step = step,
                files = files,
                status = if (problems.isEmpty()) CheckStatus.CLEAN else CheckStatus.ERRORS,
                problems = problems,
                note = note,
            )
    }
}

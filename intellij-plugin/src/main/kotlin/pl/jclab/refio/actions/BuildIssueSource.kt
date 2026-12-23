package pl.jclab.refio.actions

import com.intellij.openapi.compiler.*
import pl.jclab.refio.core.context.providers.ProblemsContextProvider
import pl.jclab.refio.core.context.providers.ProblemsContextProvider.ProblemInfo
import pl.jclab.refio.core.security.SecureLogger

class BuildIssueSource : CompilationStatusListener {
    override fun compilationFinished(aborted: Boolean, errors: Int, warnings: Int, compileContext: CompileContext) {
        val project = compileContext.project
        val root = project.basePath ?: return
        val issues = if (aborted || errors == 0) emptyList() else {
            compileContext.getMessages(CompilerMessageCategory.ERROR).asSequence().mapNotNull { message ->
                val path = message.virtualFile?.path?.takeIf { it.startsWith("$root/") } ?: return@mapNotNull null
                val text = SecureLogger.redact(message.message.replace(root, ".")).take(800)
                ProblemInfo(path.removePrefix("$root/"), 0, "ERROR", text, message.virtualFile?.modificationStamp)
            }.distinct().take(20).toList()
        }
        project.putUserData(ProblemsContextProvider.BUILD_ERRORS, issues)
    }
}

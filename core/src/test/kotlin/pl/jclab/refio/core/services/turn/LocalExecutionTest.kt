package pl.jclab.refio.core.services.turn

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.db.ToolCallData
import pl.jclab.refio.core.services.ToolResultData
import kotlin.test.*

class LocalExecutionTest {
    private val policy = LocalExecution("medium", "Fix the component")
    private val write = ToolCallData("1", "code_editing", "{}")
    private val result = ToolResultData("1", content = "ok", isSummarized = false, success = true,
        filesChanged = listOf("src/page.html", "notes.md"))

    @Test
    fun onlyACompleteCleanCheckOfLatestEditsCanFinish() {
        policy.observe(write, result)
        val check = requireNotNull(policy.check(true, true))
        assertFalse(policy.canFinish)
        policy.observe(check, result.copy(content = "CLEAN: ok", filesChanged = emptyList()))
        assertTrue(policy.canFinish)
        policy.observe(write, result)
        assertFalse(policy.canFinish)
        policy.observe(check, result.copy(content = "ERRORS: failed", filesChanged = emptyList()))
        assertFalse(policy.canFinish)
    }

    @Test
    fun mediumIsTheProviderIndependentDefaultAndExplicitOverridesWin() {
        val key = ConfigKeys.EXECUTION_PROFILE
        assertEquals("medium", key.default)
        assertEquals("medium", key.parser("auto"))
        for (profile in listOf("small", "off", "large", "verify")) {
            assertEquals(profile, key.parser(profile))
        }
        assertTrue(policy.offered("ask_user"))
    }

    @Test
    fun expansionStaysWithinAvailableTools() {
        val tools = listOf("code_editing", "advance_code_editing", "run_code", "view_diff")
        val initial = tools.filter(policy::offered)
        assertFalse("run_code" in initial)
        policy.observe(write, result)
        policy.observe(write, result.copy(success = false, filesChanged = emptyList()))
        assertEquals(initial, tools.filter(policy::offered))
        val call = write.copy(arguments = """{"path":"file","edit_description":"add a method"}""")
        assertEquals("advance_code_editing", policy.route(call).name)
        val exact = write.copy(name = "advance_code_editing", arguments = """{"path":"file","old_string":"a","new_string":"b"}""")
        assertEquals("code_editing", policy.route(exact).name)
        val ambiguous = write.copy(arguments = """{"path":"file","edit_description":"rewrite","new_string":"b"}""")
        assertEquals(ambiguous, policy.route(ambiguous))
        assertTrue(policy.requestMore("REQUEST_MORE_TOOLS"))
        assertEquals(tools, tools.filter(policy::offered))
        assertFalse(policy.requestMore("REQUEST_MORE_TOOLS"))
    }

    @Test
    fun checkOnlyDirtySourcesAndRetainErrorsUntilSuccessfulRecheck() {
        policy.observe(write, result)
        assertNull(policy.check(false, true))
        val check = assertNotNull(policy.check(true, false))
        assertTrue(check.arguments.contains("page.html"))
        assertFalse(check.arguments.contains("notes.md"))
        assertTrue(check.arguments.contains("\"compiler\":false"))
        policy.observe(check, result.copy(filesChanged = emptyList(), content = "ERRORS: 1 problem"))
        assertTrue(policy.hasErrors)
        assertNull(policy.check(true, true))
        policy.observe(write, result)
        policy.observe(assertNotNull(policy.check(true, true)), result.copy(filesChanged = emptyList(), content = "CLEAN: ok"))
        assertFalse(policy.hasErrors)
        assertFalse(policy.partial)
    }

    @Test
    fun recoverOnlyOnceAndNeverRetryDenials() {
        assertTrue(policy.recover("read_file", emptyList()))
        assertFalse(policy.recover("read_file", emptyList()))
        val denied = result.copy(success = false, notPermitted = true, filesChanged = emptyList())
        val fresh = LocalExecution("medium", "")
        fresh.observe(write, result)
        fresh.observe(write, denied)
        assertFalse(fresh.recover("code_editing", listOf(denied)))
        assertNull(fresh.check(true, true))
    }
}

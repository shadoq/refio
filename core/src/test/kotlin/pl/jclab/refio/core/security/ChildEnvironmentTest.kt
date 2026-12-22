package pl.jclab.refio.core.security

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Processes the model starts inherit Refio's environment. Variables named like secrets are taken
 * out of it, so a command the model was talked into cannot print or send the user's keys.
 */
class ChildEnvironmentTest {

    private fun environment() = mutableMapOf(
        "PATH" to "/usr/bin:/bin",
        "HOME" to "/home/someone",
        "JAVA_HOME" to "/opt/jdk",
        "OPENAI_API_KEY" to "synthetic-1",
        "ANTHROPIC_API_KEY" to "synthetic-2",
        "GITHUB_TOKEN" to "synthetic-3",
        "AWS_SECRET_ACCESS_KEY" to "synthetic-4",
        "DB_PASSWORD" to "synthetic-5",
        "CLIENT_SECRET" to "synthetic-6",
        "my_service_api_key" to "synthetic-7",
    )

    @Test
    fun `api keys tokens secrets and passwords are removed`() {
        val env = environment()

        val removed = ChildEnvironment().scrub(env)

        assertEquals(
            setOf("PATH", "HOME", "JAVA_HOME"),
            env.keys,
        )
        assertEquals(
            listOf(
                "ANTHROPIC_API_KEY", "AWS_SECRET_ACCESS_KEY", "CLIENT_SECRET", "DB_PASSWORD",
                "GITHUB_TOKEN", "OPENAI_API_KEY", "my_service_api_key",
            ),
            removed,
        )
    }

    @Test
    fun `passthrough list keeps a named variable`() {
        val env = environment()

        val removed = ChildEnvironment { listOf("GITHUB_TOKEN", " db_password ") }.scrub(env)

        assertEquals("synthetic-3", env["GITHUB_TOKEN"])
        assertEquals("synthetic-5", env["DB_PASSWORD"], "names are compared without case and surrounding spaces")
        assertFalse("GITHUB_TOKEN" in removed)
        assertFalse("OPENAI_API_KEY" in env, "only the named variables pass")
    }

    @Test
    fun `ordinary variables are not mistaken for secrets`() {
        listOf("PATH", "HOME", "TOKENIZERS_PARALLELISM", "KEYBOARD_LAYOUT", "SSH_AUTH_SOCK", "GRADLE_USER_HOME", "TERM")
            .forEach { assertFalse(ChildEnvironment.looksLikeSecret(it), it) }
    }

    @Test
    fun `known provider names are secrets`() {
        listOf(
            "OPENAI_API_KEY", "ANTHROPIC_API_KEY", "GEMINI_API_KEY", "OPENROUTER_API_KEY", "ZAI_API_KEY",
            "GITHUB_TOKEN", "GH_TOKEN", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN", "NPM_TOKEN",
        ).forEach { assertTrue(ChildEnvironment.looksLikeSecret(it), it) }
    }
}

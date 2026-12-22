package pl.jclab.refio.core.services.context

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.nio.file.Files
import java.nio.file.Path

class ProjectInstructionsLoaderTest {

    private val loader = ProjectInstructionsLoader()

    @Test
    fun `loads refio agent md from project root`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val refioDir = projectRoot.resolve(".refio")
            Files.createDirectories(refioDir)
            Files.writeString(refioDir.resolve("agent.md"), "Use Kotlin conventions.\nPrefer data classes.")

            val result = loader.load(projectRoot)

            assertFalse(result.isEmpty)
            assertEquals(1, result.instructions.size)
            assertEquals("refio", result.instructions[0].source)
            assertTrue(result.instructions[0].content.contains("Kotlin conventions"))
            assertEquals(1, result.instructions[0].priority)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `loads AGENTS md from project root`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "# Project Rules\nAlways write tests.")

            val result = loader.load(projectRoot)

            assertFalse(result.isEmpty)
            assertEquals(1, result.instructions.size)
            assertEquals("AGENTS.md", result.instructions[0].source)
            assertTrue(result.instructions[0].content.contains("Always write tests"))
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `loads both refio agent md and AGENTS md with correct priority`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val refioDir = projectRoot.resolve(".refio")
            Files.createDirectories(refioDir)
            Files.writeString(refioDir.resolve("agent.md"), "Refio specific rules")
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Universal agent rules")

            val result = loader.load(projectRoot)

            assertEquals(2, result.instructions.size)
            assertEquals(1, result.instructions[0].priority) // .refio/agent.md first
            assertEquals(2, result.instructions[1].priority) // AGENTS.md second
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `loads cascading AGENTS md from subdirectory`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Root rules")
            val subDir = projectRoot.resolve("src/frontend")
            Files.createDirectories(subDir)
            Files.writeString(subDir.resolve("AGENTS.md"), "Frontend specific rules")

            val result = loader.load(projectRoot, workingDir = subDir)

            assertEquals(2, result.instructions.size)
            assertTrue(result.instructions.any { it.content.contains("Root rules") })
            assertTrue(result.instructions.any { it.content.contains("Frontend specific rules") })
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `returns empty when no instruction files exist`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val result = loader.load(projectRoot)
            assertTrue(result.isEmpty)
            assertEquals(0, result.instructions.size)
            assertEquals(0, result.rules.size)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `ignores blank instruction files`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "   \n  \n  ")

            val result = loader.load(projectRoot)
            assertTrue(result.isEmpty)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `truncates files exceeding max size`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val longContent = "x".repeat(5000)
            Files.writeString(projectRoot.resolve("AGENTS.md"), longContent)

            val result = loader.load(projectRoot)

            assertFalse(result.isEmpty)
            assertTrue(result.instructions[0].content.length <= 4100) // 4000 + truncation marker
            assertTrue(result.instructions[0].content.endsWith("(truncated)"))
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `caches results within TTL`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Initial content")

            val result1 = loader.load(projectRoot)
            // Modify file - should still return cached
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Modified content")
            val result2 = loader.load(projectRoot)

            // Should be same object (cached)
            assertEquals(result1.instructions[0].content, result2.instructions[0].content)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `invalidateCache clears cached results`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Initial content")
            loader.load(projectRoot)

            Files.writeString(projectRoot.resolve("AGENTS.md"), "Modified content")
            loader.invalidateCache()
            val result = loader.load(projectRoot)

            assertTrue(result.instructions[0].content.contains("Modified content"))
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }
}

class ProjectInstructionsRuleParsingTest {

    private val loader = ProjectInstructionsLoader()

    @Test
    fun `parses rule with full frontmatter`() {
        val content = """
            ---
            description: Kotlin coding style
            globs: "*.kt,*.kts"
            alwaysApply: false
            ---
            Use 4-space indentation.
            Prefer val over var.
        """.trimIndent()

        val rule = loader.parseRule("kotlin-style", content)

        assertNotNull(rule)
        assertEquals("kotlin-style", rule.name)
        assertEquals("Kotlin coding style", rule.description)
        assertEquals(listOf("*.kt", "*.kts"), rule.globs)
        assertFalse(rule.alwaysApply)
        assertTrue(rule.content.contains("4-space indentation"))
    }

    @Test
    fun `parses rule with alwaysApply true`() {
        val content = """
            ---
            description: Global rules
            alwaysApply: true
            ---
            Always write English comments.
        """.trimIndent()

        val rule = loader.parseRule("global", content)

        assertNotNull(rule)
        assertTrue(rule.alwaysApply)
        assertTrue(rule.globs.isEmpty())
    }

    @Test
    fun `treats rule without frontmatter as always-apply`() {
        val content = "Simple rule without frontmatter.\nAlways applies."

        val rule = loader.parseRule("simple", content)

        assertNotNull(rule)
        assertTrue(rule.alwaysApply)
        assertEquals("simple", rule.name)
    }

    @Test
    fun `returns null for frontmatter without body`() {
        val content = """
            ---
            description: Empty body rule
            ---
        """.trimIndent()

        val rule = loader.parseRule("empty", content)
        assertNull(rule)
    }

    @Test
    fun `parses quoted globs`() {
        val content = """
            ---
            globs: "src/**/*.tsx"
            ---
            React component rules.
        """.trimIndent()

        val rule = loader.parseRule("react", content)

        assertNotNull(rule)
        assertEquals(listOf("src/**/*.tsx"), rule.globs)
    }
}

class ProjectInstructionsRuleMatchingTest {

    private val loader = ProjectInstructionsLoader()

    @Test
    fun `alwaysApply rule is always included`() {
        val rule = ProjectInstructionsLoader.ConditionalRule(
            name = "global", description = "", globs = emptyList(),
            alwaysApply = true, content = "Global rule"
        )
        assertTrue(loader.shouldIncludeRule(rule, emptyList()))
        assertTrue(loader.shouldIncludeRule(rule, listOf("test.kt")))
    }

    @Test
    fun `glob rule matches active files`() {
        val rule = ProjectInstructionsLoader.ConditionalRule(
            name = "kotlin", description = "", globs = listOf("*.kt"),
            alwaysApply = false, content = "Kotlin rule"
        )
        assertTrue(loader.shouldIncludeRule(rule, listOf("main.kt")))
        assertFalse(loader.shouldIncludeRule(rule, listOf("Main.java")))
    }

    @Test
    fun `glob rule with no active files is not included`() {
        val rule = ProjectInstructionsLoader.ConditionalRule(
            name = "kotlin", description = "", globs = listOf("*.kt"),
            alwaysApply = false, content = "Kotlin rule"
        )
        assertFalse(loader.shouldIncludeRule(rule, emptyList()))
    }

    @Test
    fun `description-only rule is included`() {
        val rule = ProjectInstructionsLoader.ConditionalRule(
            name = "security", description = "Security review guidelines",
            globs = emptyList(), alwaysApply = false, content = "Check OWASP"
        )
        assertTrue(loader.shouldIncludeRule(rule, emptyList()))
    }

    @Test
    fun `rule with no description no globs not alwaysApply is excluded`() {
        val rule = ProjectInstructionsLoader.ConditionalRule(
            name = "manual", description = "", globs = emptyList(),
            alwaysApply = false, content = "Manual only"
        )
        assertFalse(loader.shouldIncludeRule(rule, emptyList()))
    }

    @Test
    fun `matchesAnyGlob handles double star pattern`() {
        assertTrue(loader.matchesAnyGlob("src/main/kotlin/App.kt", listOf("**/*.kt")))
        assertFalse(loader.matchesAnyGlob("src/main/kotlin/App.java", listOf("**/*.kt")))
    }

    @Test
    fun `matchesAnyGlob handles directory scoped pattern`() {
        assertTrue(loader.matchesAnyGlob("src/components/Button.tsx", listOf("src/components/**/*.tsx")))
        assertFalse(loader.matchesAnyGlob("src/services/Api.tsx", listOf("src/components/**/*.tsx")))
    }

    @Test
    fun `matchesAnyGlob handles simple extension`() {
        assertTrue(loader.matchesAnyGlob("test.py", listOf("*.py")))
        assertTrue(loader.matchesAnyGlob("src/deep/test.py", listOf("*.py")))
        assertFalse(loader.matchesAnyGlob("test.js", listOf("*.py")))
    }

    @Test
    fun `matchesAnyGlob handles multiple patterns`() {
        assertTrue(loader.matchesAnyGlob("App.kt", listOf("*.java", "*.kt")))
        assertTrue(loader.matchesAnyGlob("App.java", listOf("*.java", "*.kt")))
        assertFalse(loader.matchesAnyGlob("App.py", listOf("*.java", "*.kt")))
    }
}

class ProjectInstructionsConditionalRulesIntegrationTest {

    private val loader = ProjectInstructionsLoader()

    @Test
    fun `loads conditional rules from refio rules directory`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val rulesDir = projectRoot.resolve(".refio/rules")
            Files.createDirectories(rulesDir)

            Files.writeString(rulesDir.resolve("kotlin.md"), """
                ---
                description: Kotlin conventions
                globs: "*.kt"
                alwaysApply: false
                ---
                Use data classes for DTOs.
            """.trimIndent())

            Files.writeString(rulesDir.resolve("global.md"), """
                ---
                alwaysApply: true
                ---
                Write comments in English.
            """.trimIndent())

            // With kotlin file active — both rules should load
            val result = loader.load(projectRoot, activeFiles = listOf("main.kt"))

            assertEquals(2, result.rules.size)
            assertTrue(result.rules.any { it.name == "kotlin" })
            assertTrue(result.rules.any { it.name == "global" })
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `skips glob rules when no matching files active`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val rulesDir = projectRoot.resolve(".refio/rules")
            Files.createDirectories(rulesDir)

            Files.writeString(rulesDir.resolve("kotlin.md"), """
                ---
                globs: "*.kt"
                ---
                Kotlin specific rule.
            """.trimIndent())

            Files.writeString(rulesDir.resolve("always.md"), """
                ---
                alwaysApply: true
                ---
                Always active rule.
            """.trimIndent())

            // With Java file active — only always rule should load
            val result = loader.load(projectRoot, activeFiles = listOf("Main.java"))

            assertEquals(1, result.rules.size)
            assertEquals("always", result.rules[0].name)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `combines instructions and rules`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            Files.writeString(projectRoot.resolve("AGENTS.md"), "Project-wide instructions")

            val rulesDir = projectRoot.resolve(".refio/rules")
            Files.createDirectories(rulesDir)
            Files.writeString(rulesDir.resolve("style.md"), """
                ---
                alwaysApply: true
                ---
                Style guidelines.
            """.trimIndent())

            val result = loader.load(projectRoot)

            assertEquals(1, result.instructions.size)
            assertEquals(1, result.rules.size)
            assertTrue(result.totalChars > 0)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun `ignores non-md files in rules directory`() {
        val projectRoot = Files.createTempDirectory("refio-test")
        try {
            val rulesDir = projectRoot.resolve(".refio/rules")
            Files.createDirectories(rulesDir)
            Files.writeString(rulesDir.resolve("rule.md"), "---\nalwaysApply: true\n---\nValid rule.")
            Files.writeString(rulesDir.resolve("notes.txt"), "This should be ignored.")

            val result = loader.load(projectRoot)

            assertEquals(1, result.rules.size)
        } finally {
            projectRoot.toFile().deleteRecursively()
        }
    }
}

/**
 * Instructions that depend on the files the agent works on: glob rules and nested AGENTS.md files
 * load only when such a file is active, and they are kept apart from the instructions that hold for
 * the whole project, so the prompt part that is the same on every call stays the same.
 */
class ProjectInstructionsActivationTest {

    @org.junit.jupiter.api.io.TempDir
    lateinit var projectRoot: Path

    private val loader = ProjectInstructionsLoader()

    private fun write(relative: String, content: String) {
        val file = projectRoot.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun kotlinRule() = write(
        ".refio/rules/kotlin.md",
        "---\ndescription: Kotlin conventions\nglobs: \"src/**/*.kt\"\n---\nPrefer val over var."
    )

    @Test
    fun `glob rule activates when the agent reads a matching file`() {
        kotlinRule()

        val result = loader.load(projectRoot, activeFiles = listOf("src/main/App.kt"))

        assertEquals(listOf("kotlin"), result.activeRules.map { it.name })
        assertTrue(result.stableRules.isEmpty())
    }

    @Test
    fun `glob rule stays out when no matching file was touched`() {
        // A description does not switch a glob rule on: it waits for a file its globs name.
        kotlinRule()

        assertTrue(loader.load(projectRoot).rules.isEmpty())
        assertTrue(loader.load(projectRoot, activeFiles = listOf("README.md")).rules.isEmpty())
    }

    @Test
    fun `always apply rule stays in the stable part even with globs`() {
        write(".refio/rules/style.md", "---\nglobs: \"*.kt\"\nalwaysApply: true\n---\nEnglish comments.")

        val result = loader.load(projectRoot, activeFiles = listOf("App.kt"))

        assertEquals(listOf("style"), result.stableRules.map { it.name })
        assertTrue(result.activeRules.isEmpty())
    }

    @Test
    fun `nested AGENTS md loads when the agent edits a file in that folder`() {
        write("AGENTS.md", "Root rules")
        write("src/web/AGENTS.md", "Web rules")

        val result = loader.load(projectRoot, activeFiles = listOf("src/web/app.ts"))

        assertEquals(listOf("AGENTS.md"), result.stableInstructions.map { it.source })
        assertEquals(listOf("AGENTS.md (src/web)"), result.activeInstructions.map { it.source })
        assertEquals("Web rules", result.activeInstructions.single().content)
    }

    @Test
    fun `nested AGENTS md stays out when no file of that folder is active`() {
        write("AGENTS.md", "Root rules")
        write("src/web/AGENTS.md", "Web rules")

        val result = loader.load(projectRoot, activeFiles = listOf("src/api/server.ts"))

        assertTrue(result.activeInstructions.isEmpty())
    }

    @Test
    fun `nested AGENTS md of every active folder loads, outer folder first`() {
        write("src/AGENTS.md", "Src rules")
        write("src/web/AGENTS.md", "Web rules")
        write("tools/AGENTS.md", "Tools rules")

        val result = loader.load(projectRoot, activeFiles = listOf("src/web/app.ts", "tools/build.sh"))

        assertEquals(
            listOf("AGENTS.md (src)", "AGENTS.md (src/web)", "AGENTS.md (tools)"),
            result.activeInstructions.map { it.source }
        )
    }

    @Test
    fun `active file outside the project loads no instructions from there`() {
        val outside = Files.createTempDirectory("refio-outside")
        try {
            Files.writeString(outside.resolve("AGENTS.md"), "Outside rules")

            val result = loader.load(projectRoot, activeFiles = listOf(outside.resolve("x.kt").toString()))

            assertTrue(result.activeInstructions.isEmpty())
        } finally {
            outside.toFile().deleteRecursively()
        }
    }

    @Test
    fun `CLAUDE md is the fallback when AGENTS md is missing`() {
        write("CLAUDE.md", "Claude rules")
        write("src/web/CLAUDE.md", "Claude web rules")

        val result = loader.load(projectRoot, activeFiles = listOf("src/web/app.ts"))

        assertEquals(listOf("CLAUDE.md"), result.stableInstructions.map { it.source })
        assertEquals("Claude rules", result.stableInstructions.single().content)
        assertEquals(listOf("CLAUDE.md (src/web)"), result.activeInstructions.map { it.source })
    }

    @Test
    fun `CLAUDE md that only imports AGENTS md does not duplicate it`() {
        write("AGENTS.md", "Root rules")
        write("CLAUDE.md", "@AGENTS.md")

        val result = loader.load(projectRoot)

        assertEquals(listOf("AGENTS.md"), result.instructions.map { it.source })
        assertEquals(1, Regex("Root rules").findAll(result.instructions.joinToString { it.content }).count())
    }

    @Test
    fun `file imported by the refio agent file is not loaded a second time`() {
        write(".refio/agent.md", "Refio rules\n@../AGENTS.md")  // imports resolve against the importing file
        write("AGENTS.md", "Root rules")

        val result = loader.load(projectRoot)

        assertEquals(listOf("refio"), result.instructions.map { it.source })
        assertEquals("Refio rules\nRoot rules", result.instructions.single().content)
    }

    @Test
    fun `import is expanded relative to the importing file`() {
        write("AGENTS.md", "Read @docs/guide.md first.")
        write("docs/guide.md", "Guide: @style.md")
        write("docs/style.md", "Use tabs.")

        val content = loader.load(projectRoot).instructions.single().content

        assertEquals("Read Guide: Use tabs. first.", content)
    }

    @Test
    fun `import outside the project is skipped`() {
        val outside = Files.createTempDirectory("refio-outside")
        try {
            Files.writeString(outside.resolve("notes.md"), "OUTSIDE-TEXT")
            val absolute = outside.resolve("notes.md").toString()
            val relative = projectRoot.relativize(outside.resolve("notes.md")).toString().replace('\\', '/')
            write("AGENTS.md", "A @$absolute\nB @$relative\nC @~/notes.md")

            val content = loader.load(projectRoot).instructions.single().content

            assertFalse(content.contains("OUTSIDE-TEXT"))
            assertTrue(content.contains("A @$absolute"), content)
            assertTrue(content.contains("B @$relative"), content)
            assertTrue(content.contains("C @~/notes.md"), content)
        } finally {
            outside.toFile().deleteRecursively()
        }
    }

    @Test
    fun `only text instruction files are imported, never secrets or files the project hides from AI`() {
        write(".env", "API_KEY=synthetic-env-value")
        write("local.properties", "sdk.token=synthetic-props-value")
        write("config/key.pem", "synthetic-pem-value")
        write("private/plan.md", "synthetic-hidden-plan")
        write(".aiignore", "private/")
        write("docs/style.md", "Use tabs.")
        write("AGENTS.md", "A @.env\nB @local.properties\nC @config/key.pem\nD @private/plan.md\nE @docs/style.md")

        val content = loader.load(projectRoot).instructions.single().content

        listOf("synthetic-env-value", "synthetic-props-value", "synthetic-pem-value", "synthetic-hidden-plan")
            .forEach { assertFalse(content.contains(it), "$it must not reach the prompt: $content") }
        assertTrue(content.contains("A @.env"), content)
        assertTrue(content.contains("E Use tabs."), content)
    }

    @Test
    fun `import cycle stops`() {
        write("AGENTS.md", "@a.md")
        write("a.md", "A-TEXT @b.md")
        write("b.md", "B-TEXT @a.md")

        val content = loader.load(projectRoot).instructions.single().content

        assertEquals("A-TEXT B-TEXT @a.md", content)
    }

    @Test
    fun `imports stop after four levels`() {
        write("AGENTS.md", "@l1.md")
        write("l1.md", "L1 @l2.md")
        write("l2.md", "L2 @l3.md")
        write("l3.md", "L3 @l4.md")
        write("l4.md", "L4 @l5.md")
        write("l5.md", "L5")

        val content = loader.load(projectRoot).instructions.single().content

        assertEquals("L1 L2 L3 L4 @l5.md", content)
    }

    @Test
    fun `imports in code blocks, in backticks and in mail addresses stay as written`() {
        write("docs/style.md", "Use tabs.")
        val text = "Run `@docs/style.md` as is.\n```\n@docs/style.md\n```\nMail dev@docs/style.md"
        write("AGENTS.md", text)

        val content = loader.load(projectRoot).instructions.single().content

        assertEquals(text, content)
    }

    @Test
    fun `token naming no file stays as written`() {
        write("AGENTS.md", "Annotate with @Override and @param.")

        val content = loader.load(projectRoot).instructions.single().content

        assertEquals("Annotate with @Override and @param.", content)
    }
}

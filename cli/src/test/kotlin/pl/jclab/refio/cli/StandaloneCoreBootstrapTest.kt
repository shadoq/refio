package pl.jclab.refio.cli

import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Integration tests for StandaloneCoreBootstrap.
 *
 * Note: DatabaseFactory is a global singleton, so tests that call initialize()
 * share database state. We use a single test method for the full lifecycle
 * to avoid global state conflicts.
 */
class StandaloneCoreBootstrapTest {

    @Test
    fun `should throw if accessed before initialize`() {
        val tempDir = Files.createTempDirectory("refio-test-")
        try {
            val bootstrap = StandaloneCoreBootstrap(tempDir)
            assertFailsWith<IllegalStateException> {
                bootstrap.router
            }
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `should shutdown gracefully even without initialize`() {
        val tempDir = Files.createTempDirectory("refio-test-")
        try {
            val bootstrap = StandaloneCoreBootstrap(tempDir)
            // Should not throw
            bootstrap.shutdown()
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `should initialize and shutdown full lifecycle`() {
        val tempDir = Files.createTempDirectory("refio-test-")
        // A home of its own: starting the core migrates and compacts the database it opens, and a
        // test must never do that to the developer's real ~/.refio.
        val home = Files.createTempDirectory("refio-home-")
        pl.jclab.refio.core.config.RefioHome.override(home)
        try {
            val bootstrap = StandaloneCoreBootstrap(tempDir)

            // Initialize
            val router = bootstrap.initialize()
            assertNotNull(router)
            assertEquals(router, bootstrap.router)

            // .refio directory should be created in project root (for project-local config)
            val refioDir = tempDir.resolve(".refio").toFile()
            assertTrue(refioDir.exists(), ".refio directory should be created")

            // Database should be created in <refio home>/data/
            val dbFile = home.resolve("data/database.sqlite").toFile()
            assertTrue(dbFile.exists(), "database.sqlite should be created in <refio home>/data/")

            // Shutdown
            bootstrap.shutdown()
        } finally {
            pl.jclab.refio.core.config.RefioHome.override(null)
            tempDir.toFile().deleteRecursively()
            home.toFile().deleteRecursively()
        }
    }
}

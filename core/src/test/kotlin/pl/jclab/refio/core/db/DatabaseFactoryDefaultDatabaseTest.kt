package pl.jclab.refio.core.db

import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import pl.jclab.refio.testutil.TestDatabase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals

/**
 * Sessions, config and prompts are read and written in `transaction {}` blocks that name no
 * database, so the one [DatabaseFactory.init] opens has to be Exposed's default whatever was
 * connected before it.
 */
class DatabaseFactoryDefaultDatabaseTest {

    private val dir: Path = Files.createTempDirectory("refio-default-db-test")

    // The factory opens its database once per JVM, and another test class may have done it already.
    private val factoryState = listOf("initialized", "mainDatabase", "immediateDatabase").map { name ->
        DatabaseFactory::class.java.getDeclaredField(name).apply { isAccessible = true }
    }
    private lateinit var savedState: List<Any?>
    private val previousDefault = TransactionManager.defaultDatabase

    @BeforeEach
    fun setUp() {
        savedState = factoryState.map { it.get(DatabaseFactory) }
        factoryState.first().set(DatabaseFactory, false)
    }

    @AfterEach
    fun tearDown() {
        factoryState.zip(savedState).forEach { (field, value) -> field.set(DatabaseFactory, value) }
        RagDatabases.configure(null, null)
        TransactionManager.defaultDatabase = previousDefault
        // The factory keeps its connections open, and Windows does not delete an open file.
        Runtime.getRuntime().addShutdownHook(Thread { dir.toFile().deleteRecursively() })
    }

    @Test
    fun `the main database becomes the default even when another one was made the default before`() {
        TestDatabase.createTemporary(dir)
        val mainPath = dir.resolve("main.db").toString()

        DatabaseFactory.init(mainPath)

        assertEquals("jdbc:sqlite:$mainPath", transaction { db.url })
    }
}

package pl.jclab.refio.core.security.sandbox

import org.junit.jupiter.api.Test
import pl.jclab.refio.core.security.Confinement
import java.nio.file.Path
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** When a failed run of model code gets the note that the sandbox, not the runtime, said no. */
class SandboxDenialHintTest {

    private val project = Path.of("/work/project")
    private val confinement = Confinement(
        writableRoots = listOf(project, Path.of("/tmp/refio-run-1")),
        networkBlocked = true,
        backend = "bubblewrap",
    )

    @Test
    fun `read-only file system in a failed sandboxed run adds the sandbox note`() {
        val note = SandboxDenialHint.note(confinement, 1, "OSError: [Errno 30] Read-only file system: '/home/u/x'")

        assertNotNull(note)
        assertTrue(note.startsWith("[sandbox]"), note)
        assertTrue(note.contains(project.toString()), "the model needs to know where it may write: $note")
        assertTrue(note.contains("network is off"), note)
        assertTrue(note.contains("fetch_webpage"), "and what to use instead: $note")
    }

    @Test
    fun `a failed name lookup counts as a sandbox block too`() {
        assertNotNull(SandboxDenialHint.note(confinement, 6, "curl: (6) Could not resolve host: example.invalid"))
    }

    @Test
    fun `a successful run gets no note`() {
        assertNull(SandboxDenialHint.note(confinement, 0, "Permission denied for one file, handled"))
    }

    @Test
    fun `a failure without sandbox markers gets no note`() {
        assertNull(SandboxDenialHint.note(confinement, 1, "ZeroDivisionError: division by zero"))
    }

    @Test
    fun `a run outside the sandbox never gets the note`() {
        assertNull(SandboxDenialHint.note(null, 1, "Operation not permitted"))
    }

    @Test
    fun `removed protected entries are named, and nothing is said when none were`() {
        val note = SandboxDenialHint.removedEntriesNote(listOf(project.resolve(".idea")))

        assertNotNull(note)
        assertTrue(note.contains(".idea"), note)
        assertNull(SandboxDenialHint.removedEntriesNote(emptyList()))
    }
}

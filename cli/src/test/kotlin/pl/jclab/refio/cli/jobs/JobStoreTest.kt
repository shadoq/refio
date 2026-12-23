package pl.jclab.refio.cli.jobs

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import pl.jclab.refio.core.tools.PathSandbox
import java.nio.file.*

class JobStoreTest {
    @Test fun resultIsIsolatedAndConflictsPreserveLocalChanges(@TempDir temp: Path) {
        val home = pl.jclab.refio.core.config.RefioHome
        val old = home.resolve()
        home.override(temp.resolve("home"))
        try {
            val root = Files.createDirectory(temp.resolve("project")).toRealPath()
            val store = JobStore(root)
            store.git(root, "init")
            val path = root.resolve("file.txt")
            Files.writeString(path, "old\n")
            store.git(root, "add", "file.txt")
            store.git(root, "-c", "user.email=test@example.invalid", "-c", "user.name=Test",
                "commit", "--no-gpg-sign", "-m", "Initial")
            store.git(root, "config", "diff.noprefix", "true")
            store.git(root, "config", "status.showUntrackedFiles", "no")
            val id = store.enqueue("edit")
            val commands = JobCommand(root)
            Files.writeString(path, "mine\n")
            val worker = JobWorker(store, emptyMap()) { tree, _ ->
                check(Files.readString(tree.resolve("file.txt")).trim() == "old")
                Files.createDirectories(tree.resolve("dir"))
                Files.writeString(tree.resolve("dir/new.txt"), "added\n")
                Files.writeString(tree.resolve("file.txt"), "new\n")
                true
            }
            assertTrue(worker.runNext())
            assertFalse(worker.runNext())
            assertEquals("READY", store.read(id)["state"])
            val version = commands.run("diff", id).substringAfterLast(" --confirm ")
            assertEquals("CONFLICT", commands.run("apply", id, version))
            assertEquals("mine\n", Files.readString(path))
            store.git(root, "restore", "--", "file.txt")
            assertTrue(commands.run("apply", id, version).startsWith("Applied"))
            assertEquals("new", Files.readString(path).trim())
            assertEquals("added", Files.readString(root.resolve("dir/new.txt")).trim())
            assertEquals("APPLIED", store.read(id)["state"])
            val discard = commands.run("discard", id).substringAfterLast(" --confirm ")
            assertEquals("Discarded", commands.run("discard", id, discard))
            assertTrue(Files.notExists(store.file(id, "tree")))
            val failed = store.enqueue("failed")
            assertTrue(JobWorker(store, emptyMap()) { tree, _ ->
                Files.writeString(tree.resolve("untracked.txt"), "preserve")
                false
            }.runNext())
            val token = commands.run("discard", failed).substringAfterLast(" --confirm ")
            assertThrows(IllegalArgumentException::class.java) { commands.run("discard", failed, token) }
            assertEquals("preserve", Files.readString(store.file(failed, "tree").resolve("untracked.txt")))
            val done = store.locked("state") {
                val waiter = java.util.concurrent.CompletableFuture.supplyAsync { store.locked("state") { true } }
                Thread.sleep(100)
                assertFalse(waiter.isDone)
                waiter
            }
            assertTrue(done.get(5, java.util.concurrent.TimeUnit.SECONDS))
        } finally { home.override(old) }
    }

    @Test fun explicitNoTrustSkipsBuild(@TempDir temp: Path) {
        Files.writeString(temp.resolve("build.gradle"), "")
        assertEquals("Not run (untrusted)", JobVerification.check(temp, temp, temp.resolve("cancel"), false))
    }

    @Test fun onlyOrdinaryPathsCanBeApplied() {
        JobCommand.checkPath("src/a b.txt")
        for (path in listOf("../a", "src/.git/config", ".REFIO/config.yaml", "a:b", "/etc/passwd", "a\nb")) {
            assertThrows(IllegalArgumentException::class.java) { JobCommand.checkPath(path) }
        }
    }

    @Test fun restrictedTreeDoesNotAffectOtherRoots(@TempDir temp: Path) {
        val tree = Files.createDirectory(temp.resolve("tree"))
        val other = Files.createDirectory(temp.resolve("other"))
        val sandbox = PathSandbox(tree)
        PathSandbox.restrictBackgroundTree(tree).use {
            assertThrows(IllegalArgumentException::class.java) { sandbox.resolve(".git") }
            assertEquals(other.resolve(".git").toRealPathIfPresent(), PathSandbox(other).resolve(".git"))
            sandbox.resolve("file.txt")
        }
        sandbox.resolve(".git")
    }

    private fun Path.toRealPathIfPresent() = parent.toRealPath().resolve(fileName)
}

package dev.sdd.harness.vcs

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.testkit.FixtureProject
import kotlin.io.path.deleteIfExists
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import java.nio.file.Files
import java.nio.file.Path
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class ProcessGitRevisionSourceTest {
    @Test
    fun `capture does not refresh the Git index on a read only status query`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").writeText("changed after commit\n")
        val index = fixture.root.resolve(".git/index")
        val bytes = Files.readAllBytes(index)
        val modified = Files.getLastModifiedTime(index)

        val revision = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(listOf("tracked.txt"), revision.changedPaths)
        assertTrue(bytes.contentEquals(Files.readAllBytes(index)))
        assertEquals(modified, Files.getLastModifiedTime(index))
    }

    @Test
    fun `captures commit and changed paths from a real repository`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").writeText("changed\n")
        fixture.root.resolve("new.txt").writeText("new\n")

        val revision = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(fixture.headCommit, revision.commitId)
        assertEquals(listOf("new.txt", "tracked.txt"), revision.changedPaths)
        assertTrue(revision.snapshotHash.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `captures both paths of a renamed file`() {
        val fixture = FixtureProject.gitRepository()
        Files.move(fixture.root.resolve("tracked.txt"), fixture.root.resolve("renamed.txt"))
        fixture.stageAll()

        val result = ProcessGitRevisionSource().capture(fixture.root)

        assertEquals(
            listOf("renamed.txt", "tracked.txt"),
            (result as SddResult.Success).value.changedPaths,
        )
    }

    @Test
    fun `snapshot changes when content of an already dirty path changes`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").writeText("first dirty value\n")
        val first = success(ProcessGitRevisionSource().capture(fixture.root))

        fixture.root.resolve("tracked.txt").writeText("second dirty value\n")
        val second = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(first.changedPaths, second.changedPaths)
        assertNotEquals(first.snapshotHash, second.snapshotHash)
    }

    @Test
    fun `snapshot is deterministic and a lowercase sha256 value`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").writeText("dirty\n")

        val first = success(ProcessGitRevisionSource().capture(fixture.root))
        val second = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(first.snapshotHash, second.snapshotHash)
        assertTrue(first.snapshotHash.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `snapshot includes staged rename paths`() {
        val fixture = FixtureProject.gitRepository()
        Files.move(fixture.root.resolve("tracked.txt"), fixture.root.resolve("renamed.txt"))
        fixture.stageAll()

        val revision = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(listOf("renamed.txt", "tracked.txt"), revision.changedPaths)
        assertTrue(revision.snapshotHash.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `snapshot represents a staged deletion`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").deleteIfExists()
        fixture.stageAll()

        val revision = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(listOf("tracked.txt"), revision.changedPaths)
        assertEquals(
            sha256("COMMIT\u0000${fixture.headCommit}\u0000D \u0000tracked.txt\u0000DELETED"),
            revision.snapshotHash,
        )
    }

    @Test
    fun `snapshot changes when untracked content changes`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("new.txt").writeText("first value\n")
        val first = success(ProcessGitRevisionSource().capture(fixture.root))

        fixture.root.resolve("new.txt").writeText("second value\n")
        val second = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(first.changedPaths, second.changedPaths)
        assertNotEquals(first.snapshotHash, second.snapshotHash)
    }

    @Test
    fun `snapshot ignores runtime files`() {
        val fixture = FixtureProject.gitRepository()
        val before = success(ProcessGitRevisionSource().capture(fixture.root))
        fixture.root.resolve(".sdd/runtime/transient.txt").also { Files.createDirectories(it.parent) }.writeText("runtime\n")

        val after = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(before, after)
    }

    @Test
    fun `snapshot ignores durable authoring state metadata but includes intake`() {
        val fixture = FixtureProject.gitRepository()
        val intake = fixture.root.resolve(".sdd/changes/add-cache/intake.md")
        Files.createDirectories(intake.parent)
        intake.writeText("Goal\n")
        val before = success(ProcessGitRevisionSource().capture(fixture.root))
        intake.parent.resolve("authoring-state.json").writeText("{\"revision\":1}\n")
        val after = success(ProcessGitRevisionSource().capture(fixture.root))
        assertEquals(before, after)
        assertTrue(".sdd/changes/add-cache/intake.md" in after.changedPaths)
    }

    @Test
    fun `snapshot changes when a path status changes from untracked to staged`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("new.txt").writeText("same bytes\n")
        val untracked = success(ProcessGitRevisionSource().capture(fixture.root))

        fixture.stageAll()
        val staged = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(untracked.changedPaths, staged.changedPaths)
        assertNotEquals(untracked.snapshotHash, staged.snapshotHash)
    }

    @Test
    fun `snapshot hashes symlink target text without following the referent`() {
        val fixture = FixtureProject.gitRepository()
        val referent = createTempDirectory("sdd-git-referent").resolve("outside.txt")
            .also { it.writeText("first referent bytes\n") }
        val link = fixture.root.resolve("linked.txt")
        Files.createSymbolicLink(link, referent)
        val first = success(ProcessGitRevisionSource().capture(fixture.root))

        referent.writeText("second referent bytes\n")
        val afterReferentChange = success(ProcessGitRevisionSource().capture(fixture.root))

        Files.delete(link)
        Files.createSymbolicLink(link, Path.of("missing-target"))
        val dangling = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(first, afterReferentChange)
        assertEquals(first.changedPaths, dangling.changedPaths)
        assertNotEquals(first.snapshotHash, dangling.snapshotHash)
        assertTrue(dangling.snapshotHash.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `snapshot supports dirty paths containing spaces and newlines`() {
        val fixture = FixtureProject.gitRepository()
        val path = "new file with space\nand newline.txt"
        fixture.root.resolve(path).writeText("dirty\n")

        val first = success(ProcessGitRevisionSource().capture(fixture.root))
        val second = success(ProcessGitRevisionSource().capture(fixture.root))

        assertEquals(listOf(path), first.changedPaths)
        assertEquals(first.snapshotHash, second.snapshotHash)
        assertTrue(first.snapshotHash.matches(Regex("[0-9a-f]{64}")))
    }

    private fun success(result: SddResult<RepositoryRevision>): RepositoryRevision =
        (result as SddResult.Success).value

    private fun sha256(content: String): String = MessageDigest.getInstance("SHA-256")
        .digest(content.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

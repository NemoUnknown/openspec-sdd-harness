package dev.sdd.harness.vcs

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.testkit.FixtureProject
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import java.nio.file.Files

class ProcessGitRevisionSourceTest {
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
        assertTrue(revision.snapshotHash.matches(Regex("[0-9a-f]{64}")))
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

    private fun success(result: SddResult<RepositoryRevision>): RepositoryRevision =
        (result as SddResult.Success).value
}

package dev.sdd.harness.vcs

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.testkit.FixtureProject
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import java.nio.file.Files

class ProcessGitRevisionSourceTest {
    @Test
    fun `captures commit and changed paths from a real repository`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("tracked.txt").writeText("changed\n")
        fixture.root.resolve("new.txt").writeText("new\n")

        val result = ProcessGitRevisionSource().capture(fixture.root)

        assertEquals(
            SddResult.Success(
                RepositoryRevision(
                    commitId = fixture.headCommit,
                    changedPaths = listOf("new.txt", "tracked.txt"),
                ),
            ),
            result,
        )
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
}

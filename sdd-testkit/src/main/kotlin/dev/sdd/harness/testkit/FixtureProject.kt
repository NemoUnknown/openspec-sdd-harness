package dev.sdd.harness.testkit

import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText

public data class FixtureProject(
    val root: Path,
    val headCommit: String,
) {
    public fun stageAll(): Unit {
        runGit(root, "add", "--all")
    }

    public companion object {
        public fun gitRepository(): FixtureProject {
            val root = createTempDirectory("sdd-git-fixture")
            runGit(root, "init")
            runGit(root, "config", "user.email", "fixture@example.invalid")
            runGit(root, "config", "user.name", "SDD Fixture")
            root.resolve("tracked.txt").writeText("initial\n")
            runGit(root, "add", "tracked.txt")
            runGit(root, "commit", "-m", "fixture baseline")
            return FixtureProject(root, runGit(root, "rev-parse", "HEAD").trim())
        }

    }
}

private fun runGit(root: Path, vararg arguments: String): String {
    val process = ProcessBuilder(listOf("git", "-C", root.toString()) + arguments)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.readAllBytes().toString(StandardCharsets.UTF_8)
    check(process.waitFor() == 0) { "git fixture command failed: $output" }
    return output
}

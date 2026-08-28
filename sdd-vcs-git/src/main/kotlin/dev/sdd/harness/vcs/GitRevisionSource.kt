package dev.sdd.harness.vcs

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.charset.StandardCharsets
import java.nio.file.Path

public interface RevisionSource {
    public fun capture(root: Path): SddResult<RepositoryRevision>
}

public class ProcessGitRevisionSource : RevisionSource {
    override fun capture(root: Path): SddResult<RepositoryRevision> {
        val head = execute(root, listOf("rev-parse", "HEAD"))
        if (head is CommandResult.Failure) return head.asSddFailure()

        val status = execute(root, listOf("status", "--porcelain=v1", "-z", "--untracked-files=all"))
        if (status is CommandResult.Failure) return status.asSddFailure()

        val changedPaths = parseChangedPaths((status as CommandResult.Success).output)

        return SddResult.Success(
            RepositoryRevision(
                commitId = (head as CommandResult.Success).output.trim(),
                changedPaths = changedPaths,
            ),
        )
    }

    private fun parseChangedPaths(output: String): List<String> {
        val records = output.split('\u0000').filter { it.isNotEmpty() }
        val paths = mutableListOf<String>()
        var index = 0
        while (index < records.size) {
            val record = records[index]
            if (record.length >= 4) {
                val status = record.substring(0, 2)
                paths += record.substring(3)
                if (('R' in status || 'C' in status) && index + 1 < records.size) {
                    paths += records[++index]
                }
            }
            index++
        }
        return paths.sorted()
    }

    private fun execute(root: Path, arguments: List<String>): CommandResult {
        return try {
            val process = ProcessBuilder(listOf("git", "-C", root.toString()) + arguments).start()
            val stdout = process.inputStream.readAllBytes().toString(StandardCharsets.UTF_8)
            val stderr = process.errorStream.readAllBytes().toString(StandardCharsets.UTF_8)
            val exitCode = process.waitFor()
            if (exitCode == 0) CommandResult.Success(stdout) else CommandResult.Failure(stderr.trim())
        } catch (error: Exception) {
            CommandResult.Failure(error.message ?: error::class.simpleName.orEmpty())
        }
    }

    private sealed interface CommandResult {
        data class Success(val output: String) : CommandResult
        data class Failure(val message: String) : CommandResult {
            fun asSddFailure(): SddResult.Failure = SddResult.Failure(
                SddFailure(FailureCode.IO_FAILURE, "Git command failed: $message"),
            )
        }
    }
}

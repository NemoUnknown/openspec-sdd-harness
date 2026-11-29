package dev.sdd.harness.vcs

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

public interface RevisionSource {
    public fun capture(root: Path): SddResult<RepositoryRevision>
}

public class ProcessGitRevisionSource : RevisionSource {
    override fun capture(root: Path): SddResult<RepositoryRevision> {
        val head = execute(root, listOf("rev-parse", "HEAD"))
        if (head is CommandResult.Failure) return head.asSddFailure()

        val status = execute(root, listOf("status", "--porcelain=v1", "-z", "--untracked-files=all"))
        if (status is CommandResult.Failure) return status.asSddFailure()

        val entries = parseStatusEntries((status as CommandResult.Success).output)
        val commitId = (head as CommandResult.Success).output.trim()

        return SddResult.Success(
            RepositoryRevision(
                commitId = commitId,
                changedPaths = entries.flatMap { it.paths }.sorted(),
                snapshotHash = snapshotHash(commitId, entries, root),
            ),
        )
    }

    private fun parseStatusEntries(output: String): List<StatusEntry> {
        val records = output.split('\u0000').filter { it.isNotEmpty() }
        val entries = mutableListOf<StatusEntry>()
        var index = 0
        while (index < records.size) {
            val record = records[index]
            if (record.length >= 4) {
                val status = record.substring(0, 2)
                val paths = mutableListOf(record.substring(3))
                if (('R' in status || 'C' in status) && index + 1 < records.size) {
                    paths += records[++index]
                }
                val relevantPaths = paths.filterNot(::isRuntimePath)
                if (relevantPaths.isNotEmpty()) {
                    entries += StatusEntry(status, relevantPaths)
                }
            }
            index++
        }
        return entries
    }

    private fun snapshotHash(commitId: String, entries: List<StatusEntry>, root: Path): String {
        val records = entries.flatMap { entry ->
            entry.paths.map { path -> canonicalRecord(entry.status, path, root) }
        }
        val canonical = (listOf("COMMIT\u0000$commitId") + records.sorted()).joinToString("\u0000")
        return sha256(canonical.toByteArray(StandardCharsets.UTF_8))
    }

    private fun canonicalRecord(status: String, path: String, root: Path): String {
        val normalizedPath = normalizedPath(path)
        val target = root.resolve(normalizedPath).normalize()
        val contentHash = when {
            Files.notExists(target, LinkOption.NOFOLLOW_LINKS) -> "DELETED"
            Files.isSymbolicLink(target) -> sha256(
                Files.readSymbolicLink(target).toString().toByteArray(StandardCharsets.UTF_8),
            )
            else -> sha256(Files.readAllBytes(target))
        }
        return "$status\u0000$normalizedPath\u0000$contentHash"
    }

    private fun isRuntimePath(path: String): Boolean {
        val normalizedPath = normalizedPath(path)
        if (normalizedPath == ".sdd/runtime" || normalizedPath.startsWith(".sdd/runtime/")) return true
        val parts = normalizedPath.split('/')
        return parts.size == 4 && parts[0] == ".sdd" && parts[1] == "changes" && parts[2].isNotBlank() && parts[3] == "authoring-state.json"
    }

    private fun normalizedPath(path: String): String = Path.of(path)
        .normalize()
        .joinToString("/") { it.toString() }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun execute(root: Path, arguments: List<String>): CommandResult {
        return try {
            val builder = ProcessBuilder(listOf("git", "-C", root.toString()) + arguments)
            builder.environment()["GIT_OPTIONAL_LOCKS"] = "0"
            val process = builder.start()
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

    private data class StatusEntry(val status: String, val paths: List<String>)
}

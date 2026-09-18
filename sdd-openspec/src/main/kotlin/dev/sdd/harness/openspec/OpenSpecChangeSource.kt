package dev.sdd.harness.openspec

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

public interface ChangeSource {
    public fun load(root: Path, changeId: ChangeId): SddResult<ChangeBundle>
}

public data class ChangeBundle(
    val id: ChangeId,
    val directory: Path,
    val artifacts: List<ChangeArtifact>,
)

public data class ChangeArtifact(
    val path: Path,
    val hash: ArtifactHash,
)

public class FileOpenSpecChangeSource : ChangeSource {
    override fun load(root: Path, changeId: ChangeId): SddResult<ChangeBundle> {
        val changesDirectory = root.resolve("openspec/changes").toAbsolutePath().normalize()
        val changeDirectory = changesDirectory.resolve(changeId.value).normalize()
        val lexicallyContained = changeDirectory.startsWith(changesDirectory)
        val physicallyContained = runCatching {
            changeDirectory.toRealPath().startsWith(changesDirectory.toRealPath())
        }.getOrDefault(false)
        if (!lexicallyContained || !Files.isDirectory(changeDirectory) || !physicallyContained) {
            return SddResult.Failure(
                SddFailure(
                    FailureCode.CHANGE_NOT_FOUND,
                    "OpenSpec change '${changeId.value}' was not found",
                ),
            )
        }

        val artifacts = Files.walk(changeDirectory).use { paths ->
            paths
                .filter { Files.isRegularFile(it) }
                .filter { file ->
                    val relative = changeDirectory.relativize(file)
                    relative == Path.of(".openspec.yaml") ||
                        relative.none { segment -> segment.toString().startsWith(".") }
                }
                .map { file ->
                    val relative = changeDirectory.relativize(file)
                    ChangeArtifact(relative, ArtifactHash(sha256(Files.readAllBytes(file))))
                }
                .sorted(compareBy { it.path.joinToString("/") })
                .toList()
        }

        return SddResult.Success(ChangeBundle(changeId, changeDirectory, artifacts))
    }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { byte -> "%02x".format(byte) }
}

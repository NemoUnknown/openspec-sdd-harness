package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.PromotionFiles
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.openspec.ChangeBundle
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** Runtime freshness boundary for the current published proposal; the durable revision remains authoritative. */
internal class AuthoringFreshnessStore {
    fun load(root: Path, changeId: ChangeId): SddResult<AuthoringFreshness?> = try {
        val path = path(root, changeId)
        if (!Files.exists(path, NOFOLLOW_LINKS)) SddResult.Success(null)
        else {
            val bytes = PromotionFiles.bytes(root, path, 65_536)
            val record = JSON.decodeFromString<AuthoringFreshnessJson>(bytes.decodeToString(throwOnInvalidSequence = true))
            require(record.formatVersion in 1..2 && record.changeId == changeId.value &&
                RuntimeIdentifierPolicy.isValid(record.executionId) && record.repositorySnapshot.matches(HASH) &&
                record.inputs.map { it.path } == record.inputs.map { it.path }.distinct().sorted() &&
                record.inputs.all { it.hash.matches(HASH) } &&
                record.changedPaths == record.changedPaths.distinct().sorted() &&
                record.outsideHashes.map { it.path } == record.outsideHashes.map { it.path }.distinct().sorted() &&
                record.outsideHashes.all { it.hash.matches(HASH) })
            SddResult.Success(AuthoringFreshness(ExecutionId(record.executionId), record.commitId, record.repositorySnapshot,
                record.inputs.map { it.path to it.hash }, record.changedPaths,
                record.outsideHashes.map { it.path to it.hash }))
        }
    } catch (_: Exception) { failure(FailureCode.RUNTIME_DATA_INVALID, "Authoring freshness record is invalid") }

    fun save(root: Path, changeId: ChangeId, record: AuthoringFreshness): SddResult<Unit> = try {
        val path = path(root, changeId)
        PromotionFiles.directories(root, path.parent)
        val document = AuthoringFreshnessJson(2, changeId.value, record.executionId.value, record.commitId,
            record.repositorySnapshot, record.inputs.map { AuthoringInputJson(it.first, it.second) },
            record.changedPaths, record.outsideHashes.map { AuthoringInputJson(it.first, it.second) })
        val temporary = path.resolveSibling(".${changeId.value}-${UUID.randomUUID()}.tmp")
        try {
            Files.writeString(temporary, JSON.encodeToString(document) + "\n", CREATE_NEW)
            PromotionFiles.checked(root, path)
            Files.move(temporary, path, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
        SddResult.Success(Unit)
    } catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not save authoring freshness record") }

    fun capture(root: Path, executionId: ExecutionId, revision: RepositoryRevision, bundle: ChangeBundle): AuthoringFreshness =
        AuthoringFreshness(executionId, revision.commitId, revision.snapshotHash,
            bundle.artifacts.map { it.path.joinToString("/") to it.hash.value }.sortedBy { it.first },
            revision.changedPaths, outsideHashes(root, bundle.id, revision.changedPaths))

    private fun outsideHashes(root: Path, changeId: ChangeId, paths: List<String>): List<Pair<String, String>> = paths
        .filterNot { it.startsWith("openspec/changes/${changeId.value}/") }
        .map { path ->
            val file = PromotionFiles.checked(root, root.resolve(path))
            path to if (Files.exists(file, NOFOLLOW_LINKS)) authoringHash(PromotionFiles.bytes(root, file))
                else authoringHash("DELETED".encodeToByteArray())
        }.sortedBy { it.first }

    private fun path(root: Path, changeId: ChangeId): Path {
        require(RuntimeIdentifierPolicy.isValid(changeId.value))
        return PromotionFiles.checked(root, root.resolve(".sdd/runtime/authoring-freshness/${changeId.value}.json"))
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))
    private companion object {
        val HASH = Regex("[0-9a-f]{64}")
        val JSON = Json { ignoreUnknownKeys = false; isLenient = false }
    }
}

internal data class AuthoringFreshness(
    val executionId: ExecutionId,
    val commitId: String,
    val repositorySnapshot: String,
    val inputs: List<Pair<String, String>>,
    val changedPaths: List<String> = emptyList(),
    val outsideHashes: List<Pair<String, String>> = emptyList(),
) {
    fun matches(executionId: ExecutionId, revision: RepositoryRevision, bundle: ChangeBundle): Boolean =
        this.executionId == executionId && commitId == revision.commitId && repositorySnapshot == revision.snapshotHash &&
            inputs == bundle.artifacts.map { it.path.joinToString("/") to it.hash.value }.sortedBy { it.first }

    fun onlyChangeInputsDiffer(root: Path, changeId: ChangeId, revision: RepositoryRevision, bundle: ChangeBundle): Boolean =
        commitId == revision.commitId && inputs != bundle.artifacts.map { it.path.joinToString("/") to it.hash.value }.sortedBy { it.first } &&
            changedPaths.filterNot { it.startsWith("openspec/changes/${changeId.value}/") } ==
                revision.changedPaths.filterNot { it.startsWith("openspec/changes/${changeId.value}/") } &&
            outsideHashes == revision.changedPaths.filterNot { it.startsWith("openspec/changes/${changeId.value}/") }
                .map { path ->
                    val file = PromotionFiles.checked(root, root.resolve(path))
                    path to if (Files.exists(file, NOFOLLOW_LINKS)) authoringHash(PromotionFiles.bytes(root, file))
                        else authoringHash("DELETED".encodeToByteArray())
                }.sortedBy { it.first }
}

@Serializable private data class AuthoringFreshnessJson(
    val formatVersion: Int,
    val changeId: String,
    val executionId: String,
    val commitId: String,
    val repositorySnapshot: String,
    val inputs: List<AuthoringInputJson>,
    val changedPaths: List<String> = emptyList(),
    val outsideHashes: List<AuthoringInputJson> = emptyList(),
)
@Serializable private data class AuthoringInputJson(val path: String, val hash: String)

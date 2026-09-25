package dev.sdd.harness.cli.runtime

import dev.sdd.harness.cli.application.StartPhase
import dev.sdd.harness.cli.application.StartReceipt
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class StartReceiptJson(
    val formatVersion: Int,
    val changeId: String,
    val schemaName: String,
    val goalHash: String,
    val graphHash: String?,
    val expectedScaffold: List<StartBindingJson>,
    val phase: String,
)

@Serializable private data class StartBindingJson(val path: String, val hash: String)

internal class StartReceiptStore {
    fun load(root: Path, changeId: ChangeId): SddResult<StartReceipt?> {
        val directory = when (val result = directory(root, create = false)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(null)
        }
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return invalid()
        val path = directory.resolve("${changeId.value}.json")
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return SddResult.Success(null)
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return invalid()
        return try {
            val value = JSON.decodeFromString<StartReceiptJson>(Files.readString(path))
            if (value.formatVersion != 1 || value.changeId != changeId.value ||
                !RuntimeIdentifierPolicy.isValid(value.schemaName) ||
                !HASH.matches(value.goalHash) ||
                (value.graphHash != null && !HASH.matches(value.graphHash)) ||
                value.expectedScaffold.any { !HASH.matches(it.hash) || !safeRelative(it.path) }
            ) return invalid()
            SddResult.Success(StartReceipt(
                value.formatVersion, changeId, value.schemaName, ArtifactHash(value.goalHash),
                value.graphHash?.let(::ArtifactHash),
                value.expectedScaffold.map { ContentBinding(it.path, ArtifactHash(it.hash)) },
                StartPhase.valueOf(value.phase),
            ))
        } catch (_: Exception) { invalid() }
    }

    fun save(root: Path, receipt: StartReceipt): SddResult<Unit> {
        if (!RuntimeIdentifierPolicy.isValid(receipt.changeId.value)) return invalid()
        val directory = when (val result = directory(root, create = true)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value!!
        }
        val target = directory.resolve("${receipt.changeId.value}.json")
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) return invalid()
        val temporary = directory.resolve(".${receipt.changeId.value}.${UUID.randomUUID()}.tmp")
        return try {
            val document = StartReceiptJson(
                receipt.formatVersion, receipt.changeId.value, receipt.schemaName,
                receipt.goalHash.value, receipt.graphHash?.value,
                receipt.expectedScaffold.map { StartBindingJson(it.path, it.hash.value) }, receipt.phase.name,
            )
            Files.writeString(temporary, JSON.encodeToString(document) + "\n", StandardOpenOption.CREATE_NEW)
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            SddResult.Success(Unit)
        } catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not save start receipt") }
        finally { runCatching { Files.deleteIfExists(temporary) } }
    }

    fun delete(root: Path, changeId: ChangeId): SddResult<Unit> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return invalid()
        val directory = when (val result = directory(root, create = false)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(Unit)
        }
        val target = directory.resolve("${changeId.value}.json")
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) return invalid()
        return try {
            Files.deleteIfExists(target)
            SddResult.Success(Unit)
        } catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not delete start receipt") }
    }

    private fun directory(root: Path, create: Boolean): SddResult<Path?> {
        val base = root.toAbsolutePath().normalize()
        if (Files.isSymbolicLink(base) || !Files.isDirectory(base, LinkOption.NOFOLLOW_LINKS)) return invalid()
        var current = base
        for (part in listOf(".sdd", "runtime", "start")) {
            current = current.resolve(part)
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (!create) return SddResult.Success(null)
                try { Files.createDirectory(current) } catch (_: java.nio.file.FileAlreadyExistsException) { }
                catch (_: Exception) { return failure(FailureCode.IO_FAILURE, "Could not create start receipt directory") }
            }
            if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(current)) return invalid()
        }
        return SddResult.Success(current)
    }

    private fun safeRelative(value: String): Boolean = runCatching {
        val path = Path.of(value)
        !path.isAbsolute && path.iterator().hasNext() && path.none { it.toString() == ".." || it.toString() == "." }
    }.getOrDefault(false)

    private fun invalid(): SddResult.Failure = failure(FailureCode.RUNTIME_DATA_INVALID, "Invalid start receipt")
    private fun failure(code: FailureCode, message: String) = SddResult.Failure(SddFailure(code, message))

    private companion object {
        val HASH = Regex("[0-9a-f]{64}")
        val JSON = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    }
}

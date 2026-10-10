package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal class PromotionProblem(val code: FailureCode) : RuntimeException()

internal fun <T> promotionAttempt(block: () -> T): SddResult<T> = try {
    SddResult.Success(block())
} catch (error: PromotionProblem) {
    SddResult.Failure(SddFailure(error.code, "Promotion refused; verify request, contained paths and recorded file hashes"))
} catch (_: Exception) {
    SddResult.Failure(SddFailure(FailureCode.IO_FAILURE, "Could not persist authoring promotion"))
}

internal fun <T> SddResult<T>.promotionValue(): T = when (this) {
    is SddResult.Success -> value
    is SddResult.Failure -> throw PromotionProblem(failure.code)
}

/** Local publication primitives; callers hold the per-change mutation lock. */
internal object PromotionFiles {
    val hashPattern = Regex("[0-9a-f]{64}")
    fun relative(value: String): Path {
        val path = Path.of(value)
        check(value.isNotBlank() && '\\' !in value && !Regex("^[A-Za-z]:").containsMatchIn(value))
        check(!path.isAbsolute && path.none { it.toString() == "." || it.toString() == ".." })
        check(path.normalize().joinToString("/") == value)
        return path
    }
    fun checked(root: Path, target: Path): Path {
        val base = root.toAbsolutePath().normalize()
        check(!Files.isSymbolicLink(base) && Files.isDirectory(base, NOFOLLOW_LINKS))
        val path = target.toAbsolutePath().normalize()
        check(path.startsWith(base))
        var part = base
        base.relativize(path).forEach {
            part = part.resolve(it)
            check(!Files.isSymbolicLink(part))
            if (part != path && Files.exists(part, NOFOLLOW_LINKS)) check(Files.isDirectory(part, NOFOLLOW_LINKS))
        }
        return path
    }
    fun directories(root: Path, directory: Path) {
        val path = checked(root, directory)
        var current = root.toAbsolutePath().normalize()
        current.relativize(path).forEach {
            current = current.resolve(it)
            checked(root, current)
            if (!Files.exists(current, NOFOLLOW_LINKS)) {
                try { Files.createDirectory(current) } catch (_: java.nio.file.FileAlreadyExistsException) { }
            }
            check(Files.isDirectory(current, NOFOLLOW_LINKS))
        }
    }
    fun bytes(root: Path, path: Path, limit: Int = 1_048_576): ByteArray {
        checked(root, path)
        check(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) <= limit)
        val bytes = Files.newInputStream(path).use { it.readNBytes(limit + 1) }
        check(bytes.size <= limit)
        return bytes
    }
    fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun currentHash(root: Path, path: Path): String? {
        checked(root, path)
        return if (Files.exists(path, NOFOLLOW_LINKS)) hash(bytes(root, path)) else null
    }
    fun immutable(root: Path, target: Path, bytes: ByteArray) {
        directories(root, target.parent)
        checked(root, target)
        if (Files.exists(target, NOFOLLOW_LINKS)) {
            check(bytes(root, target).contentEquals(bytes))
            return
        }
        val preparing = root.resolve(".sdd/runtime/promotions/.preparing")
        directories(root, preparing)
        val temporary = preparing.resolve("payload-${UUID.randomUUID()}.tmp")
        try {
            Files.write(temporary, bytes, CREATE_NEW)
            checked(root, target)
            // Link creation exposes only complete bytes and never replaces a concurrent winner.
            // An interrupted write leaves an ignored unique file, not a poisoned final slot.
            try { Files.createLink(target, temporary) }
            catch (_: java.nio.file.FileAlreadyExistsException) {
                check(bytes(root, target).contentEquals(bytes))
            }
        } finally { runCatching { Files.deleteIfExists(temporary) } }
    }
    fun check(condition: Boolean) {
        if (!condition) throw PromotionProblem(FailureCode.PROMOTION_CONFLICT)
    }
}

internal class FilePromotionStore {
    fun load(root: Path, id: ExecutionId): SddResult<PromotionReceiptJson?> = promotionAttempt {
        PromotionFiles.check(RuntimeIdentifierPolicy.isValid(id.value))
        val file = PromotionFiles.checked(root, root.resolve(".sdd/runtime/promotions/${id.value}.json"))
        if (!Files.exists(file, NOFOLLOW_LINKS)) null
        else {
            val text = PromotionFiles.bytes(root, file, 262_144).decodeToString(throwOnInvalidSequence = true)
            val version = (json.parseToJsonElement(text) as JsonObject).getValue("formatVersion") as JsonPrimitive
            PromotionFiles.check(!version.isString && version.intOrNull == 1)
            json.decodeFromString<PromotionReceiptJson>(text).also { validate(it); PromotionFiles.check(it.executionId == id.value) }
        }
    }
    fun save(root: Path, receipt: PromotionReceiptJson): SddResult<Unit> = promotionAttempt {
        validate(receipt)
        val id = ExecutionId(receipt.executionId)
        val existing = load(root, id).promotionValue()
        if (existing != null) {
            PromotionFiles.check(existing.copy(phase = receipt.phase) == receipt)
            PromotionFiles.check(receipt.phase.ordinal >= existing.phase.ordinal && receipt.phase.ordinal <= existing.phase.ordinal + 1)
        } else PromotionFiles.check(receipt.phase == PromotionPhase.PREPARED)
        val file = root.resolve(".sdd/runtime/promotions/${id.value}.json")
        PromotionFiles.directories(root, file.parent)
        val temporary = file.resolveSibling(".${id.value}-${UUID.randomUUID()}.tmp")
        try {
            Files.writeString(temporary, json.encodeToString(receipt) + "\n", CREATE_NEW)
            PromotionFiles.checked(root, file)
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { runCatching { Files.deleteIfExists(temporary) } }
    }
    private fun validate(value: PromotionReceiptJson) {
        PromotionFiles.check(value.formatVersion == 1 && RuntimeIdentifierPolicy.isValid(value.executionId) && RuntimeIdentifierPolicy.isValid(value.changeId))
        PromotionFiles.check(PromotionFiles.hashPattern.matches(value.requestHash))
        PromotionFiles.check(value.targets.isNotEmpty() && value.targets.size <= 128 && value.targets.map { it.path } == value.targets.map { it.path }.distinct().sorted())
        value.targets.forEachIndexed { index, record ->
            PromotionFiles.relative(record.path)
            PromotionFiles.check(record.oldHash == null || PromotionFiles.hashPattern.matches(record.oldHash))
            PromotionFiles.check(record.newHash == null || PromotionFiles.hashPattern.matches(record.newHash))
            PromotionFiles.check(record.oldHash != null || record.newHash != null)
            PromotionFiles.check(record.backup == if (record.oldHash != null) ".sdd/runtime/promotions/${value.executionId}/backup-$index" else null)
            PromotionFiles.check(record.staged == if (record.newHash != null) ".sdd/runtime/promotions/${value.executionId}/new-$index" else null)
        }
        PromotionFiles.check(value.retainedBindings.map { it.path } == value.retainedBindings.map { it.path }.distinct().sorted())
        value.retainedBindings.forEach {
            PromotionFiles.relative(it.path)
            val prefix = "openspec/changes/${value.changeId}/"
            PromotionFiles.check(it.path.startsWith(prefix) && it.path.removePrefix(prefix) !in value.targets.map { target -> target.path })
            PromotionFiles.check(PromotionFiles.hashPattern.matches(it.hash))
        }
    }
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
}

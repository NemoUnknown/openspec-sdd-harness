package dev.sdd.harness.cli.runtime

import dev.sdd.harness.cli.runtime.DeliveryJson.toReceipt
import dev.sdd.harness.cli.runtime.DeliveryJson.toState
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.PLANNING_APPROVED
import dev.sdd.harness.core.authoring.PROPOSAL_APPROVED
import dev.sdd.harness.core.authoring.TASKS_APPROVED
import dev.sdd.harness.core.delivery.DeliveryStartReceipt
import dev.sdd.harness.core.delivery.DeliveryState
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal class FileDeliveryStore {
    fun loadState(root: Path, changeId: ChangeId): SddResult<DeliveryState?> {
        val path = when (val result = file(root, changeId, "state", create = false)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(null)
        }
        if (!Files.exists(path, NOFOLLOW_LINKS)) return SddResult.Success(null)
        return try {
            val text = read(path)
            requireVersion(text)
            val document = DeliveryJson.json.decodeFromString<DeliveryStateJson>(text)
            require(document.formatVersion == 1 && document.changeId == changeId.value && HASH.matches(document.receiptHash))
            SddResult.Success(document.toState())
        } catch (_: Exception) {
            invalid("Delivery state is invalid")
        }
    }

    fun loadReceipt(root: Path, changeId: ChangeId): SddResult<DeliveryStartReceipt?> {
        val path = when (val result = file(root, changeId, "receipts", create = false)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(null)
        }
        if (!Files.exists(path, NOFOLLOW_LINKS)) return SddResult.Success(null)
        return try {
            val text = read(path)
            requireVersion(text)
            val document = DeliveryJson.json.decodeFromString<DeliveryReceiptJson>(text)
            val receipt = document.toReceipt()
            validate(receipt)
            require(receipt.changeId == changeId)
            SddResult.Success(receipt)
        } catch (_: Exception) {
            invalid("Delivery receipt is invalid")
        }
    }

    fun saveState(root: Path, state: DeliveryState): SddResult<Unit> {
        if (state.formatVersion != 1 || !RuntimeIdentifierPolicy.isValid(state.changeId.value) ||
            !HASH.matches(state.receiptHash.value)
        ) return invalid("Delivery state is invalid")
        val path = when (val result = file(root, state.changeId, "state", create = true)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value!!
        }
        return writeImmutable(path, DeliveryJson.encode(state))
    }

    fun saveReceipt(root: Path, receipt: DeliveryStartReceipt): SddResult<Unit> = try {
        validate(receipt)
        val path = when (val result = file(root, receipt.changeId, "receipts", create = true)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value!!
        }
        writeImmutable(path, DeliveryJson.encode(receipt))
    } catch (_: Exception) {
        invalid("Delivery receipt is invalid")
    }

    fun receiptHash(receipt: DeliveryStartReceipt): ArtifactHash = DeliveryJson.hash(receipt)

    private fun validate(receipt: DeliveryStartReceipt) {
        require(receipt.formatVersion == 1 && RuntimeIdentifierPolicy.isValid(receipt.changeId.value))
        require(receipt.approvals.map { it.checkpoint } == listOf(PROPOSAL_APPROVED, PLANNING_APPROVED, TASKS_APPROVED))
        require(receipt.approvals.all { it.value == DecisionValue.APPROVED })
        receipt.approvals.forEach { decision ->
            require(RuntimeIdentifierPolicy.isValid(decision.checkpoint.value))
            require(decision.subject == decision.subject.sortedWith(compareBy({ it.path }, { it.hash.value })))
            require(decision.subject.map { it.path }.distinct().size == decision.subject.size)
            decision.subject.forEach { binding ->
                require(HASH.matches(binding.hash.value))
                PromotionFiles.relative(binding.path)
            }
        }
        require(receipt.approvedTaskBindings == receipt.approvedTaskBindings.sortedWith(compareBy({ it.path }, { it.hash.value })))
        require(receipt.approvedTaskBindings.isNotEmpty() &&
            receipt.approvedTaskBindings.map { it.path }.distinct().size == receipt.approvedTaskBindings.size)
        receipt.approvedTaskBindings.forEach { binding ->
            require(HASH.matches(binding.hash.value))
            PromotionFiles.relative(binding.path)
        }
        require(receipt.approvedTasks.isNotEmpty() &&
            receipt.approvedTasks.map { it.id }.distinct().size == receipt.approvedTasks.size)
        receipt.approvedTasks.forEach { task ->
            require(RuntimeIdentifierPolicy.isValid(task.id) && task.description.isNotBlank())
        }
        require(HASH.matches(receipt.schemaGraphHash.value) && HASH.matches(receipt.repository.snapshotHash))
        require(receipt.repository.commitId.isNotBlank())
        require(receipt.repository.changedPaths == receipt.repository.changedPaths.distinct().sorted())
        receipt.repository.changedPaths.forEach(PromotionFiles::relative)
    }

    private fun file(root: Path, changeId: ChangeId, collection: String, create: Boolean): SddResult<Path?> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Invalid delivery change identifier")
        }
        val base = root.toAbsolutePath().normalize()
        if (!Files.isDirectory(base, NOFOLLOW_LINKS) || Files.isSymbolicLink(base)) {
            return failure(FailureCode.IO_FAILURE, "Could not resolve repository root")
        }
        var current = base
        for (part in listOf(".sdd", "runtime", "delivery", collection)) {
            current = current.resolve(part)
            if (!Files.exists(current, NOFOLLOW_LINKS)) {
                if (!create) return SddResult.Success(null)
                try {
                    Files.createDirectory(current)
                } catch (_: FileAlreadyExistsException) {
                } catch (_: Exception) {
                    return failure(FailureCode.IO_FAILURE, "Could not create delivery runtime directory")
                }
            }
            if (Files.isSymbolicLink(current) || !Files.isDirectory(current, NOFOLLOW_LINKS)) {
                return invalid("Delivery runtime path is not a regular directory")
            }
        }
        val target = current.resolve("${changeId.value}.json")
        if (Files.exists(target, NOFOLLOW_LINKS) &&
            (Files.isSymbolicLink(target) || !Files.isRegularFile(target, NOFOLLOW_LINKS))
        ) return invalid("Delivery runtime record is not a regular file")
        return SddResult.Success(target)
    }

    private fun writeImmutable(target: Path, bytes: ByteArray): SddResult<Unit> {
        if (Files.exists(target, NOFOLLOW_LINKS)) return verify(target, bytes)
        val temporary = target.resolveSibling(".${target.fileName}.${UUID.randomUUID()}.tmp")
        return try {
            Files.write(temporary, bytes, CREATE_NEW)
            try {
                Files.createLink(target, temporary)
                SddResult.Success(Unit)
            } catch (_: FileAlreadyExistsException) {
                verify(target, bytes)
            }
        } catch (_: Exception) {
            failure(FailureCode.IO_FAILURE, "Could not persist delivery runtime record")
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun verify(target: Path, bytes: ByteArray): SddResult<Unit> = try {
        if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, NOFOLLOW_LINKS)) {
            invalid("Delivery runtime record is not a regular file")
        } else if (read(target).encodeToByteArray().contentEquals(bytes)) {
            SddResult.Success(Unit)
        } else {
            failure(FailureCode.RUNTIME_CONFLICT, "Delivery runtime record conflicts with the approved start")
        }
    } catch (_: Exception) {
        failure(FailureCode.IO_FAILURE, "Could not verify delivery runtime record")
    }

    private fun read(path: Path): String {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > 1_048_576) {
            throw IllegalArgumentException()
        }
        return Files.newInputStream(path).use { it.readNBytes(1_048_577) }
            .also { require(it.size <= 1_048_576) }
            .decodeToString(throwOnInvalidSequence = true)
    }

    private fun requireVersion(text: String) {
        val document = DeliveryJson.json.parseToJsonElement(text) as JsonObject
        val version = document.getValue("formatVersion") as JsonPrimitive
        require(!version.isString && version.intOrNull == 1)
    }

    private fun invalid(message: String): SddResult.Failure = failure(FailureCode.RUNTIME_DATA_INVALID, message)
    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))

    private companion object {
        val HASH = Regex("[0-9a-f]{64}")
    }
}

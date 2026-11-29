package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.*
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.openspec.OpenSpecValidation
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlinx.serialization.json.*

internal fun promotionRequestHash(request: PromotionRequest, newHashes: List<Pair<String, String?>>): String {
    val identity = buildJsonObject {
        put("executionId", request.executionId.value); put("changeId", request.changeId.value)
        put("artifactIds", JsonArray(request.artifactIds.map { it.value }.sorted().map(::JsonPrimitive)))
        put("targets", JsonArray(request.allowedTargets.sortedBy { it.pattern }.map { buildJsonObject { put("pattern", it.pattern); put("glob", it.glob) } }))
        put("previous", JsonArray(request.previousBindings.sortedBy { it.path }.map { buildJsonObject { put("path", it.path); put("hash", it.hash.value) } }))
        put("operations", JsonArray(newHashes.sortedBy { it.first }.map { (path, hash) -> buildJsonObject { put("path", path); put("hash", hash?.let(::JsonPrimitive) ?: JsonNull) } }))
    }
    return PromotionFiles.hash(identity.toString().toByteArray())
}

/** Caller holds the per-change lock; durable authoring state is saved between the two methods. */
internal class ArtifactPromotionService(
    private val openSpec: OpenSpecCli,
    private val store: FilePromotionStore = FilePromotionStore(),
    private val mirror: ValidationMirror = ValidationMirror(),
) {
    fun promote(root: Path, request: PromotionRequest): SddResult<PromotionResult> = promotionAttempt {
        validateRequest(request)
        val directory = root.resolve("openspec/changes/${request.changeId.value}")
        PromotionFiles.checked(root, directory)
        PromotionFiles.check(Files.isDirectory(directory))
        val existing = store.load(root, request.executionId).promotionValue()
        val candidates = readCandidates(root, request, existing != null)
        val operated = candidates.map { "openspec/changes/${request.changeId.value}/${it.first.target.joinToString("/")}" }.toSet()
        val retained = request.previousBindings.filter { it.path !in operated }.sortedBy { it.path }
            .map { PromotionBindingJson(it.path, it.hash.value) }
        verifyRetained(root, retained)
        val identity = promotionRequestHash(request, candidates.map { it.first.target.joinToString("/") to it.second?.let(PromotionFiles::hash) })
        var receipt = existing
        if (receipt != null) {
            PromotionFiles.check(receipt.requestHash == identity && receipt.changeId == request.changeId.value)
            PromotionFiles.check(receipt.targets.map { it.path to it.newHash } == candidates.map { it.first.target.joinToString("/") to it.second?.let(PromotionFiles::hash) })
            PromotionFiles.check(receipt.retainedBindings == retained)
        } else {
            val oldBytes = candidates.map { (op, _) ->
                val target = directory.resolve(op.target)
                PromotionFiles.checked(root, target)
                if (Files.exists(target)) PromotionFiles.bytes(root, target) else null
            }
            candidates.forEachIndexed { index, (operation, _) ->
                if (operation.type == CandidateOperationType.DELETE) {
                    val prior = request.previousBindings.single { it.path == "openspec/changes/${request.changeId.value}/${operation.target.joinToString("/")}" }
                    PromotionFiles.check(oldBytes[index]?.let(PromotionFiles::hash) == prior.hash.value)
                }
            }
            val validationRoot = mirror.create(root, request.executionId, request.changeId, candidates.map { it.first.target to it.second })
            val validation = openSpec.validate(validationRoot, request.changeId).promotionValue()
            if (!validation.valid && !missingDeltaBeforeSpecs(validationRoot, request, validation)) {
                throw PromotionProblem(FailureCode.ARTIFACT_VALIDATION_FAILED)
            }
            // Validation can take time: verify all old states before persisting or applying anything.
            candidates.forEachIndexed { index, (op, _) ->
                PromotionFiles.check(PromotionFiles.currentHash(root, directory.resolve(op.target)) == oldBytes[index]?.let(PromotionFiles::hash))
            }
            verifyRetained(root, retained)
            val records = candidates.mapIndexed { index, (operation, new) ->
                val old = oldBytes[index]
                val backup = old?.let { ".sdd/runtime/promotions/${request.executionId.value}/backup-$index" }
                val staged = new?.let { ".sdd/runtime/promotions/${request.executionId.value}/new-$index" }
                backup?.let { PromotionFiles.immutable(root, root.resolve(it), old) }
                staged?.let { PromotionFiles.immutable(root, root.resolve(it), new) }
                PromotionTargetJson(operation.target.joinToString("/"), old?.let(PromotionFiles::hash), new?.let(PromotionFiles::hash), backup, staged)
            }
            receipt = PromotionReceiptJson(executionId = request.executionId.value, changeId = request.changeId.value, requestHash = identity, targets = records, retainedBindings = retained)
            store.save(root, receipt).promotionValue()
        }
        verifyRecordedFiles(root, receipt, directory)
        if (receipt.phase == PromotionPhase.PREPARED) {
            // Prepare every complete sibling before the first canonical operation.
            receipt.targets.forEachIndexed { index, record ->
                if (record.staged != null) {
                    val target = directory.resolve(record.path)
                    val sibling = sibling(target, receipt.executionId, index)
                    PromotionFiles.immutable(root, sibling, PromotionFiles.bytes(root, root.resolve(record.staged)))
                }
            }
            verifyRecordedFiles(root, receipt, directory)
            receipt.targets.forEachIndexed { index, record ->
                val target = directory.resolve(record.path)
                val current = PromotionFiles.currentHash(root, target)
                PromotionFiles.check(current == record.oldHash || current == record.newHash)
                if (current != record.newHash) {
                    if (record.newHash == null) Files.delete(target)
                    else {
                        val sibling = sibling(target, receipt.executionId, index)
                        PromotionFiles.check(PromotionFiles.currentHash(root, sibling) == record.newHash)
                        PromotionFiles.checked(root, target)
                        Files.move(sibling, target, ATOMIC_MOVE, REPLACE_EXISTING)
                    }
                }
            }
            receipt = receipt.copy(phase = PromotionPhase.FILES_APPLIED)
            store.save(root, receipt).promotionValue()
        }
        val bindings = receipt.targets.filter { it.newHash != null }.map { ContentBinding("openspec/changes/${receipt.changeId}/${it.path}", ArtifactHash(it.newHash!!)) } +
            receipt.retainedBindings.map { ContentBinding(it.path, ArtifactHash(it.hash)) }
        PromotionResult(bindings.sortedBy { it.path }, existing != null)
    }

    fun markStateRecorded(root: Path, executionId: ExecutionId): SddResult<Unit> = promotionAttempt {
        var receipt = store.load(root, executionId).promotionValue() ?: throw PromotionProblem(FailureCode.PROMOTION_CONFLICT)
        PromotionFiles.check(receipt.phase != PromotionPhase.PREPARED)
        val directory = root.resolve("openspec/changes/${receipt.changeId}")
        verifyRetained(root, receipt.retainedBindings)
        receipt.targets.forEach { PromotionFiles.check(PromotionFiles.currentHash(root, directory.resolve(it.path)) == it.newHash) }
        if (receipt.phase == PromotionPhase.FILES_APPLIED) {
            receipt = receipt.copy(phase = PromotionPhase.STATE_RECORDED)
            store.save(root, receipt).promotionValue()
        }
        if (receipt.phase == PromotionPhase.STATE_RECORDED) {
            receipt = receipt.copy(phase = PromotionPhase.COMPLETE)
            store.save(root, receipt).promotionValue()
        }
        // Completion is durable before best-effort cleanup. Unexpected entries are left alone.
        runCatching { mirror.cleanup(root, executionId) }
        receipt.targets.forEachIndexed { index, record ->
            runCatching {
                val path = sibling(directory.resolve(record.path), receipt.executionId, index)
                if (PromotionFiles.currentHash(root, path) == record.newHash && record.newHash != null) Files.deleteIfExists(path)
            }
        }
    }

    private fun verifyRecordedFiles(root: Path, receipt: PromotionReceiptJson, directory: Path) {
        verifyRetained(root, receipt.retainedBindings)
        receipt.targets.forEach { record ->
            val current = PromotionFiles.currentHash(root, directory.resolve(record.path))
            PromotionFiles.check(if (receipt.phase == PromotionPhase.PREPARED) current == record.oldHash || current == record.newHash else current == record.newHash)
            record.backup?.let { PromotionFiles.check(PromotionFiles.currentHash(root, root.resolve(it)) == record.oldHash) }
            record.staged?.let { PromotionFiles.check(PromotionFiles.currentHash(root, root.resolve(it)) == record.newHash) }
        }
    }

    private fun missingDeltaBeforeSpecs(root: Path, request: PromotionRequest, validation: OpenSpecValidation): Boolean {
        if (validation.issues.size != 1 || validation.issues.single().severity != "ERROR" ||
            !validation.issues.single().message.startsWith("Change must have at least one delta.")
        ) return false
        val status = openSpec.status(root, request.changeId).promotionValue()
        return status.artifacts.any { it.id.value == "specs" && it.state != dev.sdd.harness.openspec.OpenSpecArtifactState.COMPLETE }
    }
    private fun verifyRetained(root: Path, bindings: List<PromotionBindingJson>) {
        bindings.forEach { PromotionFiles.check(PromotionFiles.currentHash(root, root.resolve(it.path)) == it.hash) }
    }
    private fun sibling(target: Path, id: String, index: Int) = target.resolveSibling(".sdd-$id-$index.tmp")
    private fun validateRequest(request: PromotionRequest) {
        fun requireOutput(value: Boolean) { if (!value) throw PromotionProblem(FailureCode.ROLE_OUTPUT_INVALID) }
        requireOutput(listOf(request.executionId.value, request.changeId.value).all(RuntimeIdentifierPolicy::isValid))
        requireOutput(request.artifactIds.isNotEmpty() && request.artifactIds.distinct().size == request.artifactIds.size && request.artifactIds.all { RuntimeIdentifierPolicy.isValid(it.value) })
        requireOutput(request.operations.isNotEmpty() && request.operations.size <= 128)
        requireOutput(request.operations.map { it.target }.distinct().size == request.operations.size)
        requireOutput(request.previousBindings.map { it.path }.distinct().size == request.previousBindings.size)
        request.previousBindings.forEach {
            try {
                PromotionFiles.relative(it.path)
                requireOutput(it.path.startsWith("openspec/changes/${request.changeId.value}/") && PromotionFiles.hashPattern.matches(it.hash.value))
            } catch (_: Exception) { throw PromotionProblem(FailureCode.ROLE_OUTPUT_INVALID) }
        }
        request.operations.forEach { op ->
            try {
                val value = op.target.joinToString("/")
                PromotionFiles.relative(value)
                requireOutput(!op.target.isAbsolute && op.target.none { it.toString().startsWith(".") || it.toString().any { c -> c in "*?[]{}" } })
                requireOutput(request.allowedTargets.any { if (it.glob) FileSystems.getDefault().getPathMatcher("glob:${it.pattern}").matches(op.target) else it.pattern == value })
                if (op.type == CandidateOperationType.DELETE) {
                    requireOutput(op.candidate == null && request.previousBindings.any { it.path == "openspec/changes/${request.changeId.value}/$value" })
                } else {
                    val candidate = op.candidate ?: throw PromotionProblem(FailureCode.ROLE_OUTPUT_INVALID)
                    PromotionFiles.relative(candidate.toString())
                    requireOutput(candidate.nameCount > 1 && candidate.getName(0).toString() == "candidate")
                }
            } catch (_: Exception) { throw PromotionProblem(FailureCode.ROLE_OUTPUT_INVALID) }
        }
    }
    private fun readCandidates(root: Path, request: PromotionRequest, recovering: Boolean): List<Pair<CandidateOperation, ByteArray?>> {
        var total = 0L
        return request.operations.sortedBy { it.target.joinToString("/") }.map { op ->
            val bytes = op.candidate?.let {
                try { PromotionFiles.bytes(root, root.resolve(".sdd/runtime/executions/${request.executionId.value}").resolve(it)) }
                catch (_: PromotionProblem) { throw PromotionProblem(if (recovering) FailureCode.PROMOTION_CONFLICT else FailureCode.ROLE_OUTPUT_INVALID) }
            }
            total += bytes?.size ?: 0
            if (total > 4_194_304) throw PromotionProblem(FailureCode.ROLE_OUTPUT_INVALID)
            op to bytes
        }
    }
}

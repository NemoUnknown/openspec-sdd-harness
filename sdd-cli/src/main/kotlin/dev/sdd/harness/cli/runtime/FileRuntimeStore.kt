package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import java.nio.file.*
import java.util.UUID
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class FileRuntimeStore {
    fun loadState(root: Path, changeId: ChangeId): SddResult<ChangeWorkflowState?> {
        invalidId(changeId.value)?.let { return it }
        val runtime = runtimeRoot(root, false); if (runtime is SddResult.Failure) return runtime
        val runtimePath = (runtime as SddResult.Success).value ?: return SddResult.Success(null)
        val stateDir = existingDirectory(runtimePath, "state"); if (stateDir is SddResult.Failure) return stateDir
        val directory = (stateDir as SddResult.Success).value ?: return SddResult.Success(null)
        val target = directory.resolve("${changeId.value}.json")
        validateExisting(runtimePath, target).let { if (it is SddResult.Failure) return it }
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return SddResult.Success(null)
        val content = try {
            Files.readString(target)
        } catch (error: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read runtime state: ${error.message}")
        }
        return try {
            val envelope = json.decodeFromString<StateEnvelopeJson>(content)
            require(envelope.formatVersion == 1) { "unsupported format version ${envelope.formatVersion}" }
            val state = envelope.state.toState()
            require(state.changeId == changeId) { "state change ID does not match file" }
            validateState(state).let { if (it is SddResult.Failure) return it }
            SddResult.Success(state)
        } catch (error: Exception) { failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime state is invalid: ${error.message}") }
    }

    fun saveState(root: Path, state: ChangeWorkflowState): SddResult<Unit> {
        validateState(state).let { if (it is SddResult.Failure) return it }
        val runtime = runtimeRoot(root, true); if (runtime is SddResult.Failure) return runtime
        val dir = ensureDirectory((runtime as SddResult.Success).value!!, "state"); if (dir is SddResult.Failure) return dir
        return writeReplacing((dir as SddResult.Success).value.resolve("${state.changeId.value}.json"), encode(StateEnvelopeJson(state = state.toJson())))
    }

    fun saveArtifact(root: Path, artifact: Artifact): SddResult<Unit> {
        invalidId(artifact.id.value)?.let { return it }; invalidId(artifact.producedBy.value)?.let { return it }
        val location = relativeLocation(root, artifact.location); if (location is SddResult.Failure) return location
        val runtime = runtimeRoot(root, true); if (runtime is SddResult.Failure) return runtime
        val dir = ensureDirectory((runtime as SddResult.Success).value!!, "artifacts"); if (dir is SddResult.Failure) return dir
        return writeImmutable((dir as SddResult.Success).value.resolve("${artifact.id.value}.json"), encode(artifact.toJson((location as SddResult.Success).value)))
    }

    fun saveEvidence(root: Path, evidence: Evidence): SddResult<Unit> {
        listOf(evidence.id.value, evidence.gateId.value, evidence.artifactId.value, evidence.executionId.value, evidence.binding.workflowId.value).forEach { invalidId(it)?.let { failure -> return failure } }
        val runtime = runtimeRoot(root, true); if (runtime is SddResult.Failure) return runtime
        val dir = ensureDirectory((runtime as SddResult.Success).value!!, "evidence"); if (dir is SddResult.Failure) return dir
        return writeImmutable((dir as SddResult.Success).value.resolve("${evidence.id.value}.json"), encode(evidence.toJson()))
    }

    private fun encode(value: Any): ByteArray = (when (value) { is StateEnvelopeJson -> json.encodeToString(value); is ArtifactJson -> json.encodeToString(value); is EvidenceJson -> json.encodeToString(value); else -> error("Unsupported JSON") } + "\n").encodeToByteArray()

    private fun writeImmutable(target: Path, bytes: ByteArray): SddResult<Unit> {
        verifyExisting(target, bytes)?.let { return it }
        val temporary = target.resolveSibling(".${target.fileName}.tmp-${UUID.randomUUID()}")
        return try {
            Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            Files.createLink(target, temporary)
            SddResult.Success(Unit)
        } catch (error: Exception) {
            verifyExisting(target, bytes) ?: failure(FailureCode.IO_FAILURE, "Could not write runtime record: ${error.message}")
        } finally {
            try { Files.deleteIfExists(temporary) } catch (_: Exception) {}
        }
    }
    private fun writeReplacing(target: Path, bytes: ByteArray): SddResult<Unit> {
        val temporary = target.resolveSibling(".${target.fileName}.tmp-${UUID.randomUUID()}")
        return try { Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE); Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); SddResult.Success(Unit) }
        catch (error: Exception) { try { Files.deleteIfExists(temporary) } catch (_: Exception) {} ; failure(FailureCode.IO_FAILURE, "Could not write runtime state: ${error.message}") }
    }
    private fun verifyExisting(target: Path, bytes: ByteArray): SddResult<Unit>? {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return null
        if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime record is not a regular file: $target")
        }
        return try { if (Files.readAllBytes(target).contentEquals(bytes)) SddResult.Success(Unit) else failure(FailureCode.RUNTIME_CONFLICT, "Immutable runtime record conflicts: $target") } catch (error: Exception) { failure(FailureCode.IO_FAILURE, "Could not verify runtime record: ${error.message}") }
    }

    private fun runtimeRoot(root: Path, create: Boolean): SddResult<Path?> {
        val repository = root.toAbsolutePath().normalize(); val real = try { repository.toRealPath() } catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not resolve repository root: ${error.message}") }
        val runtime = repository.resolve(".sdd/runtime")
        validateExisting(repository, runtime, real).let { if (it is SddResult.Failure) return it }
        if (!Files.exists(runtime, LinkOption.NOFOLLOW_LINKS)) { if (!create) return SddResult.Success(null); createDirectory(repository, real, repository.resolve(".sdd")).let { if (it is SddResult.Failure) return it }; createDirectory(repository, real, runtime).let { if (it is SddResult.Failure) return it } }
        return if (Files.isDirectory(runtime)) SddResult.Success(runtime) else failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime root is not a directory")
    }
    private fun existingDirectory(runtime: Path, name: String): SddResult<Path?> { val dir = runtime.resolve(name); validateExisting(runtime, dir).let { if (it is SddResult.Failure) return it }; if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return SddResult.Success(null); return if (Files.isDirectory(dir)) SddResult.Success(dir) else failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime $name path is not a directory") }
    private fun ensureDirectory(runtime: Path, name: String): SddResult<Path> { val dir = runtime.resolve(name); validateExisting(runtime, dir).let { if (it is SddResult.Failure) return it }; if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return createDirectory(runtime, runtime.toRealPath(), dir); return if (Files.isDirectory(dir)) SddResult.Success(dir) else failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime $name path is not a directory") }
    private fun createDirectory(container: Path, containerReal: Path, directory: Path): SddResult<Path> = try {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try { Files.createDirectory(directory) } catch (_: FileAlreadyExistsException) { /* A concurrent writer installed it. */ }
        }
        if (!Files.isDirectory(directory)) failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime path is not a directory")
        else validateExisting(container, directory, containerReal).let { if (it is SddResult.Failure) it else SddResult.Success(directory) }
    } catch (error: Exception) { failure(FailureCode.IO_FAILURE, "Could not create runtime directory: ${error.message}") }
    private fun validateExisting(container: Path, target: Path, givenReal: Path? = null): SddResult<Unit> {
        val base = container.toAbsolutePath().normalize(); val requested = target.toAbsolutePath().normalize(); if (!requested.startsWith(base)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime path escapes its declared root")
        val real = try { givenReal ?: base.toRealPath() } catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not resolve runtime root: ${error.message}") }; var current = base
        base.relativize(requested).forEach { part -> current = current.resolve(part); if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) { val resolved = try { current.toRealPath() } catch (error: Exception) { return failure(FailureCode.IO_FAILURE, "Could not resolve runtime path: ${error.message}") }; if (!resolved.startsWith(real)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Runtime path escapes its declared root") } }
        return SddResult.Success(Unit)
    }
    private fun relativeLocation(root: Path, location: Path): SddResult<String> { val repository = root.toAbsolutePath().normalize(); val normalized = location.toAbsolutePath().normalize(); if (!normalized.startsWith(repository)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Artifact location escapes repository root"); validateExisting(repository, normalized).let { if (it is SddResult.Failure) return it }; return SddResult.Success(repository.relativize(normalized).toString().replace('\\', '/')) }
    private fun validateState(state: ChangeWorkflowState): SddResult<Unit> { val ids = mutableListOf(state.changeId.value, state.workflowId.value); state.decisionState.completedStages.forEach { ids += it.value }; state.decisionState.satisfiedGates.forEach { ids += it.value }; state.decisionState.completedActions.forEach { ids += it.stage.value }; state.activeExecutionId?.let { ids += it.value }; state.attempts.forEach { attempt -> ids += attempt.executionId.value; ids += attempt.fingerprint.workflowId.value; ids += attempt.fingerprint.roleId.value; attempt.artifactId?.let { ids += it.value }; attempt.gateEvaluation?.let { evaluation -> ids += evaluation.gateId.value; ids += evaluation.artifactId.value; evaluation.evidenceId?.let { ids += it.value } } }; state.latestGateEvaluation?.let { evaluation -> ids += evaluation.gateId.value; ids += evaluation.artifactId.value; evaluation.evidenceId?.let { ids += it.value } }; ids.forEach { invalidId(it)?.let { failure -> return failure } }; return SddResult.Success(Unit) }
    private fun invalidId(value: String): SddResult.Failure? = if (RuntimeIdentifierPolicy.isValid(value)) null else failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $value")
    private fun failure(code: FailureCode, message: String) = SddResult.Failure(SddFailure(code, message))
    private companion object { val json = Json { encodeDefaults = true; prettyPrint = true } }
}

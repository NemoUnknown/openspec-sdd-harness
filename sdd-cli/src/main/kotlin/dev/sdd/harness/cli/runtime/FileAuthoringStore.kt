package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class LoadedAuthoringChange(
    val intakeBytes: ByteArray,
    val state: AuthoringState,
) {
    override fun equals(other: Any?): Boolean = other is LoadedAuthoringChange &&
        intakeBytes.contentEquals(other.intakeBytes) && state == other.state

    override fun hashCode(): Int = 31 * intakeBytes.contentHashCode() + state.hashCode()
}

internal class FileAuthoringStore {
    fun load(root: Path, changeId: ChangeId): SddResult<LoadedAuthoringChange?> {
        invalidId(changeId.value)?.let { return it }
        val repository = repository(root)
        if (repository is SddResult.Failure) return repository
        val repositoryPath = (repository as SddResult.Success).value
        val directory = authoringDirectory(repositoryPath, changeId, create = false)
        if (directory is SddResult.Failure) return directory
        val changeDirectory = (directory as SddResult.Success).value ?: return SddResult.Success(null)
        val intakeFile = changeDirectory.resolve(INTAKE_FILE)
        val stateFile = changeDirectory.resolve(STATE_FILE)
        regularLeaf(intakeFile).let { if (it is SddResult.Failure) return it }
        regularLeaf(stateFile).let { if (it is SddResult.Failure) return it }
        if (!Files.exists(intakeFile, LinkOption.NOFOLLOW_LINKS) ||
            !Files.exists(stateFile, LinkOption.NOFOLLOW_LINKS)
        ) {
            return invalidData("Authoring change is incomplete")
        }
        val intake = try {
            Files.readAllBytes(intakeFile)
        } catch (_: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read authoring intake")
        }
        val document = try {
            Files.readString(stateFile)
        } catch (_: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read authoring state")
        }
        val state = try {
            val envelope = JSON.decodeFromString<AuthoringStateEnvelopeJson>(document)
            if (envelope.formatVersion != FORMAT_VERSION) return invalidData("Unsupported authoring format version")
            envelope.state.toState()
        } catch (_: Exception) {
            return invalidData("Authoring state is invalid")
        }
        if (state.changeId != changeId) return invalidData("Authoring state change ID does not match file")
        validateState(repositoryPath, state, intake).let { if (it is SddResult.Failure) return it }
        return SddResult.Success(LoadedAuthoringChange(intake, state))
    }

    fun create(
        root: Path,
        changeId: ChangeId,
        intake: ByteArray,
        state: AuthoringState,
    ): SddResult<Unit> {
        invalidId(changeId.value)?.let { return it }
        if (state.changeId != changeId) return invalidData("Authoring state change ID does not match request")
        val repository = repository(root)
        if (repository is SddResult.Failure) return repository
        val repositoryPath = (repository as SddResult.Success).value
        val stateBytes = encode(state)
        val existingDirectory = authoringDirectory(repositoryPath, changeId, create = false)
        if (existingDirectory is SddResult.Failure) return existingDirectory
        (existingDirectory as SddResult.Success).value?.let { directory ->
            val existingIntake = directory.resolve(INTAKE_FILE)
            regularLeaf(existingIntake).let { if (it is SddResult.Failure) return it }
            if (Files.exists(existingIntake, LinkOption.NOFOLLOW_LINKS)) {
                val matches = runCatching { Files.readAllBytes(existingIntake).contentEquals(intake) }
                    .getOrElse { return failure(FailureCode.IO_FAILURE, "Could not verify authoring intake") }
                if (!matches) {
                    return failure(
                        FailureCode.AUTHORING_START_CONFLICT,
                        "Authoring change conflicts with requested intake",
                    )
                }
            }
            val existingState = directory.resolve(STATE_FILE)
            regularLeaf(existingState).let { if (it is SddResult.Failure) return it }
            if (Files.exists(existingState, LinkOption.NOFOLLOW_LINKS)) {
                verifyBytes(existingState, stateBytes).let { if (it is SddResult.Failure) return it }
            }
        }
        validateState(repositoryPath, state, intake).let { if (it is SddResult.Failure) return it }
        val directory = authoringDirectory(repositoryPath, changeId, create = true)
        if (directory is SddResult.Failure) return directory
        val changeDirectory = (directory as SddResult.Success).value!!
        val intakeFile = changeDirectory.resolve(INTAKE_FILE)
        val stateFile = changeDirectory.resolve(STATE_FILE)

        verifyOrCreate(intakeFile, intake).let { if (it is SddResult.Failure) return it }
        verifyOrCreate(stateFile, stateBytes).let { if (it is SddResult.Failure) return it }
        return SddResult.Success(Unit)
    }

    fun save(root: Path, state: AuthoringState): SddResult<Unit> {
        invalidId(state.changeId.value)?.let { return it }
        val loaded = when (val result = load(root, state.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return invalidData("Authoring change does not exist")
        }
        val repository = repository(root)
        if (repository is SddResult.Failure) return repository
        val repositoryPath = (repository as SddResult.Success).value
        validateState(repositoryPath, state, loaded.intakeBytes).let { if (it is SddResult.Failure) return it }
        val directory = authoringDirectory(repositoryPath, state.changeId, create = false)
        if (directory is SddResult.Failure) return directory
        val stateFile = (directory as SddResult.Success).value!!.resolve(STATE_FILE)
        regularLeaf(stateFile).let { if (it is SddResult.Failure) return it }
        return writeReplacing(stateFile, encode(state))
    }

    private fun encode(state: AuthoringState): ByteArray =
        (JSON.encodeToString(AuthoringStateEnvelopeJson(state = state.toJson())) + "\n").encodeToByteArray()

    private fun verifyOrCreate(target: Path, expected: ByteArray): SddResult<Unit> {
        regularLeaf(target).let { if (it is SddResult.Failure) return it }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return verifyBytes(target, expected)
        return try {
            Files.write(target, expected, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            SddResult.Success(Unit)
        } catch (_: FileAlreadyExistsException) {
            regularLeaf(target).let { if (it is SddResult.Failure) return it }
            verifyBytes(target, expected)
        } catch (_: Exception) {
            failure(FailureCode.IO_FAILURE, "Could not create authoring file")
        }
    }

    private fun verifyBytes(target: Path, expected: ByteArray): SddResult<Unit> = try {
        if (Files.readAllBytes(target).contentEquals(expected)) {
            SddResult.Success(Unit)
        } else {
            failure(FailureCode.AUTHORING_START_CONFLICT, "Authoring change conflicts with requested content")
        }
    } catch (_: Exception) {
        failure(FailureCode.IO_FAILURE, "Could not verify authoring file")
    }

    private fun writeReplacing(target: Path, bytes: ByteArray): SddResult<Unit> {
        val temporary = target.resolveSibling(".${target.fileName}.tmp-${UUID.randomUUID()}")
        return try {
            Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            regularLeaf(target).let { if (it is SddResult.Failure) return it }
            Files.move(
                temporary,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            SddResult.Success(Unit)
        } catch (_: Exception) {
            failure(FailureCode.IO_FAILURE, "Could not replace authoring state")
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }

    private fun repository(root: Path): SddResult<Path> {
        val repository = root.toAbsolutePath().normalize()
        return try {
            if (Files.isSymbolicLink(repository) || !Files.isDirectory(repository, LinkOption.NOFOLLOW_LINKS)) {
                invalidData("Repository root is not a regular directory")
            } else {
                repository.toRealPath()
                SddResult.Success(repository)
            }
        } catch (_: Exception) {
            failure(FailureCode.IO_FAILURE, "Could not resolve repository root")
        }
    }

    private fun authoringDirectory(
        repository: Path,
        changeId: ChangeId,
        create: Boolean,
    ): SddResult<Path?> {
        var current = repository
        for (name in listOf(".sdd", "changes", changeId.value)) {
            val next = current.resolve(name)
            validateContained(repository, next).let { if (it is SddResult.Failure) return it }
            if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
                if (!create) return SddResult.Success(null)
                try {
                    Files.createDirectory(next)
                } catch (_: FileAlreadyExistsException) {
                    // A concurrent creator installed the directory; validate it below.
                } catch (_: Exception) {
                    return failure(FailureCode.IO_FAILURE, "Could not create authoring directory")
                }
            }
            if (Files.isSymbolicLink(next) || !Files.isDirectory(next, LinkOption.NOFOLLOW_LINKS)) {
                return invalidData("Authoring path is not a regular directory")
            }
            current = next
        }
        return SddResult.Success(current)
    }

    private fun regularLeaf(target: Path): SddResult<Unit> {
        validateContained(target.parent.parent.parent.parent, target).let { if (it is SddResult.Failure) return it }
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return SddResult.Success(Unit)
        if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            return invalidData("Authoring file is not a regular file")
        }
        return SddResult.Success(Unit)
    }

    private fun validateContained(repository: Path, target: Path): SddResult<Unit> {
        val base = repository.toAbsolutePath().normalize()
        val requested = target.toAbsolutePath().normalize()
        if (!requested.startsWith(base)) return invalidData("Authoring path escapes repository root")
        var current = base
        for (part in base.relativize(requested)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(current)) {
                return invalidData("Authoring path contains a symbolic link")
            }
        }
        return SddResult.Success(Unit)
    }

    private fun validateState(
        repository: Path,
        state: AuthoringState,
        intakeBytes: ByteArray,
    ): SddResult<Unit> {
        val ids = mutableListOf(state.changeId.value, state.schemaName)
        state.revisions.forEach { revision ->
            ids += revision.artifactId.value
            revision.executionId?.let { ids += it.value }
            if (revision.revision <= 0) return invalidData("Authoring revision number is invalid")
            validateBindings(repository, revision.files).let { if (it is SddResult.Failure) return it }
        }
        state.questionRounds.forEach { round ->
            ids += round.id.value
            ids += round.questions.map { it.id }
            ids += round.answers.map { it.questionId }
            ids += round.resumeArtifacts.map { it.value }
            val requestedRevision = round.requestedRevision
            if (requestedRevision != null && requestedRevision <= 0) {
                return invalidData("Requested authoring revision is invalid")
            }
            if (!validHash(round.roundHash.value)) return invalidData("Question round hash is invalid")
            validateBindings(repository, round.boundInputs).let { if (it is SddResult.Failure) return it }
        }
        state.decisions.forEach { decision ->
            ids += decision.checkpoint.value
            validateBindings(repository, decision.subject).let { if (it is SddResult.Failure) return it }
            if (decision.subject != decision.subject.sortedBindings()) {
                return invalidData("Approval decision subject ordering is invalid")
            }
        }
        if (ids.any { !RuntimeIdentifierPolicy.isValid(it) }) return invalidData("Authoring identifier is invalid")
        if (!validHash(state.mappingHash.value) || !validHash(state.graphHash.value)) {
            return invalidData("Authoring identity hash is invalid")
        }
        validateBindings(repository, listOf(state.intake)).let { if (it is SddResult.Failure) return it }
        val expectedIntakePath = ".sdd/changes/${state.changeId.value}/$INTAKE_FILE"
        if (state.intake.path != expectedIntakePath || state.intake.hash.value != sha256(intakeBytes)) {
            return invalidData("Authoring intake binding is invalid")
        }
        val duplicateRevision = state.revisions
            .filter { it.disposition == RecordDisposition.CURRENT }
            .groupingBy { it.artifactId }
            .eachCount()
            .any { it.value != 1 }
        if (duplicateRevision) return invalidData("More than one current artifact revision exists")
        if (state.questionRounds.count { it.disposition == RecordDisposition.CURRENT } > 1) {
            return invalidData("More than one current question round exists")
        }
        if (state.revisions.groupBy { it.artifactId to it.revision }.any { it.value.size > 1 }) {
            return invalidData("Duplicate artifact revision identity")
        }
        if (state.questionRounds.map { it.id }.distinct().size != state.questionRounds.size) {
            return invalidData("Duplicate question round identity")
        }
        return SddResult.Success(Unit)
    }

    private fun validateBindings(repository: Path, bindings: List<ContentBinding>): SddResult<Unit> {
        if (bindings != bindings.sortedBindings()) return invalidData("Content binding ordering is invalid")
        if (bindings.map { it.path }.distinct().size != bindings.size) {
            return invalidData("Duplicate content binding path")
        }
        bindings.forEach { binding ->
            if (!validHash(binding.hash.value) || '\\' in binding.path) {
                return invalidData("Content binding is invalid")
            }
            val relative = runCatching { Path.of(binding.path) }.getOrNull()
                ?: return invalidData("Content binding path is invalid")
            if (relative.isAbsolute || relative.normalize().startsWith("..") ||
                relative.none() || relative.any { it.toString() == "." || it.toString() == ".." }
            ) {
                return invalidData("Content binding path escapes repository root")
            }
            val resolved = repository.resolve(relative).normalize()
            validateContained(repository, resolved).let { if (it is SddResult.Failure) return it }
        }
        return SddResult.Success(Unit)
    }

    private fun List<ContentBinding>.sortedBindings(): List<ContentBinding> =
        sortedWith(compareBy(ContentBinding::path, { it.hash.value }))

    private fun invalidId(value: String): SddResult.Failure? =
        if (RuntimeIdentifierPolicy.isValid(value)) null else failure(
            FailureCode.INVALID_IDENTIFIER,
            "Invalid authoring identifier",
        )

    private fun validHash(value: String): Boolean = SHA256.matches(value)
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun invalidData(message: String): SddResult.Failure =
        failure(FailureCode.RUNTIME_DATA_INVALID, message)

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))

    private companion object {
        const val FORMAT_VERSION = 1
        const val INTAKE_FILE = "intake.md"
        const val STATE_FILE = "authoring-state.json"
        val SHA256 = Regex("[0-9a-f]{64}")
        val JSON = Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = false
            isLenient = false
        }
    }
}

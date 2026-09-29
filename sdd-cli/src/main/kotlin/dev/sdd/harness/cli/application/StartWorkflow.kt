package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.StartReceiptStore
import dev.sdd.harness.core.authoring.AuthoringPlan
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.openspec.OpenSpecCli
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID

internal class StartWorkflow(
    private val openSpec: OpenSpecCli,
    private val resolver: AuthoringPlanResolver,
    private val authoringStore: FileAuthoringStore,
    private val receipts: StartReceiptStore,
    private val lock: ChangeLock,
) {
    fun start(root: Path, request: StartRequest): SddResult<StartOutcome> {
        if (!RuntimeIdentifierPolicy.isValid(request.changeId.value) ||
            !RuntimeIdentifierPolicy.isValid(request.schemaName)
        ) return failure(FailureCode.INVALID_IDENTIFIER, "Invalid start identifier")
        val repository = root.toAbsolutePath().normalize()
        if (!Files.isDirectory(repository, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(repository)) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Invalid repository root")
        }
        val goalHash = hash(request.goalBytes)
        return lock.withLock(repository, request.changeId) {
            startLocked(repository, request, goalHash)
        }
    }

    private fun startLocked(root: Path, request: StartRequest, goalHash: ArtifactHash): SddResult<StartOutcome> {
        val receipt = when (val loaded = receipts.load(root, request.changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value
        }
        if (receipt != null) {
            if (receipt.schemaName != request.schemaName || receipt.goalHash != goalHash) {
                return failure(FailureCode.AUTHORING_START_CONFLICT, "Start input differs from existing change")
            }
            return resume(root, request, receipt)
        }
        safeChangePath(root, request.changeId).let { if (it is SddResult.Failure) return it }
        val existing = when (val loaded = authoringStore.load(root, request.changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value
        }
        if (existing != null || Files.exists(changeRoot(root, request.changeId), LinkOption.NOFOLLOW_LINKS)) {
            return failure(FailureCode.AUTHORING_CHANGE_ALREADY_EXISTS, "Change already exists without a start receipt")
        }
        val required = setOf("schemas", "new change", "status", "instructions", "validate")
        when (val result = openSpec.capabilities(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> if (!result.value.commands.containsAll(required)) {
                return failure(FailureCode.OPENSPEC_CLI_INCOMPATIBLE, "OpenSpec CLI lacks required commands")
            }
        }
        val schemas = when (val result = openSpec.schemas(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (schemas.none { it.name == request.schemaName }) {
            return failure(FailureCode.SCHEMA_MAPPING_INVALID, "Requested OpenSpec schema does not exist")
        }
        val config = when (val result = readConfig(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val preflight = when (val result = createPreflight(root, request, goalHash)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        try {
            when (val created = openSpec.createChange(preflight, request.changeId, request.schemaName)) {
                is SddResult.Failure -> return created
                is SddResult.Success -> validateCreated(preflight, request, created.value.changeRoot).let {
                    if (it is SddResult.Failure) return it
                }
            }
            val plan = when (val result = resolvePlan(preflight, request, config)) {
                is SddResult.Failure -> return result
                is SddResult.Success -> result.value
            }
            val scaffold = when (val result = scaffold(preflight, request.changeId)) {
                is SddResult.Failure -> return result
                is SddResult.Success -> result.value
            }
            val prepared = StartReceipt(1, request.changeId, request.schemaName, goalHash,
                plan.schema.graphHash, scaffold, StartPhase.PREPARED)
            receipts.save(root, prepared).let { if (it is SddResult.Failure) return it }
            when (val created = openSpec.createChange(root, request.changeId, request.schemaName)) {
                is SddResult.Failure -> return created
                is SddResult.Success -> validateCreated(root, request, created.value.changeRoot).let {
                    if (it is SddResult.Failure) return it
                }
            }
            return resume(root, request, prepared, recovered = false)
        } finally {
            deletePreflight(preflight)
        }
    }

    private fun resume(
        root: Path,
        request: StartRequest,
        receipt: StartReceipt,
        recovered: Boolean = true,
    ): SddResult<StartOutcome> {
        val existing = when (val result = authoringStore.load(root, request.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (existing != null) {
            if (!existing.intakeBytes.contentEquals(request.goalBytes) || existing.state.schemaName != request.schemaName) {
                return failure(FailureCode.AUTHORING_START_CONFLICT, "Existing authoring state differs")
            }
            if (existing.state.graphHash != receipt.graphHash) {
                return failure(FailureCode.AUTHORING_START_CONFLICT, "Existing authoring graph differs from receipt")
            }
            verifyScaffold(root, receipt).let { if (it is SddResult.Failure) return it }
            if (receipt.phase != StartPhase.COMPLETE) {
                receipts.save(root, receipt.copy(phase = StartPhase.COMPLETE)).let {
                    if (it is SddResult.Failure) return it
                }
            }
            return SddResult.Success(StartOutcome(request.changeId, request.schemaName, true))
        }
        val canonical = changeRoot(root, request.changeId)
        if (!Files.exists(canonical, LinkOption.NOFOLLOW_LINKS) && receipt.phase == StartPhase.PREPARED) {
            when (val created = openSpec.createChange(root, request.changeId, request.schemaName)) {
                is SddResult.Failure -> return created
                is SddResult.Success -> validateCreated(root, request, created.value.changeRoot).let {
                    if (it is SddResult.Failure) return it
                }
            }
        }
        if (!Files.isDirectory(canonical, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(canonical)) {
            return failure(FailureCode.AUTHORING_START_CONFLICT, "OpenSpec change is missing or unsafe")
        }
        verifyScaffold(root, receipt).let { if (it is SddResult.Failure) return it }
        val actualScaffold = when (val result = scaffold(root, request.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (actualScaffold != receipt.expectedScaffold) {
            return failure(FailureCode.AUTHORING_START_CONFLICT, "OpenSpec scaffold contains unexpected changes")
        }
        val config = when (val result = readConfig(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val plan = when (val result = resolvePlan(root, request, config)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (plan.schema.graphHash != receipt.graphHash) {
            rollbackUnchangedScaffold(root, receipt).let { if (it is SddResult.Failure) return it }
            return failure(FailureCode.STALE_CONFIGURATION, "OpenSpec graph changed after preflight")
        }
        val createdReceipt = receipt.copy(phase = StartPhase.CHANGE_CREATED)
        receipts.save(root, createdReceipt).let { if (it is SddResult.Failure) return it }
        val state = AuthoringState(
            request.changeId, request.schemaName, plan.semanticMappingHash(), plan.schema.graphHash,
            ContentBinding(".sdd/changes/${request.changeId.value}/intake.md", hash(request.goalBytes)),
            emptyList(), emptyList(), emptyList(),
        )
        authoringStore.create(root, request.changeId, request.goalBytes, state).let {
            if (it is SddResult.Failure) return it
        }
        receipts.save(root, createdReceipt.copy(phase = StartPhase.COMPLETE)).let {
            if (it is SddResult.Failure) return it
        }
        return SddResult.Success(StartOutcome(request.changeId, request.schemaName, recovered))
    }

    private fun resolvePlan(root: Path, request: StartRequest, config: ByteArray?): SddResult<AuthoringPlan> {
        val status = when (val result = openSpec.status(root, request.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (status.changeId != request.changeId || status.schemaName != request.schemaName) {
            return failure(FailureCode.OPENSPEC_OUTPUT_INVALID, "OpenSpec status identity mismatch")
        }
        val instructions = mutableMapOf<AuthoringArtifactId, dev.sdd.harness.openspec.OpenSpecInstructions>()
        for (artifact in status.artifacts) {
            when (val result = openSpec.instructions(root, request.changeId, artifact.id)) {
                is SddResult.Failure -> return result
                is SddResult.Success -> instructions[artifact.id] = result.value
            }
        }
        return resolver.resolve(status, instructions, config)
    }

    private fun validateCreated(root: Path, request: StartRequest, returned: Path): SddResult<Unit> {
        val expected = changeRoot(root, request.changeId)
        safeChangePath(root, request.changeId).let { if (it is SddResult.Failure) return it }
        val resolved = if (returned.isAbsolute) returned.normalize() else root.resolve(returned).normalize()
        if (returned.any { it.toString() == ".." } || resolved != expected ||
            !Files.isDirectory(expected, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(expected)
        ) return failure(FailureCode.OPENSPEC_OUTPUT_INVALID, "OpenSpec returned an unsafe change root")
        return SddResult.Success(Unit)
    }

    private fun readConfig(root: Path): SddResult<ByteArray?> {
        val path = root.resolve(".sdd/authoring.json")
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return SddResult.Success(null)
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path.parent)) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Authoring config path is unsafe")
        }
        return try { SddResult.Success(Files.readAllBytes(path)) }
        catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not read authoring config") }
    }

    private fun createPreflight(root: Path, request: StartRequest, goalHash: ArtifactHash): SddResult<Path> {
        var created: Path? = null
        return try {
        var parent = root
        for (name in listOf(".sdd", "runtime", "preflight")) {
            parent = parent.resolve(name)
            if (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(parent)
            if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(parent)) {
                throw IllegalArgumentException("Preflight path is unsafe")
            }
        }
        val preflight = Files.createDirectory(parent.resolve("${request.changeId.value}-${goalHash.value.take(12)}-${UUID.randomUUID()}"))
        created = preflight
        for (relative in listOf("openspec/config.yaml", "openspec/config.yml", "openspec/schemas", ".sdd/authoring.json")) {
            val source = root.resolve(relative)
            if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) continue
            var component = root
            for (part in Path.of(relative)) {
                component = component.resolve(part)
                if (Files.isSymbolicLink(component)) throw IllegalArgumentException("Preflight input path is unsafe")
            }
            val destination = preflight.resolve(relative)
            if (Files.isSymbolicLink(source)) throw IllegalArgumentException("Preflight input is a symbolic link")
            if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                Files.walk(source).use { paths ->
                    paths.forEach { entry ->
                        if (Files.isSymbolicLink(entry)) throw IllegalArgumentException("Preflight input is a symbolic link")
                        val target = destination.resolve(source.relativize(entry))
                        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) Files.createDirectories(target)
                        else if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                            Files.createDirectories(target.parent)
                            Files.copy(entry, target)
                        } else throw IllegalArgumentException("Preflight input is not regular")
                    }
                }
            } else if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectories(destination.parent)
                Files.copy(source, destination)
            } else throw IllegalArgumentException("Preflight input is not regular")
        }
        SddResult.Success(preflight)
        } catch (_: IllegalArgumentException) {
            created?.let(::deletePreflight)
            failure(FailureCode.RUNTIME_DATA_INVALID, "Preflight input is unsafe")
        } catch (_: Exception) {
            created?.let(::deletePreflight)
            failure(FailureCode.IO_FAILURE, "Could not prepare OpenSpec preflight")
        }
    }

    private fun scaffold(root: Path, changeId: ChangeId): SddResult<List<ContentBinding>> {
        val change = changeRoot(root, changeId)
        return try {
            val files = Files.walk(change).use { paths ->
                paths.filter {
                    if (Files.isSymbolicLink(it) ||
                        (!Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS))
                    ) throw IllegalStateException("Unsafe OpenSpec scaffold entry")
                    Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS)
                }
                    .map { ContentBinding(root.relativize(it).joinToString("/"), hash(Files.readAllBytes(it))) }
                    .toList().sortedBy { it.path }
            }
            if (files.isEmpty()) failure(FailureCode.OPENSPEC_OUTPUT_INVALID, "OpenSpec scaffold is empty")
            else SddResult.Success(files)
        } catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not inspect OpenSpec scaffold") }
    }

    private fun verifyScaffold(root: Path, receipt: StartReceipt): SddResult<Unit> {
        safeChangePath(root, receipt.changeId).let { if (it is SddResult.Failure) return it }
        if (receipt.expectedScaffold.isEmpty()) return failure(FailureCode.RUNTIME_DATA_INVALID, "Start receipt has no scaffold")
        val expectedRoot = "openspec/changes/${receipt.changeId.value}/"
        for (binding in receipt.expectedScaffold) {
            if (!binding.path.startsWith(expectedRoot)) return failure(FailureCode.RUNTIME_DATA_INVALID, "Start receipt path is invalid")
            val target = root.resolve(binding.path).normalize()
            if (!target.startsWith(changeRoot(root, receipt.changeId)) ||
                !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target)
            ) return failure(FailureCode.AUTHORING_START_CONFLICT, "OpenSpec scaffold changed")
            val actual = try { hash(Files.readAllBytes(target)) } catch (_: Exception) {
                return failure(FailureCode.IO_FAILURE, "Could not inspect OpenSpec scaffold")
            }
            if (actual != binding.hash) return failure(FailureCode.AUTHORING_START_CONFLICT, "OpenSpec scaffold changed")
        }
        return SddResult.Success(Unit)
    }

    private fun rollbackUnchangedScaffold(root: Path, receipt: StartReceipt): SddResult<Unit> {
        verifyScaffold(root, receipt).let { if (it is SddResult.Failure) return it }
        val change = changeRoot(root, receipt.changeId)
        val expectedFiles = receipt.expectedScaffold.map { root.resolve(it.path).normalize() }.toSet()
        val allowedDirectories = expectedFiles.flatMap { file ->
            generateSequence(file.parent) { it.parent }.takeWhile { it.startsWith(change) }.toList()
        }.toSet() + change
        val entries = try { Files.walk(change).use { it.toList() } }
        catch (_: Exception) { return failure(FailureCode.IO_FAILURE, "Could not inspect OpenSpec scaffold") }
        if (entries.any { entry ->
                Files.isSymbolicLink(entry) ||
                    (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) && entry !in expectedFiles) ||
                    (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS) && entry !in allowedDirectories) ||
                    (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))
            }
        ) return failure(FailureCode.AUTHORING_START_CONFLICT, "OpenSpec scaffold contains external changes")
        return try {
            entries.sortedWith(compareByDescending<Path> { it.nameCount }).forEach(Files::delete)
            receipts.delete(root, receipt.changeId)
        } catch (_: Exception) { failure(FailureCode.IO_FAILURE, "Could not roll back unchanged OpenSpec scaffold") }
    }

    private fun deletePreflight(path: Path) {
        runCatching {
            Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }

    private fun changeRoot(root: Path, id: ChangeId) = root.resolve("openspec/changes/${id.value}").normalize()
    private fun safeChangePath(root: Path, id: ChangeId): SddResult<Unit> {
        var current = root
        for (part in listOf("openspec", "changes", id.value)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(current)) {
                return failure(FailureCode.RUNTIME_DATA_INVALID, "OpenSpec change path contains a symbolic link")
            }
        }
        return SddResult.Success(Unit)
    }
    private fun hash(bytes: ByteArray) = ArtifactHash(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
    private fun failure(code: FailureCode, message: String) = SddResult.Failure(SddFailure(code, message))
}

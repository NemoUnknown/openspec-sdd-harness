package dev.sdd.harness.agent.generic

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.agent.AuthoringExecutionContract
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.isDirectory
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

public data class GenericExecutionRecord(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val workflowVersion: String,
    val roleId: RoleId,
    val roleVersion: String,
    val revision: RepositoryRevision,
    val contextInputs: List<EvidenceInput>,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val createdAt: Instant,
    val directory: Path,
    val authoring: AuthoringExecutionContract? = null,
)

public class GenericExecutionReader {
    public fun load(root: Path, executionId: ExecutionId): SddResult<GenericExecutionRecord> {
        val directoryResult = resolveExecutionDirectory(root, executionId, createExecutionsRoot = false)
        if (directoryResult is SddResult.Failure) return directoryResult
        val directory = (directoryResult as SddResult.Success).value
        if (!directory.isDirectory()) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
        }

        val manifest = directory.resolve("manifest.json")
        val manifestContent = try {
            val realDirectory = directory.toRealPath()
            val realManifest = manifest.toRealPath()
            if (!realManifest.startsWith(realDirectory)) {
                return failure(FailureCode.RUNTIME_DATA_INVALID, "Execution manifest escapes its execution directory")
            }
            Files.readString(manifest)
        } catch (_: NoSuchFileException) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Execution manifest is missing")
        } catch (error: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read execution manifest: ${error.message}")
        }
        return try {
            val manifest = Json.decodeFromString<ExecutionManifestJson>(manifestContent)
            if (manifest.executionId != executionId.value) {
                return failure(
                    FailureCode.EXECUTION_ID_MISMATCH,
                    "Expected execution '${executionId.value}', received '${manifest.executionId}'",
                )
            }
            SddResult.Success(
                GenericExecutionRecord(
                    executionId = ExecutionId(manifest.executionId),
                    changeId = ChangeId(manifest.changeId),
                    workflowVersion = manifest.workflowVersion,
                    roleId = RoleId(manifest.role.id),
                    roleVersion = manifest.role.version,
                    revision = RepositoryRevision(
                        manifest.revision.commitId,
                        manifest.revision.changedPaths,
                        manifest.revision.snapshotHash,
                    ),
                    contextInputs = manifest.context.map { EvidenceInput(it.path, ArtifactHash(it.hash)) },
                    outputSchemaId = manifest.output.schemaId,
                    outputSchemaHash = manifest.output.schemaHash,
                    createdAt = Instant.parse(manifest.createdAt),
                    directory = directory,
                    authoring = manifest.authoring?.toContract(),
                ),
            )
        } catch (error: Exception) {
            failure(FailureCode.RUNTIME_DATA_INVALID, "Execution manifest is invalid: ${error.message}")
        }
    }
}

internal fun resolveExecutionDirectory(
    root: Path,
    executionId: ExecutionId,
    createExecutionsRoot: Boolean,
): SddResult<Path> {
    if (!RuntimeIdentifierPolicy.isValid(executionId.value)) {
        return failure(FailureCode.INVALID_IDENTIFIER, "Execution identifier '${executionId.value}' is invalid")
    }

    return try {
        val repositoryRoot = root.toRealPath()
        val executionRoot = root.normalize().resolve(".sdd/runtime/executions").normalize()
        if (!executionRoot.startsWith(root.normalize())) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Execution identifier '${executionId.value}' is invalid")
        }
        listOf(
            root.normalize().resolve(".sdd"),
            root.normalize().resolve(".sdd/runtime"),
            executionRoot,
        ).forEach { component ->
            if (Files.exists(component, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !component.toRealPath().startsWith(repositoryRoot)) {
                return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
            }
        }
        if (createExecutionsRoot) Files.createDirectories(executionRoot)
        if (!executionRoot.isDirectory()) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
        }
        val realExecutionRoot = executionRoot.toRealPath()
        if (!realExecutionRoot.startsWith(repositoryRoot)) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
        }
        val directory = executionRoot.resolve(executionId.value).normalize()
        if (!directory.startsWith(executionRoot)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Execution identifier '${executionId.value}' is invalid")
        }
        if (Files.exists(directory)) {
            val realDirectory = directory.toRealPath()
            if (!realDirectory.startsWith(realExecutionRoot)) {
                return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
            }
        }
        SddResult.Success(directory)
    } catch (_: NoSuchFileException) {
        failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${executionId.value}' was not found")
    } catch (error: Exception) {
        failure(FailureCode.IO_FAILURE, "Could not resolve execution '${executionId.value}': ${error.message}")
    }
}

private fun failure(code: FailureCode, message: String): SddResult.Failure =
    SddResult.Failure(SddFailure(code, message))

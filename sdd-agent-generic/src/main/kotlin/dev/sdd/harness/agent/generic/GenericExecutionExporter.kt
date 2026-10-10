package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.ExecutionPackage
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

public data class ExportedExecution(val directory: Path)

public class GenericExecutionExporter {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
    }

    public fun export(root: Path, executionPackage: ExecutionPackage): SddResult<ExportedExecution> {
        val targetResult = resolveExecutionDirectory(root, executionPackage.executionId, createExecutionsRoot = true)
        if (targetResult is SddResult.Failure) return targetResult
        val target = (targetResult as SddResult.Success).value
        val executions = target.parent
        val temporary = executions.resolve(".${executionPackage.executionId.value}.tmp-${UUID.randomUUID()}")
        return try {
            temporary.createDirectories()
            temporary.resolve("task.md").writeText(executionPackage.task.instructions)
            temporary.resolve("output.schema.json").writeText(executionPackage.outputContract.schema)
            if (executionPackage.authoring != null) temporary.resolve("candidate").createDirectories()

            val repositoryRoot = root.toRealPath()
            executionPackage.context.sortedBy { it.relativePath.joinToString("/") }.forEach { resource ->
                require(resource.source.toRealPath().startsWith(repositoryRoot)) {
                    "context source escapes repository root"
                }
                val contextDirectory = temporary.resolve("context").normalize()
                val destination = contextDirectory.resolve(resource.relativePath).normalize()
                require(!resource.relativePath.isAbsolute && destination.startsWith(contextDirectory)) {
                    "context path escapes context directory"
                }
                destination.parent.createDirectories()
                Files.copy(resource.source, destination)
            }

            val manifest = executionPackage.toManifest()
            temporary.resolve("manifest.json").writeText(json.encodeToString(manifest) + "\n")
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
            SddResult.Success(ExportedExecution(target))
        } catch (error: Exception) {
            deleteTemporary(temporary)
            SddResult.Failure(
                SddFailure(FailureCode.IO_FAILURE, "Could not export execution: ${error.message}"),
            )
        }
    }

    private fun ExecutionPackage.toManifest(): ExecutionManifestJson = ExecutionManifestJson(
        executionId = executionId.value,
        changeId = changeId.value,
        workflowVersion = workflowVersion,
        role = RoleJson(role.id.value, role.version),
        revision = RevisionJson(revision.commitId, revision.changedPaths.sorted(), revision.snapshotHash),
        context = context.sortedBy { it.relativePath.joinToString("/") }.map {
            ContextJson(it.relativePath.joinToString("/"), it.hash.value, it.reason)
        },
        output = OutputJson(outputContract.schemaId, sha256(outputContract.schema.toByteArray())),
        permissions = PermissionsJson(
            permissions.repositoryRead,
            permissions.repositoryWriteScopes,
            permissions.openspecRead,
            permissions.openspecWrite,
            permissions.shellMode.name,
            permissions.outputWriteScopes,
        ),
        createdAt = createdAt.toString(),
        authoring = authoring?.toJson(),
    )

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun deleteTemporary(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }
}

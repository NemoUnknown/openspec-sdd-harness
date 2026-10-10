package dev.sdd.harness.agent

import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.file.Path
import java.time.Instant

public data class ExecutionPackage(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val workflowVersion: String,
    val role: RoleDefinition,
    val task: TaskDefinition,
    val context: List<ContextResource>,
    val outputContract: OutputContract,
    val permissions: RolePermissions,
    val revision: RepositoryRevision,
    val createdAt: Instant,
    val authoring: AuthoringExecutionContract? = null,
)

public data class ContextResource(
    val source: Path,
    val relativePath: Path,
    val hash: ArtifactHash,
    val reason: String,
)

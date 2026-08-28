package dev.sdd.harness.core.evidence

import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.WorkflowId
import java.time.Instant

public data class EvidenceInput(
    val path: String,
    val hash: ArtifactHash,
)

public data class EvidenceBinding(
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val repositoryCommitId: String,
    val repositorySnapshotHash: String,
    val openSpecInputs: List<EvidenceInput>,
)

public data class Evidence(
    val id: EvidenceId,
    val gateId: GateId,
    val artifactId: ArtifactId,
    val artifactHash: ArtifactHash,
    val executionId: ExecutionId,
    val binding: EvidenceBinding,
    val createdAt: Instant,
)

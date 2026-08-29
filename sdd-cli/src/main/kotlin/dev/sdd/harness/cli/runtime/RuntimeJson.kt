package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.evidence.EvidenceBinding
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateBlockReason
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.*
import dev.sdd.harness.core.workflow.*
import java.nio.file.Path
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable internal data class StateEnvelopeJson(val formatVersion: Int = 1, val state: ChangeWorkflowStateJson)
@Serializable internal data class ChangeWorkflowStateJson(val changeId: String, val workflowId: String, val workflowVersion: String, val decisionState: WorkflowStateJson, val activeExecutionId: String? = null, val attempts: List<ExecutionAttemptJson>, val latestGateEvaluation: GateEvaluationJson? = null)
@Serializable internal data class WorkflowStateJson(val completedStages: List<String>, val satisfiedGates: List<String>, val completedActions: List<CompletedActionJson>)
@Serializable internal data class CompletedActionJson(val stage: String, val actionIndex: Int)
@Serializable internal data class ExecutionAttemptJson(val executionId: String, val fingerprint: ExecutionFingerprintJson, val disposition: String, val artifactId: String? = null, val gateEvaluation: GateEvaluationJson? = null)
@Serializable internal data class ExecutionFingerprintJson(val workflowId: String, val workflowVersion: String, val roleId: String, val roleVersion: String, val outputSchemaId: String, val outputSchemaHash: String, val repositoryCommitId: String, val repositorySnapshotHash: String, val openSpecInputs: List<EvidenceInputJson>)
@Serializable internal data class GateEvaluationJson(val gateId: String, val decision: String, val artifactId: String, val evidenceId: String? = null, val reasons: List<String>)
@Serializable internal data class EvidenceInputJson(val path: String, val hash: String)
@Serializable internal data class ArtifactJson(val id: String, val type: String, val location: String, val hash: String, val producedBy: String, val createdAt: String)
@Serializable internal data class EvidenceJson(val id: String, val gateId: String, val artifactId: String, val artifactHash: String, val executionId: String, val binding: EvidenceBindingJson, val createdAt: String)
@Serializable internal data class EvidenceBindingJson(val workflowId: String, val workflowVersion: String, val outputSchemaId: String, val outputSchemaHash: String, val repositoryCommitId: String, val repositorySnapshotHash: String, val openSpecInputs: List<EvidenceInputJson>)

internal fun ChangeWorkflowState.toJson() = ChangeWorkflowStateJson(changeId.value, workflowId.value, workflowVersion, WorkflowStateJson(decisionState.completedStages.map { it.value }.sorted(), decisionState.satisfiedGates.map { it.value }.sorted(), decisionState.completedActions.map { CompletedActionJson(it.stage.value, it.actionIndex) }.sortedWith(compareBy(CompletedActionJson::stage, CompletedActionJson::actionIndex))), activeExecutionId?.value, attempts.map { it.toJson() }, latestGateEvaluation?.toJson())
internal fun ChangeWorkflowStateJson.toState() = ChangeWorkflowState(ChangeId(changeId), WorkflowId(workflowId), workflowVersion, WorkflowState(decisionState.completedStages.map(::StageId).toSet(), decisionState.satisfiedGates.map(::GateId).toSet(), decisionState.completedActions.map { CompletedAction(StageId(it.stage), it.actionIndex) }.toSet()), activeExecutionId?.let(::ExecutionId), attempts.map { it.toAttempt() }, latestGateEvaluation?.toEvaluation())
private fun ExecutionAttempt.toJson() = ExecutionAttemptJson(executionId.value, fingerprint.toJson(), disposition.name, artifactId?.value, gateEvaluation?.toJson())
private fun ExecutionAttemptJson.toAttempt() = ExecutionAttempt(ExecutionId(executionId), fingerprint.toFingerprint(), AttemptDisposition.entries.single { it.name == disposition }, artifactId?.let(::ArtifactId), gateEvaluation?.toEvaluation())
private fun ExecutionFingerprint.toJson() = ExecutionFingerprintJson(workflowId.value, workflowVersion, roleId.value, roleVersion, outputSchemaId, outputSchemaHash, repositoryCommitId, repositorySnapshotHash, openSpecInputs.toJsonInputs())
private fun ExecutionFingerprintJson.toFingerprint() = ExecutionFingerprint(WorkflowId(workflowId), workflowVersion, RoleId(roleId), roleVersion, outputSchemaId, outputSchemaHash, repositoryCommitId, repositorySnapshotHash, openSpecInputs.map { it.toInput() })
private fun GateEvaluation.toJson() = GateEvaluationJson(gateId.value, decision.name, artifactId.value, evidenceId?.value, reasons.sortedBy { it.ordinal }.map { it.name })
private fun GateEvaluationJson.toEvaluation() = GateEvaluation(GateId(gateId), GateDecision.entries.single { it.name == decision }, ArtifactId(artifactId), evidenceId?.let(::EvidenceId), reasons.map { name -> GateBlockReason.entries.single { it.name == name } }.toSet())
internal fun Artifact.toJson(location: String) = ArtifactJson(id.value, type.value, location, hash.value, producedBy.value, createdAt.toString())
internal fun ArtifactJson.toArtifact(root: Path): Artifact {
    val repository = root.toAbsolutePath().normalize()
    val repositoryReal = repository.toRealPath()
    val relative = Path.of(location)
    require(!relative.isAbsolute) { "artifact location must be repository-relative" }
    val resolved = repository.resolve(relative).normalize()
    require(resolved.startsWith(repository)) { "artifact location escapes repository root" }
    var current = repository
    repository.relativize(resolved).forEach { part ->
        current = current.resolve(part)
        if (java.nio.file.Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            require(current.toRealPath().startsWith(repositoryReal)) { "artifact location escapes repository root" }
        }
    }
    require(java.nio.file.Files.exists(resolved, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        "artifact location must exist"
    }
    require(!java.nio.file.Files.isSymbolicLink(resolved) && java.nio.file.Files.isRegularFile(
        resolved,
        java.nio.file.LinkOption.NOFOLLOW_LINKS,
    )) { "artifact location must be a regular non-symlink file" }
    require(resolved.toRealPath().startsWith(repositoryReal)) { "artifact location escapes repository root" }
    return Artifact(ArtifactId(id), ArtifactType(type), resolved, ArtifactHash(hash), ExecutionId(producedBy), Instant.parse(createdAt))
}
internal fun Evidence.toJson() = EvidenceJson(id.value, gateId.value, artifactId.value, artifactHash.value, executionId.value, binding.toJson(), createdAt.toString())
internal fun EvidenceJson.toEvidence() = Evidence(EvidenceId(id), GateId(gateId), ArtifactId(artifactId), ArtifactHash(artifactHash), ExecutionId(executionId), binding.toBinding(), Instant.parse(createdAt))
private fun EvidenceBinding.toJson() = EvidenceBindingJson(workflowId.value, workflowVersion, outputSchemaId, outputSchemaHash, repositoryCommitId, repositorySnapshotHash, openSpecInputs.toJsonInputs())
private fun EvidenceBindingJson.toBinding() = EvidenceBinding(WorkflowId(workflowId), workflowVersion, outputSchemaId, outputSchemaHash, repositoryCommitId, repositorySnapshotHash, openSpecInputs.map { it.toInput() })
private fun List<EvidenceInput>.toJsonInputs() = map { EvidenceInputJson(it.path, it.hash.value) }
private fun EvidenceInputJson.toInput() = EvidenceInput(path, ArtifactHash(hash))

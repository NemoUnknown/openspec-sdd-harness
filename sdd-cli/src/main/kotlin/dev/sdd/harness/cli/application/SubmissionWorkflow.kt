package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericExecutionRecord
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.evidence.EvidenceBinding
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.gate.ProjectContextGateEvaluator
import dev.sdd.harness.core.gate.ProjectContextGateInput
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.ArtifactType
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.core.workflow.WorkflowStateUpdater
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path

internal sealed interface SubmissionOutcome

internal data class QuestionSubmissionOutcome(
    val executionId: ExecutionId,
    val resultHash: String,
    val round: dev.sdd.harness.core.authoring.QuestionRound,
) : SubmissionOutcome

internal data class AuthoringSubmissionOutcome(
    val executionId: ExecutionId,
    val resultHash: String,
    val bindings: List<dev.sdd.harness.core.authoring.ContentBinding>,
    val artifactId: dev.sdd.harness.core.id.AuthoringArtifactId,
) : SubmissionOutcome

internal data class SubmissionWorkflowOutcome(
    val executionId: ExecutionId,
    val resultHash: String,
    val gateEvaluation: GateEvaluation,
) : SubmissionOutcome

internal class SubmissionWorkflow(
    private val reader: GenericExecutionReader,
    private val submissions: GenericSubmissionService,
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val store: FileRuntimeStore,
    private val changeLock: ChangeLock,
    private val authoring: AuthoringSubmissionWorkflow? = null,
    private val evaluator: ProjectContextGateEvaluator = ProjectContextGateEvaluator(),
    private val updater: WorkflowStateUpdater = WorkflowStateUpdater(),
) {
    fun submit(
        root: Path,
        executionId: ExecutionId,
        resultFile: Path,
    ): SddResult<SubmissionOutcome> {
        val initialRecordResult = reader.load(root, executionId)
        if (initialRecordResult is SddResult.Failure) return initialRecordResult
        val initialRecord = (initialRecordResult as SddResult.Success).value
        invalidId(initialRecord.changeId.value)?.let { return it }
        val artifactId = artifactId(executionId)
        val evidenceId = evidenceId(executionId)
        invalidId(artifactId.value)?.let { return it }
        invalidId(evidenceId.value)?.let { return it }

        return changeLock.withLock(root, initialRecord.changeId) {
            val recordResult = reader.load(root, executionId)
            if (recordResult is SddResult.Failure) return@withLock recordResult
            val record = (recordResult as SddResult.Success).value
            if (record.changeId != initialRecord.changeId) {
                return@withLock failure(
                    FailureCode.RUNTIME_DATA_INVALID,
                    "Execution change ID changed while acquiring its lock",
                )
            }
            if (record.authoring != null) {
                return@withLock authoring?.submit(root, record, resultFile)
                    ?: failure(FailureCode.RUNTIME_CONFLICT, "Authoring submission is not configured")
            }

            val stateResult = store.loadState(root, record.changeId)
            if (stateResult is SddResult.Failure) return@withLock stateResult
            val persistedState = (stateResult as SddResult.Success).value
            if (persistedState != null &&
                (persistedState.workflowId != FeatureWorkflow.id ||
                    persistedState.workflowVersion != FeatureWorkflow.VERSION)
            ) {
                return@withLock failure(
                    FailureCode.RUNTIME_DATA_INVALID,
                    "Persisted workflow identity is not supported",
                )
            }
            if (persistedState != null && !isEligibleSubmissionTarget(persistedState, executionId)) {
                return@withLock failure(
                    FailureCode.RUNTIME_CONFLICT,
                    "Execution '${executionId.value}' is not the current submission target",
                )
            }
            val state = persistedState ?: ChangeWorkflowState.initial(
                record.changeId,
                FeatureWorkflow.id,
                FeatureWorkflow.VERSION,
            )
            val recordFingerprint = fingerprintFrom(record)
            val persistedAttempt = persistedState?.attempts?.singleOrNull { it.executionId == executionId }
            if (persistedAttempt != null && hasAuthoritativeBindingMismatch(
                    persistedAttempt.fingerprint,
                    recordFingerprint,
                )
            ) {
                return@withLock failure(
                    FailureCode.RUNTIME_CONFLICT,
                    "Execution '${executionId.value}' manifest conflicts with its persisted attempt fingerprint",
                )
            }
            val transitionFingerprint = persistedAttempt?.fingerprint ?: recordFingerprint

            val receiptResult = submissions.submit(root, executionId, resultFile, ProjectExplorerResultValidator())
            if (receiptResult is SddResult.Failure) return@withLock receiptResult
            val receipt = (receiptResult as SddResult.Success).value
            val artifact = Artifact(
                id = artifactId,
                type = ArtifactType("project-context"),
                location = receipt.resultFile,
                hash = ArtifactHash(receipt.resultHash),
                producedBy = executionId,
                createdAt = receipt.acceptedAt,
            )
            val artifactSaved = store.saveArtifact(root, artifact)
            if (artifactSaved is SddResult.Failure) return@withLock artifactSaved

            val revisionResult = revisionSource.capture(root)
            if (revisionResult is SddResult.Failure) return@withLock revisionResult
            val currentRevision = (revisionResult as SddResult.Success).value
            val currentInputs = when (val bundle = changeSource.load(root, record.changeId)) {
                is SddResult.Success -> bundle.value.artifacts
                    .map { EvidenceInput(it.path.joinToString("/"), it.hash) }
                    .sortedBy(EvidenceInput::path)
                is SddResult.Failure -> if (bundle.failure.code == FailureCode.CHANGE_NOT_FOUND) {
                    null
                } else {
                    return@withLock bundle
                }
            }
            val evaluation = evaluator.evaluate(
                ProjectContextGateInput(
                    artifactId = artifact.id,
                    evidenceId = evidenceId,
                    roleCompleted = receipt.status == RoleResultStatus.COMPLETED,
                    workflowMatches = record.workflowVersion == FeatureWorkflow.VERSION,
                    outputSchemaMatches = record.outputSchemaId == FeatureWorkflow.OUTPUT_SCHEMA_ID &&
                        record.outputSchemaHash == FeatureWorkflow.outputSchemaHash,
                    repositoryMatches = record.revision.snapshotHash == currentRevision.snapshotHash,
                    openSpecMatches = currentInputs != null && record.contextInputs == currentInputs,
                    unresolvedUserIntent = receipt.attributes.getValue("userIntentGapCount").toInt() > 0,
                ),
            )
            if (evaluation.decision == GateDecision.SATISFIED) {
                val saved = store.saveEvidence(
                    root,
                    evidenceFrom(record, artifact, requireNotNull(evaluation.evidenceId), receipt.acceptedAt),
                )
                if (saved is SddResult.Failure) return@withLock saved
            }

            val updated = updater.gateEvaluated(
                state = state,
                executionId = executionId,
                fingerprint = transitionFingerprint,
                stage = FeatureWorkflow.stageId,
                actionIndex = 0,
                evaluation = evaluation,
            )
            val stateSaved = store.saveState(root, updated)
            if (stateSaved is SddResult.Failure) return@withLock stateSaved
            SddResult.Success(SubmissionWorkflowOutcome(executionId, receipt.resultHash, evaluation))
        }
    }

    private fun fingerprintFrom(record: GenericExecutionRecord): ExecutionFingerprint = ExecutionFingerprint(
        workflowId = FeatureWorkflow.id,
        workflowVersion = record.workflowVersion,
        roleId = record.roleId,
        roleVersion = record.roleVersion,
        outputSchemaId = record.outputSchemaId,
        outputSchemaHash = record.outputSchemaHash,
        repositoryCommitId = record.revision.commitId,
        repositorySnapshotHash = record.revision.snapshotHash,
        openSpecInputs = record.contextInputs,
    )

    private fun hasAuthoritativeBindingMismatch(
        persisted: ExecutionFingerprint,
        record: ExecutionFingerprint,
    ): Boolean = persisted.workflowId != record.workflowId ||
        persisted.roleId != record.roleId ||
        persisted.roleVersion != record.roleVersion ||
        persisted.repositoryCommitId != record.repositoryCommitId ||
        persisted.repositorySnapshotHash != record.repositorySnapshotHash ||
        persisted.openSpecInputs != record.openSpecInputs

    private fun isEligibleSubmissionTarget(state: ChangeWorkflowState, executionId: ExecutionId): Boolean {
        val attempt = state.attempts.singleOrNull { it.executionId == executionId } ?: return false
        val activeExecutionId = state.activeExecutionId
        if (activeExecutionId != null) {
            return activeExecutionId == executionId && attempt.disposition == AttemptDisposition.ACTIVE
        }
        val latestAttempt = state.attempts.lastOrNull() ?: return false
        return latestAttempt.executionId == executionId &&
            (attempt.disposition == AttemptDisposition.BLOCKED ||
                attempt.disposition == AttemptDisposition.SATISFIED)
    }

    private fun evidenceFrom(
        record: GenericExecutionRecord,
        artifact: Artifact,
        evidenceId: EvidenceId,
        acceptedAt: java.time.Instant,
    ): Evidence = Evidence(
        id = evidenceId,
        gateId = FeatureWorkflow.gateId,
        artifactId = artifact.id,
        artifactHash = artifact.hash,
        executionId = artifact.producedBy,
        binding = EvidenceBinding(
            workflowId = FeatureWorkflow.id,
            workflowVersion = record.workflowVersion,
            outputSchemaId = record.outputSchemaId,
            outputSchemaHash = record.outputSchemaHash,
            repositoryCommitId = record.revision.commitId,
            repositorySnapshotHash = record.revision.snapshotHash,
            openSpecInputs = record.contextInputs,
        ),
        createdAt = acceptedAt,
    )

    private fun invalidId(value: String): SddResult.Failure? =
        if (RuntimeIdentifierPolicy.isValid(value)) null
        else failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $value")

    private fun artifactId(executionId: ExecutionId): ArtifactId =
        ArtifactId("project-context-${executionId.value}")

    private fun evidenceId(executionId: ExecutionId): EvidenceId =
        EvidenceId("project-context-valid-${executionId.value}")

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))
}

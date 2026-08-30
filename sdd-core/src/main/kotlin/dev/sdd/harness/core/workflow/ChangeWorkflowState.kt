package dev.sdd.harness.core.workflow

import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId

public data class ExecutionFingerprint(
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val roleId: RoleId,
    val roleVersion: String,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val repositoryCommitId: String,
    val repositorySnapshotHash: String,
    val openSpecInputs: List<EvidenceInput>,
)

public enum class AttemptDisposition {
    ACTIVE,
    SUPERSEDED,
    BLOCKED,
    SATISFIED,
}

public data class ExecutionAttempt(
    val executionId: ExecutionId,
    val fingerprint: ExecutionFingerprint,
    val disposition: AttemptDisposition,
    val artifactId: ArtifactId? = null,
    val gateEvaluation: GateEvaluation? = null,
)

public data class ChangeWorkflowState(
    val changeId: ChangeId,
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val decisionState: WorkflowState,
    val activeExecutionId: ExecutionId?,
    val attempts: List<ExecutionAttempt>,
    val latestGateEvaluation: GateEvaluation?,
) {
    public companion object {
        public fun initial(
            changeId: ChangeId,
            workflowId: WorkflowId,
            workflowVersion: String,
        ): ChangeWorkflowState = ChangeWorkflowState(
            changeId = changeId,
            workflowId = workflowId,
            workflowVersion = workflowVersion,
            decisionState = WorkflowState(
                completedStages = emptySet(),
                satisfiedGates = emptySet(),
                completedActions = emptySet(),
            ),
            activeExecutionId = null,
            attempts = emptyList(),
            latestGateEvaluation = null,
        )
    }
}

public class WorkflowStateUpdater {
    public fun executionStarted(
        state: ChangeWorkflowState,
        executionId: ExecutionId,
        fingerprint: ExecutionFingerprint,
    ): ChangeWorkflowState {
        val existingAttempt = state.attempts.firstOrNull { it.executionId == executionId }
        if (existingAttempt != null) {
            require(existingAttempt.fingerprint == fingerprint) {
                "Execution fingerprint conflicts with the existing attempt"
            }
            return state
        }

        return state.copy(
            activeExecutionId = executionId,
            attempts = state.attempts.map { attempt ->
                if (attempt.disposition == AttemptDisposition.ACTIVE) {
                    attempt.copy(disposition = AttemptDisposition.SUPERSEDED)
                } else {
                    attempt
                }
            } + ExecutionAttempt(
                executionId = executionId,
                fingerprint = fingerprint,
                disposition = AttemptDisposition.ACTIVE,
            ),
        )
    }

    public fun gateEvaluated(
        state: ChangeWorkflowState,
        executionId: ExecutionId,
        fingerprint: ExecutionFingerprint,
        stage: StageId,
        actionIndex: Int,
        evaluation: GateEvaluation,
    ): ChangeWorkflowState {
        evaluation.requireValid()
        val completed = evaluation.decision == GateDecision.SATISFIED
        val nextDecisionState = if (completed) {
            state.decisionState.copy(
                completedActions = state.decisionState.completedActions + CompletedAction(stage, actionIndex),
                satisfiedGates = state.decisionState.satisfiedGates + evaluation.gateId,
            )
        } else {
            state.decisionState
        }

        return state.copy(
            decisionState = nextDecisionState,
            activeExecutionId = state.activeExecutionId.takeUnless { it == executionId },
            attempts = replaceOrAppendAttempt(state.attempts, executionId, fingerprint, evaluation),
            latestGateEvaluation = evaluation,
        )
    }

    private fun replaceOrAppendAttempt(
        attempts: List<ExecutionAttempt>,
        executionId: ExecutionId,
        fingerprint: ExecutionFingerprint,
        evaluation: GateEvaluation,
    ): List<ExecutionAttempt> {
        val evaluationAttempt = ExecutionAttempt(
            executionId = executionId,
            fingerprint = fingerprint,
            disposition = if (evaluation.decision == GateDecision.SATISFIED) {
                AttemptDisposition.SATISFIED
            } else {
                AttemptDisposition.BLOCKED
            },
            artifactId = evaluation.artifactId,
            gateEvaluation = evaluation,
        )
        val existingIndex = attempts.indexOfFirst { it.executionId == executionId }
        if (existingIndex == -1) return attempts + evaluationAttempt

        require(attempts[existingIndex].fingerprint == fingerprint) {
            "Execution fingerprint conflicts with the existing attempt"
        }
        return attempts.mapIndexed { index, attempt ->
            if (index == existingIndex) evaluationAttempt else attempt
        }
    }
}

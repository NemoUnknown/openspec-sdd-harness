package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ArtifactRevision
import dev.sdd.harness.core.authoring.AuthoringDecider
import dev.sdd.harness.core.authoring.AuthoringNext
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.NextAction
import dev.sdd.harness.core.workflow.NextActionDecider
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path

internal data class ChangeStatus(
    val changeId: ChangeId,
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val stageId: StageId,
    val activeExecutionId: ExecutionId?,
    val lastExecutionId: ExecutionId?,
    val gateEvaluation: GateEvaluation?,
    val nextAction: NextAction,
    val deliveryDecisions: List<ApprovalDecision>? = null,
    val externalEdits: List<ArtifactRevision> = emptyList(),
)

internal class StatusQuery(
    private val changeSource: ChangeSource,
    private val store: FileRuntimeStore,
    private val decider: NextActionDecider = NextActionDecider(),
    private val authoringStore: FileAuthoringStore? = null,
    private val openSpec: OpenSpecCli? = null,
    private val revisionSource: RevisionSource? = null,
) {
    fun status(root: Path, changeId: ChangeId): SddResult<ChangeStatus> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: ${changeId.value}")
        }
        val bundle = when (val change = changeSource.load(root, changeId)) {
            is SddResult.Failure -> return change
            is SddResult.Success -> change.value
        }
        val state = when (val loaded = store.loadState(root, changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value ?: ChangeWorkflowState.initial(
                changeId,
                FeatureWorkflow.id,
                FeatureWorkflow.VERSION,
            )
        }
        if (state.workflowId != FeatureWorkflow.id || state.workflowVersion != FeatureWorkflow.VERSION) {
            return failure(
                FailureCode.RUNTIME_DATA_INVALID,
                "Persisted workflow identity is not supported",
            )
        }
        val next = decider.decide(FeatureWorkflow.definition, state.decisionState)
        val authoring = authoringStore?.let { source ->
            when (val loaded = source.load(root, changeId)) {
                is SddResult.Failure -> return loaded
                is SddResult.Success -> loaded.value?.state
            }
        }
        if (authoring != null && openSpec != null) {
            val plan = when (val resolved = AuthoringContext(openSpec).resolve(root, changeId, authoring)) {
                is SddResult.Failure -> return resolved
                is SddResult.Success -> resolved.value.plan
            }
            when (val inspected = AuthoringDriftReconciler(openSpec).inspect(root, plan, authoring)) {
                is SddResult.Failure -> return inspected
                is SddResult.Success -> when (val drift = inspected.value) {
                    DriftInspection.Clean -> Unit
                    is DriftInspection.Invalid -> return SddResult.Failure(drift.failure)
                    is DriftInspection.ValidExternalRevisions -> return SddResult.Success(state.toStatus(next, externalEdits = drift.revisions))
                }
            }
            val gateSatisfied = state.decisionState.satisfiedGates.contains(FeatureWorkflow.gateId)
            if (AuthoringDecider().decide(plan, authoring, gateSatisfied) == AuthoringNext.ReadyForDelivery) {
                val proposalExecution = authoring.revisions.lastOrNull {
                    it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
                }?.executionId ?: return failure(FailureCode.APPROVAL_STALE, "Delivery proposal has no current execution")
                val baseline = when (val loaded = AuthoringFreshnessStore().load(root, changeId)) {
                    is SddResult.Failure -> return loaded
                    is SddResult.Success -> loaded.value ?: return failure(FailureCode.APPROVAL_STALE, "Delivery freshness is unavailable")
                }
                val revision = when (val captured = revisionSource?.capture(root)) {
                    is SddResult.Failure -> return captured
                    is SddResult.Success -> captured.value
                    null -> return failure(FailureCode.RUNTIME_DATA_INVALID, "Delivery revision source is unavailable")
                }
                if (!baseline.matches(proposalExecution, revision, bundle)) {
                    return failure(FailureCode.APPROVAL_STALE, "Delivery source inputs changed")
                }
                return when (val decisions = currentDeliveryDecisions(authoring, plan)) {
                    is SddResult.Failure -> decisions
                    is SddResult.Success -> SddResult.Success(state.toStatus(next, decisions.value))
                }
            }
        }
        return SddResult.Success(state.toStatus(next))
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))
}

internal fun ChangeWorkflowState.toStatus(next: NextAction, deliveryDecisions: List<ApprovalDecision>? = null,
                                           externalEdits: List<ArtifactRevision> = emptyList()): ChangeStatus = ChangeStatus(
    changeId = changeId,
    workflowId = workflowId,
    workflowVersion = workflowVersion,
    stageId = FeatureWorkflow.stageId,
    activeExecutionId = activeExecutionId,
    lastExecutionId = attempts.lastOrNull()?.executionId,
    gateEvaluation = latestGateEvaluation,
    nextAction = next,
    deliveryDecisions = deliveryDecisions,
    externalEdits = externalEdits,
)

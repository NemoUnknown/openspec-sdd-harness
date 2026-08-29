package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.FileRuntimeStore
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
)

internal class StatusQuery(
    private val changeSource: ChangeSource,
    private val store: FileRuntimeStore,
    private val decider: NextActionDecider = NextActionDecider(),
) {
    fun status(root: Path, changeId: ChangeId): SddResult<ChangeStatus> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: ${changeId.value}")
        }
        when (val change = changeSource.load(root, changeId)) {
            is SddResult.Failure -> return change
            is SddResult.Success -> Unit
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
        return SddResult.Success(state.toStatus(next))
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))
}

internal fun ChangeWorkflowState.toStatus(next: NextAction): ChangeStatus = ChangeStatus(
    changeId = changeId,
    workflowId = workflowId,
    workflowVersion = workflowVersion,
    stageId = FeatureWorkflow.stageId,
    activeExecutionId = activeExecutionId,
    lastExecutionId = attempts.lastOrNull()?.executionId,
    gateEvaluation = latestGateEvaluation,
    nextAction = next,
)

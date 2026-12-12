package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.AuthoringPlan
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.delivery.DeliveryApplyState
import dev.sdd.harness.core.delivery.DeliveryInput
import dev.sdd.harness.core.delivery.DeliveryTask
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.openspec.OpenSpecApplyInstructions
import dev.sdd.harness.openspec.OpenSpecApplyState

internal fun projectDeliveryInput(
    state: AuthoringState,
    plan: AuthoringPlan,
    apply: OpenSpecApplyInstructions,
    repository: RepositoryRevision,
    approvedTasks: List<DeliveryTask>,
): SddResult<DeliveryInput> {
    if (state.changeId != apply.changeId) {
        return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Delivery change identity has changed"))
    }
    if (state.schemaName != plan.schema.name || apply.schemaName != plan.schema.name) {
        return SddResult.Failure(SddFailure(FailureCode.STALE_CONFIGURATION, "Delivery schema has changed"))
    }
    if (state.mappingHash != plan.semanticMappingHash()) {
        return SddResult.Failure(SddFailure(FailureCode.STALE_CONFIGURATION, "Delivery semantic mapping has changed"))
    }
    if (state.graphHash != plan.schema.graphHash) {
        return SddResult.Failure(SddFailure(FailureCode.STALE_CONFIGURATION, "Delivery schema graph has changed"))
    }
    val approvals = when (val result = currentDeliveryDecisions(state, plan)) {
        is SddResult.Failure -> return result
        is SddResult.Success -> result.value
    }
    return SddResult.Success(
        DeliveryInput(
            changeId = state.changeId,
            approvals = approvals,
            approvedTasks = approvedTasks,
            tasks = apply.tasks.map { DeliveryTask(it.id, it.description, it.done) },
            schemaGraphHash = plan.schema.graphHash,
            repository = repository,
            state = when (apply.state) {
                OpenSpecApplyState.BLOCKED -> DeliveryApplyState.BLOCKED
                OpenSpecApplyState.READY -> DeliveryApplyState.READY
                OpenSpecApplyState.ALL_DONE -> DeliveryApplyState.ALL_DONE
            },
            taskTrackingConfigured = apply.taskTrackingConfigured,
            missingArtifacts = apply.missingArtifacts,
            missingPrerequisites = apply.missingPrerequisites,
        ),
    )
}

package dev.sdd.harness.core.delivery

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.PLANNING_APPROVED
import dev.sdd.harness.core.authoring.PROPOSAL_APPROVED
import dev.sdd.harness.core.authoring.TASKS_APPROVED
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.vcs.RepositoryRevision

public enum class DeliveryApplyState { BLOCKED, READY, ALL_DONE }

public data class DeliveryTask(
    val id: String,
    val description: String,
    val done: Boolean,
)

public data class DeliveryInput(
    val changeId: ChangeId,
    val approvals: List<ApprovalDecision>,
    val approvedTasks: List<DeliveryTask>,
    val tasks: List<DeliveryTask>,
    val schemaGraphHash: ArtifactHash,
    val repository: RepositoryRevision,
    val state: DeliveryApplyState,
    val taskTrackingConfigured: Boolean,
    val missingArtifacts: List<AuthoringArtifactId> = emptyList(),
    val missingPrerequisites: List<AuthoringArtifactId> = emptyList(),
)

public sealed interface DeliveryDecision {
    public data class Blocked(val reasons: List<String>) : DeliveryDecision
    public data class ExecuteTask(val task: DeliveryTask) : DeliveryDecision
    public data object FinalGatesRequired : DeliveryDecision
}

public data class DeliveryStartReceipt(
    val changeId: ChangeId,
    val approvals: List<ApprovalDecision>,
    val approvedTaskBindings: List<ContentBinding>,
    val approvedTasks: List<DeliveryTask>,
    val schemaGraphHash: ArtifactHash,
    val repository: RepositoryRevision,
    val formatVersion: Int = 1,
)

public data class DeliveryState(
    val changeId: ChangeId,
    val receiptHash: ArtifactHash,
    val formatVersion: Int = 1,
)

public sealed interface DeliveryStatus {
    public data object NotStarted : DeliveryStatus
    public data class Started(
        val state: DeliveryState,
        val receipt: DeliveryStartReceipt,
        val decision: DeliveryDecision,
    ) : DeliveryStatus
}

public class DeliveryDecider {
    public fun decide(input: DeliveryInput): DeliveryDecision {
        val checkpoints = listOf(PROPOSAL_APPROVED, PLANNING_APPROVED, TASKS_APPROVED)
        if (input.approvals.map { it.checkpoint } != checkpoints ||
            input.approvals.any { it.value != DecisionValue.APPROVED }
        ) {
            return DeliveryDecision.Blocked(listOf("Delivery approvals are incomplete, stale, or not approved"))
        }
        if (!input.taskTrackingConfigured) {
            return DeliveryDecision.Blocked(listOf("Task tracking is not configured"))
        }
        if (input.approvedTasks.map { it.id to it.description } != input.tasks.map { it.id to it.description }) {
            return DeliveryDecision.Blocked(listOf("Approved task identities or order have changed"))
        }

        val missing = input.missingArtifacts.map { "Missing artifact: ${it.value}" } +
            input.missingPrerequisites.map { "Missing prerequisite: ${it.value}" }
        if (input.state == DeliveryApplyState.BLOCKED || missing.isNotEmpty()) {
            return DeliveryDecision.Blocked(missing.ifEmpty { listOf("Apply state is inconsistent with task progress") })
        }
        return when (input.state) {
            DeliveryApplyState.READY -> input.tasks.firstOrNull { !it.done }
                ?.let(DeliveryDecision::ExecuteTask)
                ?: DeliveryDecision.Blocked(listOf("Apply state is inconsistent with task progress"))

            DeliveryApplyState.ALL_DONE -> if (input.tasks.isNotEmpty() && input.tasks.all { it.done }) {
                DeliveryDecision.FinalGatesRequired
            } else {
                DeliveryDecision.Blocked(listOf("Apply state is inconsistent with task progress"))
            }

            DeliveryApplyState.BLOCKED -> error("Handled above")
        }
    }
}

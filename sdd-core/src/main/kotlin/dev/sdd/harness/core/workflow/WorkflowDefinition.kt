package dev.sdd.harness.core.workflow

import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.CommandId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId

public data class WorkflowDefinition(
    val id: WorkflowId,
    val version: String,
    val stages: List<StageDefinition>,
)

public data class StageDefinition(
    val id: StageId,
    val actions: List<ActionDefinition>,
    val gates: List<GateId>,
    val requires: Set<StageId> = emptySet(),
)

public sealed interface ActionDefinition {
    public data class ExecuteRole(val role: RoleId) : ActionDefinition
    public data class ExecuteCommand(val command: CommandId) : ActionDefinition
    public data class RequestApproval(val approval: ApprovalId) : ActionDefinition
}


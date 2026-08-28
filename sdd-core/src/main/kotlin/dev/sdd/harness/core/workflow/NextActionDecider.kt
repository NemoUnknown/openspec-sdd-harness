package dev.sdd.harness.core.workflow

import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.StageId

public data class WorkflowState(
    val completedStages: Set<StageId>,
    val satisfiedGates: Set<GateId>,
    val completedActions: Set<CompletedAction>,
)

public data class CompletedAction(
    val stage: StageId,
    val actionIndex: Int,
)

public sealed interface NextAction {
    public data class Ready(
        val stage: StageId,
        val actionIndex: Int,
        val action: ActionDefinition,
    ) : NextAction

    public data class Blocked(val missingGates: Set<GateId>) : NextAction
    public data object Complete : NextAction
    public data object NoActionAvailable : NextAction
}

public class NextActionDecider {
    public fun decide(workflow: WorkflowDefinition, state: WorkflowState): NextAction {
        for (stage in workflow.stages) {
            if (stage.id in state.completedStages) continue
            if (!state.completedStages.containsAll(stage.requires)) {
                return NextAction.NoActionAvailable
            }

            stage.actions.forEachIndexed { index, action ->
                if (CompletedAction(stage.id, index) !in state.completedActions) {
                    return NextAction.Ready(stage.id, index, action)
                }
            }

            val missingGates = stage.gates.filterNotTo(linkedSetOf()) { it in state.satisfiedGates }
            if (missingGates.isNotEmpty()) {
                return NextAction.Blocked(missingGates)
            }
        }

        return NextAction.Complete
    }
}

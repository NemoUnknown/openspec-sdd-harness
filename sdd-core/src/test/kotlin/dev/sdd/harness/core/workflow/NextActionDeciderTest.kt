package dev.sdd.harness.core.workflow

import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import kotlin.test.Test
import kotlin.test.assertEquals

class NextActionDeciderTest {
    @Test
    fun `selects the first action whose stage dependencies are complete`() {
        val result = NextActionDecider().decide(
            workflow = featureWorkflow,
            state = WorkflowState(
                completedStages = setOf(StageId("discovery")),
                satisfiedGates = setOf(GateId("request-understood")),
                completedActions = emptySet(),
            ),
        )

        assertEquals(
            NextAction.Ready(
                stage = StageId("project-exploration"),
                actionIndex = 0,
                action = ActionDefinition.ExecuteRole(RoleId("project-explorer")),
            ),
            result,
        )
    }

    @Test
    fun `does not advance past a stage with unsatisfied gates`() {
        val result = NextActionDecider().decide(
            workflow = featureWorkflow,
            state = WorkflowState(
                completedStages = setOf(StageId("discovery")),
                satisfiedGates = setOf(GateId("request-understood")),
                completedActions = setOf(CompletedAction(StageId("project-exploration"), 0)),
            ),
        )

        assertEquals(
            NextAction.Blocked(setOf(GateId("project-context-valid"))),
            result,
        )
    }

    private val featureWorkflow = WorkflowDefinition(
        id = WorkflowId("feature"),
        version = "1",
        stages = listOf(
            StageDefinition(
                id = StageId("discovery"),
                actions = emptyList(),
                gates = listOf(GateId("request-understood")),
            ),
            StageDefinition(
                id = StageId("project-exploration"),
                actions = listOf(ActionDefinition.ExecuteRole(RoleId("project-explorer"))),
                gates = listOf(GateId("project-context-valid")),
                requires = setOf(StageId("discovery")),
            ),
        ),
    )
}

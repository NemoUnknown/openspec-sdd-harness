package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.ChangeStatus
import dev.sdd.harness.cli.application.StatusQuery
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.workflow.ActionDefinition
import dev.sdd.harness.core.workflow.NextAction
import java.io.PrintStream
import java.nio.file.Path

public class StatusCommand internal constructor(private val query: StatusQuery) {
    public fun run(root: Path, change: String, out: PrintStream, err: PrintStream): Int {
        if (!RuntimeIdentifierPolicy.isValid(change)) {
            return renderFailure(
                SddResult.Failure(
                    SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $change"),
                ),
                err,
            )
        }
        return when (val result = query.status(root, ChangeId(change))) {
            is SddResult.Failure -> renderFailure(result, err)
            is SddResult.Success -> renderStatus(result.value, out)
        }
    }
}

internal fun renderStatus(status: ChangeStatus, out: PrintStream): Int {
    out.println("Change: ${status.changeId.value}")
    out.println("Workflow: ${status.workflowId.value}")
    out.println("Workflow version: ${status.workflowVersion}")
    out.println("Stage: ${status.stageId.value}")
    out.println("Active execution: ${status.activeExecutionId?.value ?: "none"}")
    out.println("Last execution: ${status.lastExecutionId?.value ?: "none"}")
    val evaluation = status.gateEvaluation
    if (evaluation == null) {
        out.println("Gate: not evaluated")
        out.println("Reasons: none")
    } else {
        out.println("Gate: ${evaluation.gateId.value} ${evaluation.decision}")
        out.println(
            "Reasons: ${
                if (evaluation.reasons.isEmpty()) {
                    "none"
                } else {
                    evaluation.reasons.sortedBy { it.ordinal }.joinToString()
                }
            }",
        )
    }
    out.println("Next: ${renderNextAction(status.nextAction)}")
    return 0
}

private fun renderNextAction(next: NextAction): String = when (next) {
    is NextAction.Ready -> when (val action = next.action) {
        is ActionDefinition.ExecuteRole -> action.role.value
        is ActionDefinition.ExecuteCommand -> action.command.value
        is ActionDefinition.RequestApproval -> action.approval.value
    }
    is NextAction.Blocked -> "blocked (${next.missingGates.joinToString { it.value }})"
    NextAction.Complete -> "complete"
    NextAction.NoActionAvailable -> "no action available"
}

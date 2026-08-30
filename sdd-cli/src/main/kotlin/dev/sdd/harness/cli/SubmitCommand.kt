package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.application.SubmissionWorkflowOutcome
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.io.PrintStream
import java.nio.file.Path

public class SubmitCommand internal constructor(private val workflow: SubmissionWorkflow) {
    public fun run(root: Path, execution: String, resultFile: Path, out: PrintStream, err: PrintStream): Int {
        if (!RuntimeIdentifierPolicy.isValid(execution)) {
            return renderFailure(
                SddResult.Failure(
                    SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $execution"),
                ),
                err,
            )
        }
        return when (val result = workflow.submit(root, ExecutionId(execution), root.resolve(resultFile).normalize())) {
            is SddResult.Failure -> renderFailure(result, err)
            is SddResult.Success -> renderSubmissionOutcome(result.value, out)
        }
    }
}

internal fun renderSubmissionOutcome(outcome: SubmissionWorkflowOutcome, out: PrintStream): Int {
    out.println("Accepted ${outcome.executionId.value}: ${outcome.resultHash}")
    when (outcome.gateEvaluation.decision) {
        GateDecision.SATISFIED -> out.println("Gate ${outcome.gateEvaluation.gateId.value}: SATISFIED")
        GateDecision.BLOCKED -> out.println(
            "Gate ${outcome.gateEvaluation.gateId.value}: BLOCKED (${outcome.gateEvaluation.reasons.sortedBy { it.ordinal }.joinToString()})",
        )
    }
    return 0
}

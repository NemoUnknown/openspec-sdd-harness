package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.FeatureWorkflow
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.application.NextWorkflowOutcome
import dev.sdd.harness.core.error.SddResult
import java.io.PrintStream
import java.nio.file.Path

public class NextCommand internal constructor(private val workflow: NextWorkflow) {
    public fun run(root: Path, change: String, out: PrintStream, err: PrintStream): Int {
        return when (val result = workflow.next(root, change)) {
            is SddResult.Failure -> renderFailure(result, err)
            is SddResult.Success -> when (val outcome = result.value) {
                is NextWorkflowOutcome.Ready -> {
                    out.println("Execution ${outcome.executionId.value} ready${if (outcome.reused) " (reused)" else ""}")
                    out.println("Role: ${FeatureWorkflow.roleId.value}")
                    out.println("Submit: sdd submit ${outcome.executionId.value} <result.json>")
                    0
                }
                NextWorkflowOutcome.Complete -> {
                    out.println("Workflow ${FeatureWorkflow.id.value}: complete")
                    0
                }
                is NextWorkflowOutcome.Blocked -> {
                    out.println("Workflow ${FeatureWorkflow.id.value}: blocked (${outcome.gateIds.joinToString { it.value }})")
                    0
                }
                NextWorkflowOutcome.NoActionAvailable -> {
                    out.println("Workflow ${FeatureWorkflow.id.value}: no action available")
                    0
                }
            }
        }
    }
}

internal fun renderFailure(result: SddResult.Failure, err: PrintStream): Int {
    err.println("${result.failure.code}: ${result.failure.message}")
    return 1
}

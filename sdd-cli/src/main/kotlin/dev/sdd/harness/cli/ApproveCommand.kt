package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.DecisionWorkflow
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import java.io.PrintStream
import java.nio.file.Path
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class ApproveCommand internal constructor(private val workflow: DecisionWorkflow) {
    internal fun run(root: Path, change: String, checkpoint: String, format: CliOutputFormat, out: PrintStream, err: PrintStream): Int {
        if (!RuntimeIdentifierPolicy.isValid(change) || !RuntimeIdentifierPolicy.isValid(checkpoint)) return renderFailure("approve",
            SddResult.Failure(SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid decision identifier")), format, out, err)
        return when (val result = workflow.approve(root, ChangeId(change), ApprovalId(checkpoint))) {
            is SddResult.Failure -> renderFailure("approve", result, format, out, err)
            is SddResult.Success -> if (format == CliOutputFormat.JSON) JsonCliOutput.success("approve", buildJsonObject {
                put("type", "APPROVED"); put("changeId", change); put("checkpointId", checkpoint)
            }, out) else { out.println("Approved $checkpoint for $change"); 0 }
        }
    }
}

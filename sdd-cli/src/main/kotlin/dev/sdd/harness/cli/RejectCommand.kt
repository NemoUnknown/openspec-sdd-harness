package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.DecisionWorkflow
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class RejectCommand internal constructor(private val workflow: DecisionWorkflow) {
    internal fun run(root: Path, change: String, checkpoint: String, feedbackFile: Path, format: CliOutputFormat, out: PrintStream, err: PrintStream): Int {
        if (!RuntimeIdentifierPolicy.isValid(change) || !RuntimeIdentifierPolicy.isValid(checkpoint)) return renderFailure("reject",
            SddResult.Failure(SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid decision identifier")), format, out, err)
        val path = if (feedbackFile.isAbsolute) feedbackFile.normalize() else root.resolve(feedbackFile).normalize()
        val feedback = try {
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > 65_536) throw IllegalArgumentException()
            Files.readAllBytes(path).decodeToString(throwOnInvalidSequence = true)
        } catch (_: Exception) {
            return renderFailure("reject", SddResult.Failure(SddFailure(FailureCode.ROLE_OUTPUT_INVALID, "Feedback file must be UTF-8 and at most 65536 bytes")), format, out, err)
        }
        return when (val result = workflow.reject(root, ChangeId(change), ApprovalId(checkpoint), feedback)) {
            is SddResult.Failure -> renderFailure("reject", result, format, out, err)
            is SddResult.Success -> if (format == CliOutputFormat.JSON) JsonCliOutput.success("reject", buildJsonObject {
                put("type", "REJECTED"); put("changeId", change); put("checkpointId", checkpoint)
            }, out) else { out.println("Rejected $checkpoint for $change"); 0 }
        }
    }
}

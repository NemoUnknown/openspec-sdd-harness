package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.application.SubmissionWorkflowOutcome
import dev.sdd.harness.cli.application.AuthoringSubmissionOutcome
import dev.sdd.harness.cli.application.QuestionSubmissionOutcome
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.io.PrintStream
import java.nio.file.Path
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class SubmitCommand internal constructor(private val workflow: SubmissionWorkflow) {
    public fun run(root: Path, execution: String, resultFile: Path, out: PrintStream, err: PrintStream): Int =
        run(root, execution, resultFile, CliOutputFormat.HUMAN, out, err)

    internal fun run(
        root: Path,
        execution: String,
        resultFile: Path,
        format: CliOutputFormat,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        if (!RuntimeIdentifierPolicy.isValid(execution)) {
            return renderFailure(
                "submit",
                SddResult.Failure(
                    SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $execution"),
                ),
                format,
                out,
                err,
            )
        }
        return when (val result = workflow.submit(root, ExecutionId(execution), root.resolve(resultFile).normalize())) {
            is SddResult.Failure -> renderFailure("submit", result, format, out, err)
            is SddResult.Success -> when (format) {
                CliOutputFormat.HUMAN -> when (val value = result.value) {
                    is SubmissionWorkflowOutcome -> renderSubmissionOutcome(value, out)
                    is AuthoringSubmissionOutcome -> { out.println("Published ${value.artifactId.value} from ${value.executionId.value}"); 0 }
                    is QuestionSubmissionOutcome -> { out.println("Recorded question round ${value.round.id.value}"); 0 }
                }
                CliOutputFormat.JSON -> when (val value = result.value) {
                    is SubmissionWorkflowOutcome -> renderJsonSubmissionOutcome(value, out)
                    is AuthoringSubmissionOutcome -> JsonCliOutput.success("submit", buildJsonObject {
                        put("type", "PUBLISHED")
                        put("executionId", value.executionId.value)
                        put("artifactId", value.artifactId.value)
                        put("resultHash", value.resultHash)
                        put("bindings", JsonArray(value.bindings.map { binding -> buildJsonObject {
                            put("path", binding.path); put("hash", binding.hash.value)
                        } }))
                    }, out)
                    is QuestionSubmissionOutcome -> JsonCliOutput.success("submit", buildJsonObject {
                        put("type", "QUESTIONS_RECORDED")
                        put("executionId", value.executionId.value)
                        put("resultHash", value.resultHash)
                        put("roundId", value.round.id.value)
                        put("roundHash", value.round.roundHash.value)
                    }, out)
                }
            }
        }
    }
}

private fun renderJsonSubmissionOutcome(outcome: SubmissionWorkflowOutcome, out: PrintStream): Int =
    JsonCliOutput.success(
        "submit",
        buildJsonObject {
            put("type", "ACCEPTED")
            put("executionId", outcome.executionId.value)
            put("resultHash", outcome.resultHash)
            put(
                "gate",
                buildJsonObject {
                    put("id", outcome.gateEvaluation.gateId.value)
                    put("decision", outcome.gateEvaluation.decision.name)
                    put(
                        "reasons",
                        JsonArray(outcome.gateEvaluation.reasons.sortedBy { it.ordinal }.map { reason ->
                            kotlinx.serialization.json.JsonPrimitive(reason.name)
                        }),
                    )
                },
            )
        },
        out,
    )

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

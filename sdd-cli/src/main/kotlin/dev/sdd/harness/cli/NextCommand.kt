package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.FeatureWorkflow
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.application.NextWorkflowOutcome
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.PrintStream
import java.nio.file.Path

public class NextCommand internal constructor(private val workflow: NextWorkflow) {
    public fun run(root: Path, change: String, out: PrintStream, err: PrintStream): Int =
        run(root, change, CliOutputFormat.HUMAN, out, err)

    internal fun run(
        root: Path,
        change: String,
        format: CliOutputFormat,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        return when (val result = workflow.next(root, change)) {
            is SddResult.Failure -> renderFailure("next", result, format, out, err)
            is SddResult.Success -> renderNextOutcome(change, result.value, format, out)
        }
    }
}

private fun renderNextOutcome(
    change: String,
    outcome: NextWorkflowOutcome,
    format: CliOutputFormat,
    out: PrintStream,
): Int = when (format) {
    CliOutputFormat.HUMAN -> renderNextOutcome(outcome, out, change)
    CliOutputFormat.JSON -> when (outcome) {
        is NextWorkflowOutcome.Ready -> JsonCliOutput.success(
            "next",
            buildJsonObject {
                put("type", "READY")
                put("changeId", change)
                put("executionId", outcome.executionId.value)
                put("roleId", outcome.roleId.value)
                put("executionDirectory", ".sdd/runtime/executions/${outcome.executionId.value}")
                put("resultCandidate", ".sdd/runtime/outbox/${outcome.executionId.value}.json")
                put("reused", outcome.reused)
            },
            out,
        )
        is NextWorkflowOutcome.ApprovalRequired -> JsonCliOutput.success("next", buildJsonObject {
            put("type", "APPROVAL_REQUIRED")
            put("changeId", change)
            put("checkpointId", outcome.checkpoint.value)
            put("subject", JsonArray(outcome.subject.map { binding -> buildJsonObject {
                put("path", binding.path); put("hash", binding.hash.value)
            } }))
        }, out)
        is NextWorkflowOutcome.NeedsUserInput -> JsonCliOutput.success("next", buildJsonObject {
            put("type", "NEEDS_USER_INPUT")
            put("changeId", change)
            put("roundId", outcome.round.id.value)
            put("roundHash", outcome.round.roundHash.value)
            put("answerSchemaVersion", 1)
            put("answerCommand", "sdd answer $change --file <answers-file>")
            put("questions", JsonArray(outcome.round.questions.map { question -> buildJsonObject {
                put("id", question.id)
                put("text", question.text)
                put("rationale", question.rationale)
                put("options", JsonArray(question.options.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                put("allowsFreeForm", question.allowsFreeForm)
            } }))
        }, out)
        is NextWorkflowOutcome.ReadyForDelivery -> JsonCliOutput.success("next", buildJsonObject {
            put("type", "READY_FOR_DELIVERY")
            put("changeId", change)
            put("checkpoints", JsonArray(outcome.decisions.map { decision -> buildJsonObject {
                put("checkpointId", decision.checkpoint.value)
                put("subject", JsonArray(decision.subject.map { binding -> buildJsonObject {
                    put("path", binding.path); put("hash", binding.hash.value)
                } }))
            } }))
        }, out)
        NextWorkflowOutcome.Complete -> JsonCliOutput.success(
            "next",
            buildJsonObject {
                put("type", "COMPLETE")
                put("changeId", change)
            },
            out,
        )
        is NextWorkflowOutcome.Blocked -> JsonCliOutput.failure(
            "next",
            SddFailure(
                FailureCode.NO_ACTION_AVAILABLE,
                "Workflow ${FeatureWorkflow.id.value} is blocked by gates: ${outcome.gateIds.joinToString { it.value }}",
            ),
            out,
        )
        NextWorkflowOutcome.NoActionAvailable -> JsonCliOutput.failure(
            "next",
            SddFailure(FailureCode.NO_ACTION_AVAILABLE, "Workflow ${FeatureWorkflow.id.value}: no action available"),
            out,
        )
    }
}

internal fun renderNextOutcome(outcome: NextWorkflowOutcome, out: PrintStream, change: String = "<change-id>"): Int = when (outcome) {
    is NextWorkflowOutcome.Ready -> {
        out.println("Execution ${outcome.executionId.value} ready${if (outcome.reused) " (reused)" else ""}")
        out.println("Role: ${outcome.roleId.value}")
        out.println("Submit: sdd submit ${outcome.executionId.value} <result.json>")
        0
    }
    is NextWorkflowOutcome.ApprovalRequired -> {
        out.println("Approval required: ${outcome.checkpoint.value}")
        outcome.subject.forEach { out.println("${it.path} ${it.hash.value}") }
        0
    }
    is NextWorkflowOutcome.NeedsUserInput -> {
        out.println("Questions ${outcome.round.id.value} (${outcome.round.roundHash.value}):")
        outcome.round.questions.forEach { question ->
            out.println("${question.id}: ${question.text}")
            out.println("Why: ${question.rationale}")
            if (question.options.isNotEmpty()) out.println("Options: ${question.options.joinToString(" | ")}")
        }
        out.println("Answer: sdd answer $change --file <answers-file>")
        0
    }
    is NextWorkflowOutcome.ReadyForDelivery -> {
        out.println("Ready for delivery: $change")
        outcome.decisions.forEach { decision ->
            out.println("${decision.checkpoint.value}:")
            decision.subject.forEach { out.println("${it.path} ${it.hash.value}") }
        }
        0
    }
    NextWorkflowOutcome.Complete -> {
        out.println("Workflow ${FeatureWorkflow.id.value}: complete")
        0
    }
    is NextWorkflowOutcome.Blocked -> {
        out.println("Workflow ${FeatureWorkflow.id.value}: blocked (${outcome.gateIds.joinToString { it.value }})")
        1
    }
    NextWorkflowOutcome.NoActionAvailable -> {
        out.println("Workflow ${FeatureWorkflow.id.value}: no action available")
        1
    }
}

internal fun renderFailure(
    command: String,
    result: SddResult.Failure,
    format: CliOutputFormat,
    out: PrintStream,
    err: PrintStream,
): Int = when (format) {
    CliOutputFormat.HUMAN -> {
        err.println("${result.failure.code}: ${result.failure.message}")
        1
    }
    CliOutputFormat.JSON -> JsonCliOutput.failure(command, result.failure, out)
}

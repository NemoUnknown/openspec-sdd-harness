package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.ChangeStatus
import dev.sdd.harness.cli.application.StatusQuery
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.authoring.AuthoringNext
import dev.sdd.harness.core.workflow.ActionDefinition
import dev.sdd.harness.core.workflow.NextAction
import java.io.PrintStream
import java.nio.file.Path
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class StatusCommand internal constructor(private val query: StatusQuery) {
    public fun run(root: Path, change: String, out: PrintStream, err: PrintStream): Int =
        run(root, change, CliOutputFormat.HUMAN, out, err)

    internal fun run(
        root: Path,
        change: String,
        format: CliOutputFormat,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        if (!RuntimeIdentifierPolicy.isValid(change)) {
            return renderFailure(
                "status",
                SddResult.Failure(
                    SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $change"),
                ),
                format,
                out,
                err,
            )
        }
        return when (val result = query.status(root, ChangeId(change))) {
            is SddResult.Failure -> renderFailure("status", result, format, out, err)
            is SddResult.Success -> when (format) {
                CliOutputFormat.HUMAN -> renderStatus(result.value, out)
                CliOutputFormat.JSON -> renderJsonStatus(result.value, out)
            }
        }
    }
}

private fun renderJsonStatus(status: ChangeStatus, out: PrintStream): Int = JsonCliOutput.success(
    "status",
    buildJsonObject {
        put("type", "STATUS")
        put("changeId", status.changeId.value)
        put("workflowId", status.workflowId.value)
        put("workflowVersion", status.workflowVersion)
        put("stageId", status.stageId.value)
        put("activeExecutionId", status.activeExecutionId?.value)
        put("lastExecutionId", status.lastExecutionId?.value)
        put("gate", status.gateEvaluation?.toJson() ?: JsonNull)
        put("next", if (status.externalEdits.isNotEmpty()) buildJsonObject {
            put("type", "EXTERNAL_EDIT_REVIEW_REQUIRED")
            put("artifacts", JsonArray(status.externalEdits.map { revision -> buildJsonObject {
                put("artifactId", revision.artifactId.value)
                put("revision", revision.revision)
                put("files", JsonArray(revision.files.map { binding -> buildJsonObject {
                    put("path", binding.path); put("hash", binding.hash.value)
                } }))
            } }))
        } else status.deliveryDecisions?.let { decisions -> buildJsonObject {
            put("type", "READY_FOR_DELIVERY")
            put("checkpoints", JsonArray(decisions.map { decision -> buildJsonObject {
                put("checkpointId", decision.checkpoint.value)
                put("subject", JsonArray(decision.subject.map { binding -> buildJsonObject {
                    put("path", binding.path); put("hash", binding.hash.value)
                } }))
            } }))
        } } ?: status.authoringNext?.let { status.authoringNextJson(it) } ?: status.nextAction.toJson())
    },
    out,
)

private fun ChangeStatus.authoringNextJson(action: AuthoringNext): JsonObject = when (action) {
    is AuthoringNext.ApprovalRequired -> approvalJson(changeId.value, action.checkpoint, action.subject)
    is AuthoringNext.NeedsUserInput -> questionsJson(changeId.value, requireNotNull(questionRound))
    is AuthoringNext.ExecuteArtifact, AuthoringNext.ExecuteQuestionReview,
    is AuthoringNext.ReviseCheckpoint, is AuthoringNext.ResumeAfterQuestions -> buildJsonObject {
        put("type", "READY")
        put("roleId", requireNotNull(authoringRoleId).value)
    }
    AuthoringNext.ProjectExplorationRequired -> buildJsonObject { put("type", "READY"); put("roleId", "project-explorer") }
    is AuthoringNext.Blocked -> buildJsonObject {
        put("type", "BLOCKED")
        put("reasons", JsonArray(action.reasons.map(::JsonPrimitive)))
    }
    AuthoringNext.ReadyForDelivery -> buildJsonObject { put("type", "READY_FOR_DELIVERY") }
}

private fun dev.sdd.harness.core.gate.GateEvaluation.toJson() = buildJsonObject {
    put("id", gateId.value)
    put("decision", decision.name)
    put("reasons", JsonArray(reasons.sortedBy { it.ordinal }.map { JsonPrimitive(it.name) }))
}

private fun NextAction.toJson() = buildJsonObject {
    when (this@toJson) {
        is NextAction.Ready -> {
            put("type", "READY")
            when (val action = action) {
                is ActionDefinition.ExecuteRole -> put("roleId", action.role.value)
                is ActionDefinition.ExecuteCommand -> put("commandId", action.command.value)
                is ActionDefinition.RequestApproval -> put("approvalId", action.approval.value)
            }
        }
        is NextAction.Blocked -> {
            put("type", "BLOCKED")
            put("gates", JsonArray(missingGates.map { JsonPrimitive(it.value) }))
        }
        NextAction.Complete -> put("type", "COMPLETE")
        NextAction.NoActionAvailable -> put("type", "NO_ACTION_AVAILABLE")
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
    out.println("Next: ${if (status.externalEdits.isNotEmpty()) "external OpenSpec edits require reconciliation with next" else if (status.deliveryDecisions != null) "ready for delivery" else status.authoringNext?.let { action ->
        when (action) {
            is AuthoringNext.ApprovalRequired -> "approval required: ${action.checkpoint.value}"
            is AuthoringNext.NeedsUserInput -> "answers required: ${action.roundId.value}"
            is AuthoringNext.Blocked -> "blocked: ${action.reasons.joinToString()}"
            else -> status.authoringRoleId?.value ?: "ready"
        }
    } ?: renderNextAction(status.nextAction)}")
    status.deliveryDecisions?.forEach { decision ->
        out.println("${decision.checkpoint.value}:")
        decision.subject.forEach { out.println("${it.path} ${it.hash.value}") }
    }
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

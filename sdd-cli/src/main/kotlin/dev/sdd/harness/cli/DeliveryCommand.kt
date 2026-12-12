package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.DeliveryStartOutcome
import dev.sdd.harness.cli.application.DeliveryWorkflow
import dev.sdd.harness.core.delivery.DeliveryDecision
import dev.sdd.harness.core.delivery.DeliveryStartReceipt
import dev.sdd.harness.core.delivery.DeliveryState
import dev.sdd.harness.core.delivery.DeliveryStatus
import dev.sdd.harness.core.delivery.DeliveryTask
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.io.PrintStream
import java.nio.file.Path
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class DeliveryCommand internal constructor(private val workflow: DeliveryWorkflow) {
    internal fun run(
        root: Path,
        arguments: List<String>,
        format: CliOutputFormat,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        val usage = "Usage: sdd delivery (start|status) <change-id>"
        if (arguments.size != 3 || arguments[0] != "delivery" || arguments[1] !in setOf("start", "status")) {
            return when (format) {
                CliOutputFormat.HUMAN -> {
                    err.println(usage)
                    2
                }
                CliOutputFormat.JSON -> JsonCliOutput.usage("delivery", usage, out)
            }
        }
        val change = arguments[2]
        if (!RuntimeIdentifierPolicy.isValid(change)) {
            return when (val result = workflow.status(root, ChangeId(change))) {
                is SddResult.Failure -> renderFailure("delivery-${arguments[1]}", result, format, out, err)
                is SddResult.Success -> error("Invalid identifier was accepted")
            }
        }
        val changeId = ChangeId(change)
        if (arguments[1] == "start") {
            return when (val result = workflow.start(root, changeId)) {
                is SddResult.Failure -> renderFailure("delivery-start", result, format, out, err)
                is SddResult.Success -> renderStart(result.value, format, out)
            }
        }
        return when (val result = workflow.status(root, changeId)) {
            is SddResult.Failure -> renderFailure("delivery-status", result, format, out, err)
            is SddResult.Success -> renderStatus(result.value, format, out)
        }
    }

    private fun renderStart(outcome: DeliveryStartOutcome, format: CliOutputFormat, out: PrintStream): Int = when (format) {
        CliOutputFormat.HUMAN -> {
            out.println("Delivery ${if (outcome.reused) "reused" else if (outcome.recovered) "recovered" else "started"}: ${outcome.receipt.changeId.value}")
            renderHumanDecision(outcome.decision, out)
            0
        }
        CliOutputFormat.JSON -> JsonCliOutput.success("delivery-start", buildJsonObject {
            put("type", "DELIVERY_STARTED")
            put("changeId", outcome.receipt.changeId.value)
            put("reused", outcome.reused)
            put("recovered", outcome.recovered)
            put("state", stateJson(outcome.state))
            put("receipt", receiptJson(outcome.receipt))
            put("next", decisionJson(outcome.decision))
        }, out)
    }

    private fun renderStatus(status: DeliveryStatus, format: CliOutputFormat, out: PrintStream): Int = when (status) {
        DeliveryStatus.NotStarted -> when (format) {
            CliOutputFormat.HUMAN -> {
                out.println("Delivery: not started")
                0
            }
            CliOutputFormat.JSON -> JsonCliOutput.success("delivery-status", buildJsonObject {
                put("type", "DELIVERY_STATUS")
                put("started", false)
            }, out)
        }
        is DeliveryStatus.Started -> when (format) {
            CliOutputFormat.HUMAN -> {
                out.println("Delivery: started")
                out.println("Receipt: ${status.state.receiptHash.value}")
                renderHumanDecision(status.decision, out)
                0
            }
            CliOutputFormat.JSON -> JsonCliOutput.success("delivery-status", buildJsonObject {
                put("type", "DELIVERY_STATUS")
                put("changeId", status.receipt.changeId.value)
                put("started", true)
                put("state", stateJson(status.state))
                put("receipt", receiptJson(status.receipt))
                put("next", decisionJson(status.decision))
            }, out)
        }
    }

    private fun stateJson(state: DeliveryState) = buildJsonObject {
        put("formatVersion", state.formatVersion)
        put("receiptHash", state.receiptHash.value)
    }

    private fun receiptJson(receipt: DeliveryStartReceipt) = buildJsonObject {
        put("formatVersion", receipt.formatVersion)
        put("changeId", receipt.changeId.value)
        put("approvals", JsonArray(receipt.approvals.map { approval -> buildJsonObject {
            put("checkpointId", approval.checkpoint.value)
            put("value", approval.value.name)
            put("decidedAt", approval.decidedAt.toString())
            put("subject", bindingsJson(approval.subject))
        } }))
        put("approvedTaskBindings", bindingsJson(receipt.approvedTaskBindings))
        put("approvedTasks", JsonArray(receipt.approvedTasks.map(::taskJson)))
        put("schemaGraphHash", receipt.schemaGraphHash.value)
        put("repository", buildJsonObject {
            put("commitId", receipt.repository.commitId)
            put("changedPaths", JsonArray(receipt.repository.changedPaths.map(::JsonPrimitive)))
            put("snapshotHash", receipt.repository.snapshotHash)
        })
    }

    private fun bindingsJson(bindings: List<dev.sdd.harness.core.authoring.ContentBinding>) = JsonArray(bindings.map { binding ->
        buildJsonObject {
            put("path", binding.path)
            put("hash", binding.hash.value)
        }
    })

    private fun decisionJson(decision: DeliveryDecision): JsonObject = when (decision) {
        is DeliveryDecision.Blocked -> buildJsonObject {
            put("type", "BLOCKED")
            put("reasons", JsonArray(decision.reasons.map(::JsonPrimitive)))
        }
        is DeliveryDecision.ExecuteTask -> buildJsonObject {
            put("type", "EXECUTE_TASK")
            put("task", taskJson(decision.task))
        }
        DeliveryDecision.FinalGatesRequired -> buildJsonObject { put("type", "FINAL_GATES_REQUIRED") }
    }

    private fun taskJson(task: DeliveryTask) = buildJsonObject {
        put("id", task.id)
        put("description", task.description)
        put("done", task.done)
    }

    private fun renderHumanDecision(decision: DeliveryDecision, out: PrintStream) = when (decision) {
        is DeliveryDecision.Blocked -> out.println("Blocked: ${decision.reasons.joinToString()}")
        is DeliveryDecision.ExecuteTask -> out.println("Next task: ${decision.task.id} ${decision.task.description}")
        DeliveryDecision.FinalGatesRequired -> out.println("Final gates required")
    }
}

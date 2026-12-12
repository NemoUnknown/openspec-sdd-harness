package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.FileDeliveryStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.authoring.AuthoringDecider
import dev.sdd.harness.core.authoring.AuthoringNext
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.delivery.DeliveryDecider
import dev.sdd.harness.core.delivery.DeliveryDecision
import dev.sdd.harness.core.delivery.DeliveryInput
import dev.sdd.harness.core.delivery.DeliveryStartReceipt
import dev.sdd.harness.core.delivery.DeliveryState
import dev.sdd.harness.core.delivery.DeliveryStatus
import dev.sdd.harness.core.delivery.DeliveryTask
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path

internal data class DeliveryStartOutcome(
    val state: DeliveryState,
    val receipt: DeliveryStartReceipt,
    val decision: DeliveryDecision,
    val reused: Boolean,
    val recovered: Boolean,
)

internal class DeliveryWorkflow(
    private val openSpec: OpenSpecCli,
    private val authoringStore: FileAuthoringStore,
    private val runtimeStore: FileRuntimeStore,
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val deliveryStore: FileDeliveryStore,
    private val changeLock: ChangeLock,
) {
    private val context = AuthoringContext(openSpec)
    private val authoringDecider = AuthoringDecider()
    private val deliveryDecider = DeliveryDecider()
    private val freshness = AuthoringFreshnessStore()

    fun start(root: Path, changeId: ChangeId): SddResult<DeliveryStartOutcome> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return invalidId()
        return changeLock.withLock(root, changeId) {
            val existing = when (val result = record(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val current = when (val result = current(root, changeId, existing?.receipt?.approvedTasks)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val decision = deliveryDecider.decide(current.input)
            if (existing == null && decision is DeliveryDecision.Blocked) {
                return@withLock failure(FailureCode.NO_ACTION_AVAILABLE, decision.reasons.joinToString())
            }
            val receipt = existing?.receipt ?: DeliveryStartReceipt(
                changeId = changeId,
                approvals = current.input.approvals,
                approvedTaskBindings = current.approvedTaskBindings,
                approvedTasks = current.input.approvedTasks,
                schemaGraphHash = current.input.schemaGraphHash,
                repository = current.input.repository,
            )
            if (!matches(receipt, current)) {
                return@withLock failure(FailureCode.APPROVAL_STALE, "Delivery approved inputs have changed")
            }
            val state = DeliveryState(changeId, deliveryStore.receiptHash(receipt))
            if (existing?.state != null) {
                return@withLock SddResult.Success(DeliveryStartOutcome(state, receipt, decision, reused = true, recovered = false))
            }
            if (existing == null) {
                when (val saved = deliveryStore.saveReceipt(root, receipt)) {
                    is SddResult.Failure -> return@withLock saved
                    is SddResult.Success -> Unit
                }
            }
            when (val saved = deliveryStore.saveState(root, state)) {
                is SddResult.Failure -> saved
                is SddResult.Success -> SddResult.Success(
                    DeliveryStartOutcome(state, receipt, decision, reused = false, recovered = existing != null),
                )
            }
        }
    }

    fun status(root: Path, changeId: ChangeId): SddResult<DeliveryStatus> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return invalidId()
        val state = when (val result = deliveryStore.loadState(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val receipt = when (val result = deliveryStore.loadReceipt(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (state == null && receipt == null) return SddResult.Success(DeliveryStatus.NotStarted)
        if (state == null || receipt == null) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Delivery runtime is incomplete; retry delivery start")
        }
        if (state.receiptHash != deliveryStore.receiptHash(receipt)) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Delivery state does not match its receipt")
        }
        val current = when (val result = current(root, changeId, receipt.approvedTasks)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (!matches(receipt, current)) {
            return failure(FailureCode.APPROVAL_STALE, "Delivery approved inputs have changed")
        }
        return SddResult.Success(DeliveryStatus.Started(state, receipt, deliveryDecider.decide(current.input)))
    }

    private fun current(root: Path, changeId: ChangeId, approvedTasks: List<DeliveryTask>?): SddResult<CurrentDelivery> {
        val authoring = when (val result = authoringStore.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value?.state
                ?: return failure(FailureCode.APPROVAL_NOT_EXPECTED, "Change was not started")
        }
        val plan = when (val result = context.resolve(root, changeId, authoring)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value.plan
        }
        if (authoringDecider.decide(plan, authoring, projectContextSatisfied = true) != AuthoringNext.ReadyForDelivery) {
            return failure(FailureCode.APPROVAL_NOT_EXPECTED, "Authoring is not ready for delivery")
        }
        val workflow = when (val result = runtimeStore.loadState(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (workflow?.decisionState?.satisfiedGates?.contains(FeatureWorkflow.gateId) != true) {
            return failure(FailureCode.APPROVAL_NOT_EXPECTED, "Project exploration is not current")
        }
        val proposal = authoring.revisions.lastOrNull {
            it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
        } ?: return failure(FailureCode.APPROVAL_STALE, "Published proposal is unavailable")
        val baseline = when (val result = freshness.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
                ?: return failure(FailureCode.APPROVAL_STALE, "Published proposal freshness is unavailable")
        }
        val revision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val bundle = when (val result = changeSource.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (!baseline.matches(proposal.executionId ?: baseline.executionId, revision, bundle)) {
            return failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
        }
        val apply = when (val result = openSpec.applyInstructions(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val tasks = approvedTasks ?: apply.tasks.map { DeliveryTask(it.id, it.description, it.done) }
        val input = when (val result = projectDeliveryInput(authoring, plan, apply, revision, tasks)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (approvedTasks != null && input.approvedTasks.map { it.id to it.description } !=
            input.tasks.map { it.id to it.description }
        ) return failure(FailureCode.APPROVAL_STALE, "Approved task identities or order have changed")
        val bindings = authoring.revisions.lastOrNull {
            it.artifactId == plan.mapping.tasks && it.disposition == RecordDisposition.CURRENT
        }?.files ?: return failure(FailureCode.RUNTIME_DATA_INVALID, "Approved task bindings are missing")
        return SddResult.Success(CurrentDelivery(input, bindings))
    }

    private fun record(root: Path, changeId: ChangeId): SddResult<DeliveryRecord?> {
        val state = when (val result = deliveryStore.loadState(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val receipt = when (val result = deliveryStore.loadReceipt(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (state == null && receipt == null) return SddResult.Success(null)
        if (receipt == null) return failure(FailureCode.RUNTIME_DATA_INVALID, "Delivery receipt is missing")
        if (state != null && state.receiptHash != deliveryStore.receiptHash(receipt)) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Delivery state does not match its receipt")
        }
        return SddResult.Success(DeliveryRecord(state, receipt))
    }

    private fun matches(receipt: DeliveryStartReceipt, current: CurrentDelivery): Boolean =
        receipt.changeId == current.input.changeId &&
            receipt.approvals == current.input.approvals &&
            receipt.approvedTaskBindings == current.approvedTaskBindings &&
            receipt.schemaGraphHash == current.input.schemaGraphHash &&
            receipt.repository == current.input.repository

    private fun invalidId(): SddResult.Failure =
        failure(FailureCode.INVALID_IDENTIFIER, "Invalid delivery change identifier")

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))

    private data class CurrentDelivery(val input: DeliveryInput, val approvedTaskBindings: List<ContentBinding>)
    private data class DeliveryRecord(val state: DeliveryState?, val receipt: DeliveryStartReceipt)
}

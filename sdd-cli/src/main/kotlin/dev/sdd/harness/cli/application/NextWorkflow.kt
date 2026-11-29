package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.ContextResource
import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.ExecutionPackage
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericExecutionRecord
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.workflow.ActionDefinition
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.core.workflow.NextAction
import dev.sdd.harness.core.workflow.NextActionDecider
import dev.sdd.harness.core.workflow.WorkflowStateUpdater
import dev.sdd.harness.openspec.ChangeBundle
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path
import java.time.Clock

internal sealed interface NextWorkflowOutcome {
    data class Ready(val executionId: ExecutionId, val reused: Boolean, val roleId: RoleId = FeatureWorkflow.roleId) : NextWorkflowOutcome
    data class ApprovalRequired(val checkpoint: dev.sdd.harness.core.id.ApprovalId, val subject: List<dev.sdd.harness.core.authoring.ContentBinding>) : NextWorkflowOutcome
    data class NeedsUserInput(val round: dev.sdd.harness.core.authoring.QuestionRound) : NextWorkflowOutcome
    data class ReadyForDelivery(val decisions: List<dev.sdd.harness.core.authoring.ApprovalDecision>) : NextWorkflowOutcome
    data object Complete : NextWorkflowOutcome
    data class Blocked(val gateIds: Set<GateId>) : NextWorkflowOutcome
    data object NoActionAvailable : NextWorkflowOutcome
}

internal class NextWorkflow(
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val exporter: GenericExecutionExporter,
    private val reader: GenericExecutionReader,
    private val store: FileRuntimeStore,
    private val changeLock: ChangeLock,
    private val executionIds: ExecutionIdSource,
    private val clock: Clock,
    private val authoring: AuthoringNextWorkflow? = null,
    private val decider: NextActionDecider = NextActionDecider(),
    private val updater: WorkflowStateUpdater = WorkflowStateUpdater(),
) {
    fun next(root: Path, change: String): SddResult<NextWorkflowOutcome> {
        if (!RuntimeIdentifierPolicy.isValid(change)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: $change")
        }
        val changeId = ChangeId(change)
        return changeLock.withLock(root, changeId) {
            val bundleResult = changeSource.load(root, changeId)
            if (bundleResult is SddResult.Failure) return@withLock bundleResult
            val revisionResult = revisionSource.capture(root)
            if (revisionResult is SddResult.Failure) return@withLock revisionResult

            val loaded = store.loadState(root, changeId)
            if (loaded is SddResult.Failure) return@withLock loaded
            val state = (loaded as SddResult.Success).value ?: ChangeWorkflowState.initial(
                changeId,
                FeatureWorkflow.id,
                FeatureWorkflow.VERSION,
            )
            if (state.workflowId != FeatureWorkflow.id || state.workflowVersion != FeatureWorkflow.VERSION) {
                return@withLock failure(
                    FailureCode.RUNTIME_DATA_INVALID,
                    "Persisted workflow identity is not supported",
                )
            }

            when (val next = decider.decide(FeatureWorkflow.definition, state.decisionState)) {
                is NextAction.Ready -> readyExecution(
                    root,
                    changeId,
                    state,
                    next,
                    (bundleResult as SddResult.Success).value,
                    (revisionResult as SddResult.Success).value,
                )
                is NextAction.Blocked -> SddResult.Success(NextWorkflowOutcome.Blocked(next.missingGates))
                NextAction.Complete -> {
                    val bundle = (bundleResult as SddResult.Success).value
                    val revision = (revisionResult as SddResult.Success).value
                    val started = when (val result = authoring?.started(root, changeId)) {
                        is SddResult.Failure -> return@withLock result
                        is SddResult.Success -> result.value
                        null -> false
                    }
                    if (!started) SddResult.Success(NextWorkflowOutcome.Complete)
                    else {
                        val expected = FeatureWorkflow.fingerprint(bundle, revision, FeatureWorkflow.role)
                        val contextCurrent = state.attempts.any { it.disposition == AttemptDisposition.SATISFIED && it.fingerprint == expected }
                        val published = when (val result = authoring!!.publishedFresh(root, changeId, revision, bundle, contextCurrent)) {
                            is SddResult.Failure -> return@withLock result
                            is SddResult.Success -> result.value
                        }
                        if (published == true || (published == null && contextCurrent)) authoring.next(root, changeId, state, bundle, revision)
                        else {
                            when (val pending = authoring.hasPendingPromotion(root, state.activeExecutionId)) {
                                is SddResult.Failure -> return@withLock pending
                                is SddResult.Success -> if (pending.value) return@withLock failure(FailureCode.RUNTIME_CONFLICT,
                                    "Publication is incomplete; retry submit for the active authoring execution")
                            }
                            if (published == false) {
                                val invalidated = authoring.invalidateSourceDrift(root, changeId)
                                if (invalidated is SddResult.Failure) return@withLock invalidated
                            }
                            val reset = state.copy(
                                decisionState = ChangeWorkflowState.initial(changeId, FeatureWorkflow.id, FeatureWorkflow.VERSION).decisionState,
                                latestGateEvaluation = null,
                            )
                            readyExecution(root, changeId, reset,
                                NextAction.Ready(FeatureWorkflow.stageId, 0, ActionDefinition.ExecuteRole(FeatureWorkflow.roleId)), bundle, revision)
                        }
                    }
                }
                NextAction.NoActionAvailable -> SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
            }
        }
    }

    private fun readyExecution(
        root: Path,
        changeId: ChangeId,
        state: ChangeWorkflowState,
        next: NextAction.Ready,
        bundle: ChangeBundle,
        revision: dev.sdd.harness.core.vcs.RepositoryRevision,
    ): SddResult<NextWorkflowOutcome> {
        val action = next.action as? ActionDefinition.ExecuteRole
            ?: return SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
        if (action.role != FeatureWorkflow.roleId) {
            return SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
        }
        val fingerprint = FeatureWorkflow.fingerprint(bundle, revision, FeatureWorkflow.role)
        val active = state.attempts.singleOrNull { attempt ->
            attempt.executionId == state.activeExecutionId &&
                attempt.disposition == AttemptDisposition.ACTIVE &&
                attempt.fingerprint == fingerprint
        }
        if (active != null) {
            when (val existing = reader.load(root, active.executionId)) {
                is SddResult.Success -> if (recordMatches(existing.value, changeId, fingerprint)) {
                    return SddResult.Success(NextWorkflowOutcome.Ready(active.executionId, reused = true))
                }
                is SddResult.Failure -> if (existing.failure.code != FailureCode.EXECUTION_NOT_FOUND) {
                    return existing
                }
            }
        }

        val executionId = executionIds.next()
        val execution = ExecutionPackage(
            executionId = executionId,
            changeId = changeId,
            workflowVersion = FeatureWorkflow.VERSION,
            role = FeatureWorkflow.role,
            task = FeatureWorkflow.task,
            context = bundle.artifacts.map { artifact ->
                ContextResource(
                    source = bundle.directory.resolve(artifact.path),
                    relativePath = artifact.path,
                    hash = artifact.hash,
                    reason = "OpenSpec change artifact",
                )
            },
            outputContract = FeatureWorkflow.outputContract,
            permissions = FeatureWorkflow.permissions,
            revision = revision,
            createdAt = clock.instant(),
        )
        val exported = exporter.export(root, execution)
        if (exported is SddResult.Failure) return exported
        val saved = store.saveState(root, updater.executionStarted(state, executionId, fingerprint))
        if (saved is SddResult.Failure) return saved
        return SddResult.Success(NextWorkflowOutcome.Ready(executionId, reused = false))
    }

    private fun recordMatches(
        record: GenericExecutionRecord,
        changeId: ChangeId,
        fingerprint: ExecutionFingerprint,
    ): Boolean = record.changeId == changeId &&
        record.workflowVersion == fingerprint.workflowVersion &&
        record.roleId == fingerprint.roleId &&
        record.roleVersion == fingerprint.roleVersion &&
        record.outputSchemaId == fingerprint.outputSchemaId &&
        record.outputSchemaHash == fingerprint.outputSchemaHash &&
        record.revision.commitId == fingerprint.repositoryCommitId &&
        record.revision.snapshotHash == fingerprint.repositorySnapshotHash &&
        record.contextInputs == fingerprint.openSpecInputs

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))
}

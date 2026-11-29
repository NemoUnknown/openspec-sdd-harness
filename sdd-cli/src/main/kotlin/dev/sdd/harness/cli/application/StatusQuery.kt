package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ArtifactRevision
import dev.sdd.harness.core.authoring.QuestionRound
import dev.sdd.harness.core.authoring.AuthoringDecider
import dev.sdd.harness.core.authoring.AuthoringNext
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.authoring.PROPOSAL_APPROVED
import dev.sdd.harness.core.authoring.PLANNING_APPROVED
import dev.sdd.harness.core.authoring.TASKS_APPROVED
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.NextAction
import dev.sdd.harness.core.workflow.NextActionDecider
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path

internal data class ChangeStatus(
    val changeId: ChangeId,
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val stageId: StageId,
    val activeExecutionId: ExecutionId?,
    val lastExecutionId: ExecutionId?,
    val gateEvaluation: GateEvaluation?,
    val nextAction: NextAction,
    val deliveryDecisions: List<ApprovalDecision>? = null,
    val externalEdits: List<ArtifactRevision> = emptyList(),
    val authoringNext: AuthoringNext? = null,
    val questionRound: QuestionRound? = null,
    val authoringRoleId: RoleId? = null,
)

internal class StatusQuery(
    private val changeSource: ChangeSource,
    private val store: FileRuntimeStore,
    private val decider: NextActionDecider = NextActionDecider(),
    private val authoringStore: FileAuthoringStore? = null,
    private val openSpec: OpenSpecCli? = null,
    private val revisionSource: RevisionSource? = null,
) {
    fun status(root: Path, changeId: ChangeId): SddResult<ChangeStatus> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) {
            return failure(FailureCode.INVALID_IDENTIFIER, "Invalid runtime identifier: ${changeId.value}")
        }
        val bundle = when (val change = changeSource.load(root, changeId)) {
            is SddResult.Failure -> return change
            is SddResult.Success -> change.value
        }
        val state = when (val loaded = store.loadState(root, changeId)) {
            is SddResult.Failure -> return loaded
            is SddResult.Success -> loaded.value ?: ChangeWorkflowState.initial(
                changeId,
                FeatureWorkflow.id,
                FeatureWorkflow.VERSION,
            )
        }
        if (state.workflowId != FeatureWorkflow.id || state.workflowVersion != FeatureWorkflow.VERSION) {
            return failure(
                FailureCode.RUNTIME_DATA_INVALID,
                "Persisted workflow identity is not supported",
            )
        }
        val next = decider.decide(FeatureWorkflow.definition, state.decisionState)
        val authoring = authoringStore?.let { source ->
            when (val loaded = source.load(root, changeId)) {
                is SddResult.Failure -> return loaded
                is SddResult.Success -> loaded.value?.state
            }
        }
        if (authoring != null && openSpec != null) {
            val plan = when (val resolved = AuthoringContext(openSpec).resolve(root, changeId, authoring)) {
                is SddResult.Failure -> return resolved
                is SddResult.Success -> resolved.value.plan
            }
            val gateSatisfied = state.decisionState.satisfiedGates.contains(FeatureWorkflow.gateId)
            if (!gateSatisfied) return SddResult.Success(state.toStatus(next))
            val currentProposal = authoring.revisions.lastOrNull {
                it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
            }
            val baseline = if (currentProposal != null) when (val loaded = AuthoringFreshnessStore().load(root, changeId)) {
                is SddResult.Failure -> return loaded
                is SddResult.Success -> loaded.value ?: return failure(FailureCode.APPROVAL_STALE, "Authoring freshness is unavailable")
            } else null
            val revision = if (baseline != null) when (val captured = revisionSource?.capture(root)) {
                is SddResult.Failure -> return captured
                is SddResult.Success -> captured.value
                null -> return failure(FailureCode.RUNTIME_DATA_INVALID, "Authoring revision source is unavailable")
            } else null
            val fresh = baseline == null || baseline.matches(currentProposal?.executionId ?: baseline.executionId, revision!!, bundle)
            val driftChecker = AuthoringDriftReconciler(openSpec)
            when (val inspected = driftChecker.inspect(root, plan, authoring)) {
                is SddResult.Failure -> return inspected
                is SddResult.Success -> when (val drift = inspected.value) {
                    DriftInspection.Clean -> Unit
                    is DriftInspection.Invalid -> return SddResult.Failure(drift.failure)
                    is DriftInspection.ValidExternalRevisions -> {
                        val eligible = try { baseline != null && revision != null &&
                            baseline.onlyChangeInputsDiffer(root, changeId, revision, bundle) &&
                            driftChecker.coversInputChanges(baseline, bundle, authoring, drift.revisions) }
                            catch (_: Exception) { false }
                        if (!eligible) return failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
                        return SddResult.Success(state.toStatus(next, externalEdits = drift.revisions))
                    }
                }
            }
            if (!fresh) return failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
            val authoringAction = AuthoringDecider().decide(plan, authoring, gateSatisfied)
            if (authoringAction == AuthoringNext.ReadyForDelivery) {
                return when (val decisions = currentDeliveryDecisions(authoring, plan)) {
                    is SddResult.Failure -> decisions
                    is SddResult.Success -> SddResult.Success(state.toStatus(next, decisions.value))
                }
            }
            val round = if (authoringAction is AuthoringNext.NeedsUserInput) authoring.questionRounds.singleOrNull {
                    it.id == authoringAction.roundId && it.disposition == RecordDisposition.CURRENT
                } else null
                if (authoringAction is AuthoringNext.NeedsUserInput && round == null)
                    return failure(FailureCode.RUNTIME_DATA_INVALID, "Current question round is missing")
                val role = when (authoringAction) {
                    is AuthoringNext.ExecuteArtifact -> when (authoringAction.artifactId) {
                        plan.mapping.proposal -> AuthoringRoles.proposal.id
                        plan.mapping.tasks -> AuthoringRoles.tasksAuthor.id
                        else -> AuthoringRoles.artifactAuthor.id
                    }
                    AuthoringNext.ExecuteQuestionReview -> AuthoringRoles.questionReviewer.id
                    is AuthoringNext.ReviseCheckpoint -> when (authoringAction.checkpoint) {
                        PROPOSAL_APPROVED -> AuthoringRoles.proposal.id
                        PLANNING_APPROVED -> AuthoringRoles.planningReviser.id
                        TASKS_APPROVED -> AuthoringRoles.tasksAuthor.id
                        else -> null
                    }
                    is AuthoringNext.ResumeAfterQuestions -> if (authoringAction.artifactIds.size > 1) AuthoringRoles.planningReviser.id
                        else when (authoringAction.artifactIds.singleOrNull()) {
                            plan.mapping.proposal -> AuthoringRoles.proposal.id
                            plan.mapping.tasks -> AuthoringRoles.tasksAuthor.id
                            else -> AuthoringRoles.artifactAuthor.id
                        }
                    else -> null
                }
            return SddResult.Success(state.toStatus(next, authoringNext = authoringAction, questionRound = round, authoringRoleId = role))
        }
        return SddResult.Success(state.toStatus(next))
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))
}

internal fun ChangeWorkflowState.toStatus(next: NextAction, deliveryDecisions: List<ApprovalDecision>? = null,
                                           externalEdits: List<ArtifactRevision> = emptyList(),
                                           authoringNext: AuthoringNext? = null,
                                           questionRound: QuestionRound? = null,
                                           authoringRoleId: RoleId? = null): ChangeStatus = ChangeStatus(
    changeId = changeId,
    workflowId = workflowId,
    workflowVersion = workflowVersion,
    stageId = FeatureWorkflow.stageId,
    activeExecutionId = activeExecutionId,
    lastExecutionId = attempts.lastOrNull()?.executionId,
    gateEvaluation = latestGateEvaluation,
    nextAction = next,
    deliveryDecisions = deliveryDecisions,
    externalEdits = externalEdits,
    authoringNext = authoringNext,
    questionRound = questionRound,
    authoringRoleId = authoringRoleId,
)

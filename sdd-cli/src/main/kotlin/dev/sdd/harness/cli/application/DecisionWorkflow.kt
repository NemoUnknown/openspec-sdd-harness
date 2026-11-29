package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Clock

internal class DecisionWorkflow(
    openSpec: OpenSpecCli,
    private val authoringStore: FileAuthoringStore,
    private val runtimeStore: FileRuntimeStore,
    private val lock: ChangeLock,
    private val clock: Clock,
    private val revisionSource: RevisionSource,
    private val changeSource: ChangeSource,
) {
    private val context = AuthoringContext(openSpec)
    private val decider = AuthoringDecider()
    private val invalidator = AuthoringInvalidator()
    private val freshness = AuthoringFreshnessStore()
    private val drift = AuthoringDriftReconciler(openSpec, authoringStore)

    fun approve(root: Path, changeId: ChangeId, checkpoint: ApprovalId): SddResult<ApprovalDecision> = decide(root, changeId, checkpoint, DecisionValue.APPROVED, null)
    fun reject(root: Path, changeId: ChangeId, checkpoint: ApprovalId, feedback: String): SddResult<ApprovalDecision> {
        if (feedback.isBlank() || feedback.encodeToByteArray().size > 65_536) return failure(FailureCode.ROLE_OUTPUT_INVALID, "Feedback must contain 1 to 65536 bytes")
        return decide(root, changeId, checkpoint, DecisionValue.REJECTED, feedback)
    }

    private fun decide(root: Path, changeId: ChangeId, checkpoint: ApprovalId, value: DecisionValue, feedback: String?): SddResult<ApprovalDecision> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value) || !RuntimeIdentifierPolicy.isValid(checkpoint.value)) return failure(FailureCode.INVALID_IDENTIFIER, "Invalid decision identifier")
        return lock.withLock(root, changeId) {
            val loaded = when (val result = authoringStore.load(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value ?: return@withLock failure(FailureCode.APPROVAL_NOT_EXPECTED, "Change was not started")
            }
            val resolved = when (val result = context.resolve(root, changeId, loaded.state)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val authoringState = when (val result = drift.reconcileCurrent(root, resolved.plan, loaded.state, changeSource, revisionSource)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val workflow = when (val result = runtimeStore.loadState(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val gateSatisfied = workflow?.decisionState?.satisfiedGates?.contains(FeatureWorkflow.gateId) == true
            val next = decider.decide(resolved.plan, authoringState, gateSatisfied)
            val expected = next as? AuthoringNext.ApprovalRequired
            if (checkpoint in setOf(PROPOSAL_APPROVED, PLANNING_APPROVED, TASKS_APPROVED)) {
                val proposal = authoringState.revisions.lastOrNull { it.artifactId == resolved.plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT }
                    ?: return@withLock failure(FailureCode.APPROVAL_NOT_EXPECTED, "No published proposal is current")
                val baseline = when (val result = freshness.load(root, changeId)) {
                    is SddResult.Failure -> return@withLock result
                    is SddResult.Success -> result.value ?: return@withLock failure(FailureCode.APPROVAL_STALE, "Published proposal freshness is unavailable")
                }
                val revision = when (val result = revisionSource.capture(root)) {
                    is SddResult.Failure -> return@withLock result
                    is SddResult.Success -> result.value
                }
                val bundle = when (val result = changeSource.load(root, changeId)) {
                    is SddResult.Failure -> return@withLock result
                    is SddResult.Success -> result.value
                }
                if (!baseline.matches(proposal.executionId ?: baseline.executionId, revision, bundle)) return@withLock failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
            }
            if (expected == null || expected.checkpoint != checkpoint) {
                val prior = loaded.state.decisions.lastOrNull { it.checkpoint == checkpoint && it.value == value }
                val currentSubject = currentSubject(resolved.plan, authoringState, checkpoint)
                if (prior != null && prior.feedback == feedback && prior.subject == currentSubject && bindingsFresh(root, prior.subject)) {
                    return@withLock SddResult.Success(prior)
                }
                if (prior != null) return@withLock failure(FailureCode.APPROVAL_STALE, "Decision no longer matches the current checkpoint")
                return@withLock failure(FailureCode.APPROVAL_NOT_EXPECTED, "Checkpoint is not the current decision")
            }
            if (!bindingsFresh(root, expected.subject)) return@withLock failure(FailureCode.APPROVAL_STALE, "Checkpoint files changed")
            val decision = ApprovalDecision(checkpoint, expected.subject, value, feedback, clock.instant())
            val updated = if (value == DecisionValue.REJECTED) invalidator.reject(resolved.plan, authoringState, decision)
                else authoringState.copy(decisions = authoringState.decisions + decision)
            when (val saved = authoringStore.save(root, updated)) {
                is SddResult.Failure -> saved
                is SddResult.Success -> SddResult.Success(decision)
            }
        }
    }

    private fun bindingsFresh(root: Path, bindings: List<ContentBinding>): Boolean = bindings.all { binding ->
        val path = root.resolve(binding.path).normalize()
        path.startsWith(root.normalize()) && Files.isRegularFile(path, NOFOLLOW_LINKS) &&
            !Files.isSymbolicLink(path) && runCatching { authoringHash(Files.readAllBytes(path)) == binding.hash.value }.getOrDefault(false)
    }

    private fun currentSubject(plan: AuthoringPlan, state: AuthoringState, checkpoint: ApprovalId): List<ContentBinding>? {
        val current = state.revisions.filter { it.disposition == RecordDisposition.CURRENT }
            .associateBy { it.artifactId }
        val ids = when (checkpoint) {
            PROPOSAL_APPROVED -> listOf(plan.mapping.proposal)
            PLANNING_APPROVED -> plan.planningApprovalArtifacts.sortedBy { it.value }
            TASKS_APPROVED -> plan.planningApprovalArtifacts.sortedBy { it.value } + plan.mapping.tasks
            else -> return null
        }
        if (ids.any { it !in current }) return null
        return ids.flatMap { current.getValue(it).files }.sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))
}

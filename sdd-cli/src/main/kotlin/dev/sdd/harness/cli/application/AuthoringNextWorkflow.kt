package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.*
import dev.sdd.harness.agent.generic.*
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FilePromotionStore
import dev.sdd.harness.cli.runtime.PromotionPhase
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.id.*
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.core.workflow.*
import dev.sdd.harness.openspec.ChangeBundle
import dev.sdd.harness.openspec.OpenSpecCli
import java.nio.file.Path
import java.time.Clock

/** Called with the per-change lock held after project exploration is satisfied. */
internal class AuthoringNextWorkflow(
    openSpec: OpenSpecCli,
    private val authoringStore: FileAuthoringStore,
    private val runtimeStore: FileRuntimeStore,
    private val exporter: GenericExecutionExporter,
    private val reader: GenericExecutionReader,
    private val ids: ExecutionIdSource,
    private val clock: Clock,
) {
    private val context = AuthoringContext(openSpec)
    private val decider = AuthoringDecider()
    private val invalidator = AuthoringInvalidator()
    private val updater = WorkflowStateUpdater()
    private val freshness = AuthoringFreshnessStore()

    fun started(root: Path, changeId: ChangeId): SddResult<Boolean> = when (val loaded = authoringStore.load(root, changeId)) {
        is SddResult.Failure -> loaded
        is SddResult.Success -> SddResult.Success(loaded.value != null)
    }

    fun publishedFresh(root: Path, changeId: ChangeId, revision: RepositoryRevision, bundle: ChangeBundle): SddResult<Boolean?> {
        val state = when (val result = authoringStore.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value?.state ?: return SddResult.Success(null)
        }
        val plan = when (val result = context.resolve(root, changeId, state)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value.plan
        }
        val current = state.revisions.lastOrNull { it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT }
            ?: return SddResult.Success(null)
        val executionId = current.executionId ?: return SddResult.Success(false)
        val baseline = when (val result = freshness.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(false)
        }
        return SddResult.Success(baseline.matches(executionId, revision, bundle))
    }

    fun invalidateSourceDrift(root: Path, changeId: ChangeId): SddResult<Unit> {
        val state = when (val result = authoringStore.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value?.state ?: return SddResult.Success(Unit)
        }
        return authoringStore.save(root, invalidator.sourceDrift(state))
    }

    fun hasPendingPromotion(root: Path, executionId: ExecutionId?): SddResult<Boolean> {
        if (executionId == null) return SddResult.Success(false)
        val record = when (val result = reader.load(root, executionId)) {
            is SddResult.Failure -> if (result.failure.code == FailureCode.EXECUTION_NOT_FOUND) return SddResult.Success(false) else return result
            is SddResult.Success -> result.value
        }
        if (record.authoring == null) return SddResult.Success(false)
        return when (val result = FilePromotionStore().load(root, executionId)) {
            is SddResult.Failure -> result
            is SddResult.Success -> SddResult.Success(result.value?.phase in setOf(PromotionPhase.PREPARED, PromotionPhase.FILES_APPLIED))
        }
    }

    fun next(root: Path, changeId: ChangeId, workflow: ChangeWorkflowState, bundle: ChangeBundle, revision: RepositoryRevision): SddResult<NextWorkflowOutcome> {
        val loaded = when (val result = authoringStore.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return SddResult.Success(NextWorkflowOutcome.Complete)
        }
        val resolved = when (val result = context.resolve(root, changeId, loaded.state)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        return when (val action = decider.decide(resolved.plan, loaded.state, true)) {
            is AuthoringNext.ExecuteArtifact -> if (action.artifactId == resolved.plan.mapping.proposal) {
                ready(root, changeId, workflow, bundle, revision, loaded.state, resolved)
            } else SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
            is AuthoringNext.ReviseCheckpoint -> if (action.checkpoint == PROPOSAL_APPROVED) {
                ready(root, changeId, workflow, bundle, revision, loaded.state, resolved)
            } else SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
            AuthoringNext.ExecuteQuestionReview -> readyQuestionReview(root, changeId, workflow, bundle, revision, loaded.state, resolved)
            is AuthoringNext.NeedsUserInput -> {
                val round = loaded.state.questionRounds.singleOrNull { it.id == action.roundId && it.disposition == RecordDisposition.CURRENT }
                    ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Current question round is missing"))
                SddResult.Success(NextWorkflowOutcome.NeedsUserInput(round))
            }
            is AuthoringNext.ApprovalRequired -> SddResult.Success(NextWorkflowOutcome.ApprovalRequired(action.checkpoint, action.subject))
            else -> SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
        }
    }

    private fun readyQuestionReview(root: Path, changeId: ChangeId, workflow: ChangeWorkflowState, bundle: ChangeBundle,
                                    revision: RepositoryRevision, state: AuthoringState, resolved: ResolvedAuthoring): SddResult<NextWorkflowOutcome> {
        val role = AuthoringRoles.questionReviewer
        val contract = AuthoringExecutionContract(AuthoringExecutionKind.QUESTION_REVIEW, listOf(resolved.plan.mapping.proposal),
            state.questionRounds.size + 1, resolved.plan.schema.graphHash,
            ArtifactHash(authoringHash(role.instructions.encodeToByteArray())), emptyList())
        val fingerprint = ExecutionFingerprint(FeatureWorkflow.id, FeatureWorkflow.VERSION, role.id, role.version,
            AuthoringRoles.output.schemaId, authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray()),
            revision.commitId, revision.snapshotHash,
            bundle.artifacts.map { EvidenceInput(it.path.joinToString("/"), it.hash) }.sortedBy { it.path })
        val active = workflow.attempts.singleOrNull { it.executionId == workflow.activeExecutionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == fingerprint }
        if (active != null) {
            when (val existing = reader.load(root, active.executionId)) {
                is SddResult.Failure -> if (existing.failure.code != FailureCode.EXECUTION_NOT_FOUND) return existing
                is SddResult.Success -> if (existing.value.changeId == changeId && existing.value.authoring == contract &&
                    existing.value.roleId == role.id && existing.value.roleVersion == role.version &&
                    existing.value.outputSchemaId == fingerprint.outputSchemaId && existing.value.outputSchemaHash == fingerprint.outputSchemaHash &&
                    existing.value.revision.commitId == revision.commitId && existing.value.revision.snapshotHash == revision.snapshotHash &&
                    existing.value.contextInputs.filterNot { it.path == state.intake.path } == fingerprint.openSpecInputs &&
                    !java.nio.file.Files.exists(existing.value.directory.resolve("submission.json"))) {
                    return SddResult.Success(NextWorkflowOutcome.Ready(active.executionId, true, role.id))
                }
            }
        }
        val id = ids.next()
        val resources = listOf(ContextResource(root.resolve(state.intake.path), Path.of(state.intake.path), state.intake.hash, "Feature goal")) +
            bundle.artifacts.map { ContextResource(bundle.directory.resolve(it.path), it.path, it.hash, "OpenSpec change artifact") }
        val subject = state.revisions.last { it.artifactId == resolved.plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT }.files
        val task = TaskDefinition("Review proposal questions", role.instructions + "\nApproved proposal bindings:\n" +
            subject.joinToString("\n") { "${it.path} ${it.hash.value}" })
        val execution = ExecutionPackage(id, changeId, FeatureWorkflow.VERSION, role, task, resources,
            AuthoringRoles.output, role.permissions, revision, clock.instant(), contract)
        when (val exported = exporter.export(root, execution)) { is SddResult.Failure -> return exported; else -> Unit }
        when (val saved = runtimeStore.saveState(root, updater.executionStarted(workflow, id, fingerprint))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        return SddResult.Success(NextWorkflowOutcome.Ready(id, false, role.id))
    }

    private fun ready(root: Path, changeId: ChangeId, workflow: ChangeWorkflowState, bundle: ChangeBundle, revision: RepositoryRevision,
                      state: AuthoringState, resolved: ResolvedAuthoring): SddResult<NextWorkflowOutcome> {
        val artifactId = resolved.plan.mapping.proposal
        val instruction = resolved.instructions.getValue(artifactId)
        val revisionNumber = (state.revisions.filter { it.artifactId == artifactId }.maxOfOrNull { it.revision } ?: 0) + 1
        val kind = if (revisionNumber == 1) AuthoringExecutionKind.ARTIFACT else AuthoringExecutionKind.CHECKPOINT_REVISION
        val contract = AuthoringExecutionContract(kind, listOf(artifactId), revisionNumber,
            resolved.plan.schema.graphHash, resolved.instructionHash(artifactId), resolved.plan.artifacts.single { it.id == artifactId }.targets)
        val fingerprint = ExecutionFingerprint(FeatureWorkflow.id, FeatureWorkflow.VERSION, AuthoringRoles.proposal.id,
            AuthoringRoles.proposal.version, AuthoringRoles.output.schemaId, authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray()),
            revision.commitId, revision.snapshotHash, bundle.artifacts.map { EvidenceInput(it.path.joinToString("/"), it.hash) }.sortedBy { it.path })
        val active = workflow.attempts.singleOrNull { it.executionId == workflow.activeExecutionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == fingerprint }
        if (active != null) {
            when (val existing = reader.load(root, active.executionId)) {
                is SddResult.Failure -> if (existing.failure.code != FailureCode.EXECUTION_NOT_FOUND) return existing
                is SddResult.Success -> if (existing.value.changeId == changeId &&
                    existing.value.roleId == AuthoringRoles.proposal.id && existing.value.roleVersion == AuthoringRoles.proposal.version &&
                    existing.value.outputSchemaId == fingerprint.outputSchemaId && existing.value.outputSchemaHash == fingerprint.outputSchemaHash &&
                    existing.value.revision.commitId == revision.commitId && existing.value.revision.snapshotHash == revision.snapshotHash &&
                    existing.value.contextInputs.filterNot { it.path == state.intake.path } == fingerprint.openSpecInputs &&
                    existing.value.authoring == contract &&
                    !java.nio.file.Files.exists(existing.value.directory.resolve("submission.json"))) {
                    return SddResult.Success(NextWorkflowOutcome.Ready(active.executionId, true, AuthoringRoles.proposal.id))
                }
            }
        }
        val id = ids.next()
        val resources = listOf(ContextResource(root.resolve(state.intake.path), Path.of(state.intake.path), state.intake.hash, "Feature goal")) +
            bundle.artifacts.map { ContextResource(bundle.directory.resolve(it.path), it.path, it.hash, "OpenSpec change artifact") }
        val feedback = state.decisions.lastOrNull { it.checkpoint == PROPOSAL_APPROVED && it.value == DecisionValue.REJECTED }?.feedback
        val taskInstructions = buildString {
            append(instruction.instruction).append('\n').append(instruction.template)
            if (feedback != null) append("\n\nProposal rejection feedback:\n").append(feedback)
        }
        val execution = ExecutionPackage(id, changeId, FeatureWorkflow.VERSION, AuthoringRoles.proposal,
            TaskDefinition("Write proposal", taskInstructions), resources, AuthoringRoles.output,
            AuthoringRoles.proposal.permissions, revision, clock.instant(), contract)
        when (val exported = exporter.export(root, execution)) { is SddResult.Failure -> return exported; else -> Unit }
        when (val saved = runtimeStore.saveState(root, updater.executionStarted(workflow, id, fingerprint))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        return SddResult.Success(NextWorkflowOutcome.Ready(id, false, AuthoringRoles.proposal.id))
    }
}

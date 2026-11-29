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
import dev.sdd.harness.openspec.OpenSpecArtifactState
import java.nio.file.Path
import java.time.Clock

/** Called with the per-change lock held after project exploration is satisfied. */
internal class AuthoringNextWorkflow(
    private val openSpec: OpenSpecCli,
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
    private val drift = AuthoringDriftReconciler(openSpec, authoringStore)

    fun started(root: Path, changeId: ChangeId): SddResult<Boolean> = when (val loaded = authoringStore.load(root, changeId)) {
        is SddResult.Failure -> loaded
        is SddResult.Success -> SddResult.Success(loaded.value != null)
    }

    fun publishedFresh(root: Path, changeId: ChangeId, revision: RepositoryRevision, bundle: ChangeBundle,
                       projectContextCurrent: Boolean): SddResult<Boolean?> {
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
        val baseline = when (val result = freshness.load(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: run {
                if (!projectContextCurrent) return SddResult.Success(false)
                val reconciled = when (val drifted = drift.reconcile(root, plan, state)) {
                    is SddResult.Failure -> return drifted
                    is SddResult.Success -> drifted.value
                }
                val proposal = reconciled.revisions.lastOrNull {
                    it.artifactId == plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
                } ?: return SddResult.Success(null)
                val originalExecution = proposal.executionId ?: reconciled.revisions.lastOrNull {
                    it.artifactId == plan.mapping.proposal && it.executionId != null
                }?.executionId ?: return SddResult.Success(false)
                when (val saved = freshness.save(root, changeId, freshness.capture(root, originalExecution, revision, bundle))) {
                    is SddResult.Failure -> return saved
                    is SddResult.Success -> Unit
                }
                return SddResult.Success(true)
            }
        }
        val executionId = current.executionId ?: baseline.executionId
        if (baseline.matches(executionId, revision, bundle)) return SddResult.Success(true)
        val eligible = try { baseline.onlyChangeInputsDiffer(root, changeId, revision, bundle) }
            catch (_: Exception) { false }
        if (!eligible) return SddResult.Success(false)
        when (val inspected = drift.inspect(root, plan, state)) {
            is SddResult.Failure -> return inspected
            is SddResult.Success -> when (val found = inspected.value) {
                DriftInspection.Clean -> return SddResult.Success(false)
                is DriftInspection.Invalid -> return SddResult.Failure(found.failure)
                is DriftInspection.ValidExternalRevisions -> if (!drift.coversInputChanges(baseline, bundle, state, found.revisions))
                    return SddResult.Success(false)
            }
        }
        val reconciled = when (val result = drift.reconcile(root, plan, state)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (reconciled == state) return SddResult.Success(false)
        when (val saved = freshness.save(root, changeId, freshness.capture(root, executionId, revision, bundle))) {
            is SddResult.Failure -> return saved
            is SddResult.Success -> Unit
        }
        return SddResult.Success(true)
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
            is AuthoringNext.ExecuteArtifact -> ready(root, changeId, workflow, bundle, revision, loaded.state, resolved, action.artifactId)
            is AuthoringNext.ReviseCheckpoint -> when (action.checkpoint) {
                PROPOSAL_APPROVED -> ready(root, changeId, workflow, bundle, revision, loaded.state, resolved, resolved.plan.mapping.proposal)
                PLANNING_APPROVED -> readyPlanningRevision(root, changeId, workflow, bundle, revision, loaded.state, resolved, action.artifactIds)
                TASKS_APPROVED -> ready(root, changeId, workflow, bundle, revision, loaded.state, resolved, resolved.plan.mapping.tasks)
                else -> SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
            }
            AuthoringNext.ExecuteQuestionReview -> readyQuestionReview(root, changeId, workflow, bundle, revision, loaded.state, resolved)
            is AuthoringNext.NeedsUserInput -> {
                val round = loaded.state.questionRounds.singleOrNull { it.id == action.roundId && it.disposition == RecordDisposition.CURRENT }
                    ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Current question round is missing"))
                SddResult.Success(NextWorkflowOutcome.NeedsUserInput(round))
            }
            is AuthoringNext.ResumeAfterQuestions -> if (action.artifactIds.size == 1) {
                ready(root, changeId, workflow, bundle, revision, loaded.state, resolved, action.artifactIds.single())
            } else {
                readyPlanningRevision(root, changeId, workflow, bundle, revision, loaded.state, resolved, action.artifactIds)
            }
            is AuthoringNext.ApprovalRequired -> SddResult.Success(NextWorkflowOutcome.ApprovalRequired(action.checkpoint, action.subject))
            AuthoringNext.ReadyForDelivery -> delivery(loaded.state, resolved.plan)
            else -> SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
        }
    }

    private fun delivery(state: AuthoringState, plan: AuthoringPlan): SddResult<NextWorkflowOutcome> =
        when (val result = currentDeliveryDecisions(state, plan)) {
            is SddResult.Failure -> result
            is SddResult.Success -> SddResult.Success(NextWorkflowOutcome.ReadyForDelivery(result.value))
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

    private fun readyPlanningRevision(root: Path, changeId: ChangeId, workflow: ChangeWorkflowState, bundle: ChangeBundle,
                                      revision: RepositoryRevision, state: AuthoringState, resolved: ResolvedAuthoring,
                                      artifactIds: List<AuthoringArtifactId>): SddResult<NextWorkflowOutcome> {
        val role = AuthoringRoles.planningReviser
        val ordered = artifactIds.sortedBy { it.value }
        if (ordered.toSet() != resolved.plan.planningApprovalArtifacts) {
            return SddResult.Failure(SddFailure(FailureCode.STALE_CONFIGURATION, "Planning revision subject changed"))
        }
        val current = state.revisions.filter { it.disposition == RecordDisposition.CURRENT && it.artifactId in ordered }
        if (current.map { it.artifactId }.toSet() != ordered.toSet()) {
            return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Planning subject is incomplete"))
        }
        val feedback = state.decisions.lastOrNull { it.checkpoint == PLANNING_APPROVED && it.value == DecisionValue.REJECTED }?.feedback
            ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Planning rejection feedback is missing"))
        val instructions = ordered.joinToString("\n\n") { artifact ->
            resolved.instructions.getValue(artifact).let { "${artifact.value}:\n${it.instruction}\n${it.template}" }
        }
        val instructionHash = ArtifactHash(authoringHash(instructions.encodeToByteArray()))
        val targets = ordered.flatMap { artifact -> resolved.plan.artifacts.single { it.id == artifact }.targets }
            .sortedWith(compareBy(GeneratedTarget::pattern, GeneratedTarget::glob))
        val revisionNumber = (state.revisions.filter { it.artifactId in ordered }.maxOfOrNull { it.revision } ?: 0) + 1
        val contract = AuthoringExecutionContract(AuthoringExecutionKind.CHECKPOINT_REVISION, ordered, revisionNumber,
            resolved.plan.schema.graphHash, instructionHash, targets)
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
                    existing.value.contextInputs.filterNot { it.path == state.intake.path } == fingerprint.openSpecInputs &&
                    !java.nio.file.Files.exists(existing.value.directory.resolve("submission.json"))) {
                    return SddResult.Success(NextWorkflowOutcome.Ready(active.executionId, true, role.id))
                }
            }
        }
        val id = ids.next()
        val resources = listOf(ContextResource(root.resolve(state.intake.path), Path.of(state.intake.path), state.intake.hash, "Feature goal")) +
            bundle.artifacts.map { ContextResource(bundle.directory.resolve(it.path), it.path, it.hash, "OpenSpec change artifact") }
        val subject = current.flatMap { it.files }.sortedBy { it.path }
        val task = TaskDefinition("Revise planning bundle", role.instructions + "\n\n" + instructions +
            "\n\nPlanning rejection feedback:\n" + feedback + "\n\nCurrent subject:\n" +
            subject.joinToString("\n") { "${it.path} ${it.hash.value}" } + questionAnswers(state, ordered, revisionNumber))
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
                      state: AuthoringState, resolved: ResolvedAuthoring, artifactId: AuthoringArtifactId): SddResult<NextWorkflowOutcome> {
        val isProposal = artifactId == resolved.plan.mapping.proposal
        val isTasks = artifactId == resolved.plan.mapping.tasks
        if (!isProposal && !isTasks && artifactId !in resolved.plan.planningApprovalArtifacts) {
            return SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
        }
        val revisionNumber = (state.revisions.filter { it.artifactId == artifactId }.maxOfOrNull { it.revision } ?: 0) + 1
        val openSpecState = resolved.status.artifacts.singleOrNull { it.id == artifactId }?.state
        if (openSpecState != OpenSpecArtifactState.READY && !((isProposal || isTasks) && revisionNumber > 1 && openSpecState == OpenSpecArtifactState.COMPLETE)) {
            return SddResult.Failure(SddFailure(FailureCode.STALE_CONFIGURATION, "OpenSpec artifact is not ready"))
        }
        val role = when { isProposal -> AuthoringRoles.proposal; isTasks -> AuthoringRoles.tasksAuthor; else -> AuthoringRoles.artifactAuthor }
        val instruction = resolved.instructions.getValue(artifactId)
        val kind = if ((isProposal || isTasks) && revisionNumber > 1) AuthoringExecutionKind.CHECKPOINT_REVISION else AuthoringExecutionKind.ARTIFACT
        val contract = AuthoringExecutionContract(kind, listOf(artifactId), revisionNumber,
            resolved.plan.schema.graphHash, resolved.instructionHash(artifactId), resolved.plan.artifacts.single { it.id == artifactId }.targets)
        val fingerprint = ExecutionFingerprint(FeatureWorkflow.id, FeatureWorkflow.VERSION, role.id,
            role.version, AuthoringRoles.output.schemaId, authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray()),
            revision.commitId, revision.snapshotHash, bundle.artifacts.map { EvidenceInput(it.path.joinToString("/"), it.hash) }.sortedBy { it.path })
        val active = workflow.attempts.singleOrNull { it.executionId == workflow.activeExecutionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == fingerprint }
        if (active != null) {
            when (val existing = reader.load(root, active.executionId)) {
                is SddResult.Failure -> if (existing.failure.code != FailureCode.EXECUTION_NOT_FOUND) return existing
                is SddResult.Success -> if (existing.value.changeId == changeId &&
                    existing.value.roleId == role.id && existing.value.roleVersion == role.version &&
                    existing.value.outputSchemaId == fingerprint.outputSchemaId && existing.value.outputSchemaHash == fingerprint.outputSchemaHash &&
                    existing.value.revision.commitId == revision.commitId && existing.value.revision.snapshotHash == revision.snapshotHash &&
                    existing.value.contextInputs.filterNot { it.path == state.intake.path } == fingerprint.openSpecInputs &&
                    existing.value.authoring == contract &&
                    !java.nio.file.Files.exists(existing.value.directory.resolve("submission.json"))) {
                    return SddResult.Success(NextWorkflowOutcome.Ready(active.executionId, true, role.id))
                }
            }
        }
        val id = ids.next()
        val resources = listOf(ContextResource(root.resolve(state.intake.path), Path.of(state.intake.path), state.intake.hash, "Feature goal")) +
            bundle.artifacts.map { ContextResource(bundle.directory.resolve(it.path), it.path, it.hash, "OpenSpec change artifact") }
        val feedback = when {
            isProposal -> state.decisions.lastOrNull { it.checkpoint == PROPOSAL_APPROVED && it.value == DecisionValue.REJECTED }?.feedback
            isTasks -> state.decisions.lastOrNull { it.checkpoint == TASKS_APPROVED && it.value == DecisionValue.REJECTED }?.feedback
            else -> null
        }
        val taskInstructions = buildString {
            append(instruction.instruction).append('\n').append(instruction.template)
            if (isTasks) {
                val planning = resolved.plan.planningApprovalArtifacts.sortedBy { it.value }.flatMap { planningId ->
                    state.revisions.lastOrNull { it.artifactId == planningId && it.disposition == RecordDisposition.CURRENT }?.files.orEmpty()
                }
                append("\n\nApproved planning bindings:\n")
                planning.sortedBy { it.path }.forEach { append(it.path).append(' ').append(it.hash.value).append('\n') }
            }
            if (feedback != null) append("\n\n${if (isProposal) "Proposal" else "Tasks"} rejection feedback:\n").append(feedback)
            append(questionAnswers(state, listOf(artifactId), revisionNumber))
        }
        val execution = ExecutionPackage(id, changeId, FeatureWorkflow.VERSION, role,
            TaskDefinition("Write ${artifactId.value}", taskInstructions), resources, AuthoringRoles.output,
            role.permissions, revision, clock.instant(), contract)
        when (val exported = exporter.export(root, execution)) { is SddResult.Failure -> return exported; else -> Unit }
        when (val saved = runtimeStore.saveState(root, updater.executionStarted(workflow, id, fingerprint))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        return SddResult.Success(NextWorkflowOutcome.Ready(id, false, role.id))
    }

    private fun questionAnswers(state: AuthoringState, artifactIds: List<AuthoringArtifactId>, revision: Int): String {
        val round = state.questionRounds.lastOrNull {
            it.disposition == RecordDisposition.CURRENT && it.resumeArtifacts.sortedBy { id -> id.value } == artifactIds.sortedBy { id -> id.value } &&
                it.requestedRevision == revision && it.answers.isNotEmpty()
        } ?: return ""
        return "\n\nUser answers to ${round.id.value}:\n" + round.answers.joinToString("\n") {
            "${it.questionId}: ${it.value}"
        }
    }
}

internal fun currentDeliveryDecisions(state: AuthoringState, plan: AuthoringPlan): SddResult<List<ApprovalDecision>> {
    val current = state.revisions.filter { it.disposition == RecordDisposition.CURRENT }.associateBy { it.artifactId }
    val proposal = current[plan.mapping.proposal]?.files
        ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Delivery proposal is missing"))
    val planning = plan.planningApprovalArtifacts.sortedBy { it.value }.flatMap { artifact ->
        current[artifact]?.files ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Delivery planning artifact is missing"))
    }
    val tasks = current[plan.mapping.tasks]?.files
        ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Delivery tasks are missing"))
    fun sorted(bindings: List<ContentBinding>) = bindings.sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
    val subjects = listOf(PROPOSAL_APPROVED to sorted(proposal), PLANNING_APPROVED to sorted(planning),
        TASKS_APPROVED to sorted(planning + tasks))
    val decisions = subjects.map { (checkpoint, subject) ->
        state.decisions.lastOrNull { it.checkpoint == checkpoint && it.subject == subject && it.value == DecisionValue.APPROVED }
            ?: return SddResult.Failure(SddFailure(FailureCode.RUNTIME_DATA_INVALID, "Delivery checkpoint is missing"))
    }
    return SddResult.Success(decisions)
}

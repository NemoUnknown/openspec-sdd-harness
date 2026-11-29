package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.generic.*
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FilePromotionStore
import dev.sdd.harness.cli.runtime.PromotionPhase
import dev.sdd.harness.cli.runtime.PromotionFiles
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.evidence.EvidenceBinding
import dev.sdd.harness.core.id.*
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.agent.AuthoringExecutionContract
import dev.sdd.harness.agent.AuthoringExecutionKind
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.openspec.OpenSpecArtifactState
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.FileSystems

/** Called under the change lock. */
internal class AuthoringSubmissionWorkflow(
    openSpec: OpenSpecCli,
    private val authoringStore: FileAuthoringStore,
    private val runtimeStore: FileRuntimeStore,
    private val submissions: GenericSubmissionService,
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val promotion: ArtifactPromotionService = ArtifactPromotionService(openSpec),
) {
    private val context = AuthoringContext(openSpec)
    private val invalidator = AuthoringInvalidator()
    private val freshness = AuthoringFreshnessStore()
    private val drift = AuthoringDriftReconciler(openSpec, authoringStore)

    fun submit(root: Path, record: GenericExecutionRecord, resultFile: Path): SddResult<SubmissionOutcome> {
        val contract = record.authoring ?: return failure(FailureCode.RUNTIME_DATA_INVALID, "Missing authoring contract")
        val loaded = when (val result = authoringStore.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return failure(FailureCode.RUNTIME_CONFLICT, "Change was not started")
        }
        val resolved = when (val result = context.resolve(root, record.changeId, loaded.state)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val pendingPromotion = when (val receipt = FilePromotionStore().load(root, record.executionId)) {
            is SddResult.Failure -> return receipt
            is SddResult.Success -> receipt.value?.phase in setOf(PromotionPhase.PREPARED, PromotionPhase.FILES_APPLIED)
        }
        val state = if (pendingPromotion) loaded.state else when (val result =
            drift.reconcileCurrent(root, resolved.plan, loaded.state, changeSource, revisionSource)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (contract.kind == dev.sdd.harness.agent.AuthoringExecutionKind.QUESTION_REVIEW) {
            return submitQuestionReview(root, record, resultFile, contract, state, resolved)
        }
        if (contract.kind == AuthoringExecutionKind.CHECKPOINT_REVISION && contract.artifactIds.size > 1) {
            return submitPlanningRevision(root, record, resultFile, contract, state, resolved)
        }
        val artifactId = contract.artifactIds.singleOrNull()
            ?: return failure(FailureCode.RUNTIME_CONFLICT, "Authoring execution must name one artifact")
        val isProposal = artifactId == resolved.plan.mapping.proposal
        val isTasks = artifactId == resolved.plan.mapping.tasks
        if (!isProposal && !isTasks && artifactId !in resolved.plan.planningApprovalArtifacts) return failure(FailureCode.RUNTIME_CONFLICT, "Artifact is outside authoring")
        val role = when { isProposal -> AuthoringRoles.proposal; isTasks -> AuthoringRoles.tasksAuthor; else -> AuthoringRoles.artifactAuthor }
        if (contract.graphHash != resolved.plan.schema.graphHash ||
            contract.instructionHash != resolved.instructionHash(artifactId) || contract.targets != resolved.plan.artifacts.single { it.id == artifactId }.targets ||
            record.roleId != role.id || record.roleVersion != role.version ||
            record.outputSchemaId != AuthoringRoles.output.schemaId || record.outputSchemaHash != authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray())) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Authoring execution contract is stale")
        }
        val nextRevision = (state.revisions.filter { it.artifactId == artifactId }.maxOfOrNull { it.revision } ?: 0) + 1
        val alreadyRecorded = state.revisions.firstOrNull { it.artifactId == artifactId && it.executionId == record.executionId }
        if (contract.revision != nextRevision && alreadyRecorded == null) return failure(FailureCode.RUNTIME_CONFLICT, "Authoring revision is stale")
        if (!isProposal && alreadyRecorded == null && resolved.status.artifacts.singleOrNull { it.id == artifactId }?.state != OpenSpecArtifactState.READY &&
            !(isTasks && nextRevision > 1 && resolved.status.artifacts.singleOrNull { it.id == artifactId }?.state == OpenSpecArtifactState.COMPLETE)) {
            return failure(FailureCode.STALE_CONFIGURATION, "OpenSpec artifact is not ready")
        }
        val promotionReceipt = when (val result = FilePromotionStore().load(root, record.executionId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val workflow = when (val result = runtimeStore.loadState(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return failure(FailureCode.RUNTIME_CONFLICT, "Workflow state is missing")
        }
        val expectedFingerprint = ExecutionFingerprint(FeatureWorkflow.id, record.workflowVersion, record.roleId,
            record.roleVersion, record.outputSchemaId, record.outputSchemaHash, record.revision.commitId,
            record.revision.snapshotHash,
            record.contextInputs.filterNot { it.path == state.intake.path }.sortedBy { it.path })
        if (workflow.activeExecutionId != record.executionId || workflow.attempts.none {
                it.executionId == record.executionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == expectedFingerprint
            }) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Authoring execution is not active")
        }
        val currentRevision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val currentBundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val expectedInputs = (listOf(state.intake.path to state.intake.hash) +
            currentBundle.artifacts.map { it.path.joinToString("/") to it.hash }).sortedBy { it.first }
        if (promotionReceipt == null && (currentRevision.commitId != record.revision.commitId || currentRevision.snapshotHash != record.revision.snapshotHash ||
            expectedInputs != record.contextInputs.map { it.path to it.hash }.sortedBy { it.first })) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Repository or OpenSpec inputs changed")
        }
        val validator = AuthoringResultValidator(record.executionId, contract, record.directory,
            state.revisions.lastOrNull { it.artifactId == artifactId && it.disposition == RecordDisposition.CURRENT }
                ?.files?.map { it.path.substringAfter("openspec/changes/${record.changeId.value}/") }?.toSet().orEmpty())
        val receipt = when (val result = submissions.submit(root, record.executionId, resultFile, validator)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val parsed = when (val result = validator.decode(Files.readAllBytes(receipt.resultFile))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (parsed.status == RoleResultStatus.NEEDS_USER_INPUT) {
            return recordFollowUp(root, record, contract, state, resolved.plan.mapping.proposal, parsed, receipt)
        }
        if (parsed.status != RoleResultStatus.COMPLETED) return failure(FailureCode.ROLE_OUTPUT_INVALID, "Artifact authoring must complete before publication")
        if (alreadyRecorded != null) {
            if (alreadyRecorded.revision != contract.revision) return failure(FailureCode.RUNTIME_CONFLICT, "Recorded revision identity differs")
            when (val saved = persistMetadata(root, record, receipt, artifactId)) { is SddResult.Failure -> return saved; else -> Unit }
            val baseline = when (val loaded = freshness.load(root, record.changeId)) {
                is SddResult.Failure -> return loaded
                is SddResult.Success -> loaded.value
            }
            val proposalExecution = if (isProposal) record.executionId else state.revisions.lastOrNull {
                it.artifactId == resolved.plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
            }?.executionId ?: baseline?.executionId
            if (baseline?.executionId != proposalExecution) return failure(FailureCode.RUNTIME_CONFLICT, "Published proposal freshness record is missing")
            when (val marked = promotion.markStateRecorded(root, record.executionId)) { is SddResult.Failure -> return marked; else -> Unit }
            return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash, alreadyRecorded.files, artifactId))
        }
        val previous = state.revisions.lastOrNull { it.artifactId == artifactId && it.disposition == RecordDisposition.CURRENT }?.files.orEmpty()
        if (previous.isNotEmpty() && parsed.operations.all { op ->
                op.type == CandidateOperationType.WRITE && previous.any { prior ->
                    prior.path == "openspec/changes/${record.changeId.value}/${op.target.joinToString("/")}" &&
                        prior.hash.value == authoringHash(Files.readAllBytes(record.directory.resolve(requireNotNull(op.candidate))))
                }
            }) return failure(FailureCode.PROMOTION_CONFLICT, "Revision repeats the rejected proposal")
        val promoted = when (val result = promotion.promote(root, PromotionRequest(record.executionId, record.changeId,
            contract.artifactIds, parsed.operations, contract.targets, previous))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        when (val saved = persistMetadata(root, record, receipt, artifactId)) { is SddResult.Failure -> return saved; else -> Unit }
        val afterPromotionRevision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val afterPromotionBundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val proposalExecution = if (isProposal) record.executionId else when (val found =
            proposalExecution(root, record.changeId, state, resolved.plan.mapping.proposal)) {
            is SddResult.Failure -> return found
            is SddResult.Success -> found.value
        }
        when (val saved = freshness.save(root, record.changeId,
            freshness.capture(root, proposalExecution, afterPromotionRevision, afterPromotionBundle))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        val updated = invalidator.revise(resolved.plan, state,
            ArtifactRevision(artifactId, contract.revision, promoted.bindings, RevisionProducer.AGENT, record.executionId))
        when (val saved = authoringStore.save(root, updated)) { is SddResult.Failure -> return saved; else -> Unit }
        when (val marked = promotion.markStateRecorded(root, record.executionId)) { is SddResult.Failure -> return marked; else -> Unit }
        return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash, promoted.bindings, artifactId))
    }

    private fun submitQuestionReview(root: Path, record: GenericExecutionRecord, resultFile: Path,
                                     contract: dev.sdd.harness.agent.AuthoringExecutionContract,
                                     state: AuthoringState, resolved: ResolvedAuthoring): SddResult<SubmissionOutcome> {
        val proposal = state.revisions.lastOrNull { it.artifactId == resolved.plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT }
            ?: return failure(FailureCode.RUNTIME_CONFLICT, "Approved proposal is missing")
        val approved = state.decisions.lastOrNull { it.checkpoint == PROPOSAL_APPROVED && it.subject == proposal.files }
        if (approved?.value != DecisionValue.APPROVED) return failure(FailureCode.APPROVAL_NOT_EXPECTED, "Proposal is not approved")
        val role = AuthoringRoles.questionReviewer
        if (record.roleId != role.id || record.roleVersion != role.version || record.outputSchemaId != AuthoringRoles.output.schemaId ||
            record.outputSchemaHash != authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray()) ||
            contract.artifactIds != listOf(resolved.plan.mapping.proposal) || contract.graphHash != resolved.plan.schema.graphHash ||
            contract.instructionHash != ArtifactHash(authoringHash(role.instructions.encodeToByteArray())) || contract.targets.isNotEmpty()) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Question-review execution contract is stale")
        }
        val roundId = QuestionRoundId("questions-${contract.revision.toString().padStart(4, '0')}")
        val existingRound = state.questionRounds.firstOrNull { it.id == roundId }
        if (contract.revision != state.questionRounds.size + 1 && existingRound == null) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Question-review revision is stale")
        }
        val workflow = when (val result = runtimeStore.loadState(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return failure(FailureCode.RUNTIME_CONFLICT, "Workflow state is missing")
        }
        val expectedFingerprint = ExecutionFingerprint(FeatureWorkflow.id, record.workflowVersion, record.roleId,
            record.roleVersion, record.outputSchemaId, record.outputSchemaHash, record.revision.commitId,
            record.revision.snapshotHash, record.contextInputs.filterNot { it.path == state.intake.path }.sortedBy { it.path })
        if (workflow.activeExecutionId != record.executionId || workflow.attempts.none {
                it.executionId == record.executionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == expectedFingerprint
            }) return failure(FailureCode.RUNTIME_CONFLICT, "Question-review execution is not active")
        val revision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val bundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val expectedInputs = (listOf(state.intake.path to state.intake.hash) +
            bundle.artifacts.map { it.path.joinToString("/") to it.hash }).sortedBy { it.first }
        if (revision.commitId != record.revision.commitId || revision.snapshotHash != record.revision.snapshotHash ||
            expectedInputs != record.contextInputs.map { it.path to it.hash }.sortedBy { it.first }) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Question-review inputs changed")
        }
        val validator = AuthoringResultValidator(record.executionId, contract, record.directory)
        val receipt = when (val result = submissions.submit(root, record.executionId, resultFile, validator)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val parsed = when (val result = validator.decode(Files.readAllBytes(receipt.resultFile))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val pending = QuestionRound(roundId, ArtifactHash("0".repeat(64)), proposal.files, parsed.questions,
            emptyList(), emptyList(), null)
        val round = pending.copy(roundHash = questionRoundHash(pending))
        if (existingRound != null) {
            if (existingRound.copy(answers = emptyList()) != round) return failure(FailureCode.RUNTIME_CONFLICT, "Question round differs from recorded result")
            return SddResult.Success(QuestionSubmissionOutcome(record.executionId, receipt.resultHash, existingRound))
        }
        val updated = invalidator.replaceQuestionRound(resolved.plan, state, round)
        when (val saved = authoringStore.save(root, updated)) { is SddResult.Failure -> return saved; else -> Unit }
        return SddResult.Success(QuestionSubmissionOutcome(record.executionId, receipt.resultHash, round))
    }

    private fun submitPlanningRevision(root: Path, record: GenericExecutionRecord, resultFile: Path,
                                       contract: AuthoringExecutionContract, state: AuthoringState,
                                       resolved: ResolvedAuthoring): SddResult<SubmissionOutcome> {
        val ids = contract.artifactIds.sortedBy { it.value }
        val role = AuthoringRoles.planningReviser
        val current = state.revisions.filter { it.disposition == RecordDisposition.CURRENT && it.artifactId in ids }
        val instructions = ids.joinToString("\n\n") { artifact ->
            resolved.instructions.getValue(artifact).let { "${artifact.value}:\n${it.instruction}\n${it.template}" }
        }
        val targets = ids.flatMap { artifact -> resolved.plan.artifacts.single { it.id == artifact }.targets }
            .sortedWith(compareBy(GeneratedTarget::pattern, GeneratedTarget::glob))
        val alreadyRecorded = state.revisions.filter { it.executionId == record.executionId && it.artifactId in ids }
        if (ids.toSet() != resolved.plan.planningApprovalArtifacts || current.map { it.artifactId }.toSet() != ids.toSet() ||
            record.roleId != role.id || record.roleVersion != role.version ||
            record.outputSchemaId != AuthoringRoles.output.schemaId ||
            record.outputSchemaHash != authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray()) ||
            contract.graphHash != resolved.plan.schema.graphHash ||
            contract.instructionHash != ArtifactHash(authoringHash(instructions.encodeToByteArray())) ||
            contract.targets != targets ||
            (alreadyRecorded.isEmpty() && contract.revision != (state.revisions.filter { it.artifactId in ids }.maxOfOrNull { it.revision } ?: 0) + 1)) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Planning revision contract is stale")
        }
        if (alreadyRecorded.isEmpty()) {
            val action = AuthoringDecider().decide(resolved.plan, state, true)
            val expected = action is AuthoringNext.ReviseCheckpoint && action.checkpoint == PLANNING_APPROVED ||
                action is AuthoringNext.ResumeAfterQuestions && action.artifactIds.sortedBy { it.value } == ids &&
                    action.revision == contract.revision
            if (!expected) return failure(FailureCode.APPROVAL_NOT_EXPECTED, "Planning revision is not requested")
        }
        val workflow = when (val result = runtimeStore.loadState(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value ?: return failure(FailureCode.RUNTIME_CONFLICT, "Workflow state is missing")
        }
        val fingerprint = ExecutionFingerprint(FeatureWorkflow.id, record.workflowVersion, record.roleId, record.roleVersion,
            record.outputSchemaId, record.outputSchemaHash, record.revision.commitId, record.revision.snapshotHash,
            record.contextInputs.filterNot { it.path == state.intake.path }.sortedBy { it.path })
        if (workflow.activeExecutionId != record.executionId || workflow.attempts.none {
                it.executionId == record.executionId && it.disposition == AttemptDisposition.ACTIVE && it.fingerprint == fingerprint
            }) return failure(FailureCode.RUNTIME_CONFLICT, "Planning revision execution is not active")
        val promotionReceipt = when (val result = FilePromotionStore().load(root, record.executionId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val revision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val bundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val expectedInputs = (listOf(state.intake.path to state.intake.hash) + bundle.artifacts.map { it.path.joinToString("/") to it.hash }).sortedBy { it.first }
        if (promotionReceipt == null && (revision.commitId != record.revision.commitId || revision.snapshotHash != record.revision.snapshotHash ||
            expectedInputs != record.contextInputs.map { it.path to it.hash }.sortedBy { it.first })) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Planning revision inputs changed")
        }
        val previous = current.flatMap { it.files }.sortedBy { it.path }
        val validator = AuthoringResultValidator(record.executionId, contract, record.directory,
            previous.map { it.path.substringAfter("openspec/changes/${record.changeId.value}/") }.toSet())
        val receipt = when (val result = submissions.submit(root, record.executionId, resultFile, validator)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val parsed = when (val result = validator.decode(Files.readAllBytes(receipt.resultFile))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (parsed.status == RoleResultStatus.NEEDS_USER_INPUT) {
            return recordFollowUp(root, record, contract, state, resolved.plan.mapping.proposal, parsed, receipt)
        }
        if (parsed.status != RoleResultStatus.COMPLETED) return failure(FailureCode.ROLE_OUTPUT_INVALID, "Planning revision must complete")
        if (alreadyRecorded.isNotEmpty()) {
            if (promotionReceipt == null || alreadyRecorded.any { it.revision != contract.revision }) {
                return failure(FailureCode.RUNTIME_CONFLICT, "Recorded planning revision is incomplete")
            }
            alreadyRecorded.forEach { artifact ->
                when (val saved = persistMetadata(root, record, receipt, artifact.artifactId)) {
                    is SddResult.Failure -> return saved
                    else -> Unit
                }
            }
            when (val marked = promotion.markStateRecorded(root, record.executionId)) {
                is SddResult.Failure -> return marked
                else -> Unit
            }
            return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash,
                alreadyRecorded.flatMap { it.files }.sortedBy { it.path }, alreadyRecorded.first().artifactId))
        }
        val prefix = "openspec/changes/${record.changeId.value}/"
        val owners = parsed.operations.map { operation ->
            val target = operation.target.joinToString("/")
            val matches = ids.filter { id -> resolved.plan.artifacts.single { it.id == id }.targets.any { generated ->
                if (generated.glob) FileSystems.getDefault().getPathMatcher("glob:${generated.pattern}").matches(operation.target)
                else generated.pattern == target
            } }
            if (matches.size != 1) return failure(FailureCode.ROLE_OUTPUT_INVALID, "Planning target has ambiguous ownership")
            operation to matches.single()
        }
        val changedOwners = owners.filter { (operation, _) ->
            val oldHash = previous.firstOrNull { it.path == prefix + operation.target.joinToString("/") }?.hash?.value
            val newHash = if (operation.type == CandidateOperationType.DELETE) null else
                runCatching { PromotionFiles.hash(PromotionFiles.bytes(root, record.directory.resolve(requireNotNull(operation.candidate)))) }
                    .getOrElse { return failure(FailureCode.ROLE_OUTPUT_INVALID, "Planning candidate changed or is unsafe") }
            oldHash != newHash
        }
        if (changedOwners.isEmpty()) return failure(FailureCode.ARTIFACT_VALIDATION_FAILED, "Planning revision repeats the rejected subject")
        val promoted = when (val result = promotion.promote(root, PromotionRequest(record.executionId, record.changeId,
            ids, parsed.operations, targets, previous))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val touched = changedOwners.map { it.second }.toSet()
        touched.forEach { id ->
            when (val saved = persistMetadata(root, record, receipt, id)) { is SddResult.Failure -> return saved; else -> Unit }
        }
        val afterRevision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val afterBundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val proposalExecution = when (val found = proposalExecution(root, record.changeId, state, resolved.plan.mapping.proposal)) {
            is SddResult.Failure -> return found
            is SddResult.Success -> found.value
        }
        when (val saved = freshness.save(root, record.changeId,
            freshness.capture(root, proposalExecution, afterRevision, afterBundle))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        var updated = state
        touched.sortedBy { it.value }.forEach { id ->
            val paths = current.single { it.artifactId == id }.files.map { it.path }.toSet() +
                owners.filter { it.second == id }.map { prefix + it.first.target.joinToString("/") }
            val files = promoted.bindings.filter { it.path in paths }
            updated = invalidator.revise(resolved.plan, updated,
                ArtifactRevision(id, contract.revision, files, RevisionProducer.AGENT, record.executionId))
        }
        when (val saved = authoringStore.save(root, updated)) { is SddResult.Failure -> return saved; else -> Unit }
        when (val marked = promotion.markStateRecorded(root, record.executionId)) { is SddResult.Failure -> return marked; else -> Unit }
        return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash, promoted.bindings, touched.first()))
    }

    private fun recordFollowUp(root: Path, record: GenericExecutionRecord, contract: AuthoringExecutionContract,
                               state: AuthoringState, proposalId: AuthoringArtifactId, parsed: ParsedAuthoringResult,
                               receipt: SubmissionReceipt): SddResult<SubmissionOutcome> {
        val existing = state.questionRounds.lastOrNull {
            it.disposition == RecordDisposition.CURRENT && it.resumeArtifacts == contract.artifactIds &&
                it.requestedRevision == contract.revision && it.questions == parsed.questions
        }
        if (existing != null) return SddResult.Success(QuestionSubmissionOutcome(record.executionId, receipt.resultHash, existing))
        val proposal = state.revisions.lastOrNull { it.artifactId == proposalId && it.disposition == RecordDisposition.CURRENT }
            ?: return failure(FailureCode.RUNTIME_DATA_INVALID, "Current proposal is missing")
        val roundId = QuestionRoundId("questions-${(state.questionRounds.size + 1).toString().padStart(4, '0')}")
        val pending = QuestionRound(roundId, ArtifactHash("0".repeat(64)), proposal.files, parsed.questions,
            emptyList(), contract.artifactIds.sortedBy { it.value }, contract.revision)
        val round = pending.copy(roundHash = questionRoundHash(pending))
        val updated = state.copy(questionRounds = state.questionRounds.map {
            if (it.disposition == RecordDisposition.CURRENT) it.copy(disposition = RecordDisposition.SUPERSEDED) else it
        } + round)
        when (val saved = authoringStore.save(root, updated)) { is SddResult.Failure -> return saved; else -> Unit }
        return SddResult.Success(QuestionSubmissionOutcome(record.executionId, receipt.resultHash, round))
    }

    private fun persistMetadata(root: Path, record: GenericExecutionRecord, receipt: SubmissionReceipt, artifactId: AuthoringArtifactId): SddResult<Unit> {
        val artifact = Artifact(ArtifactId("${artifactId.value}-${record.executionId.value}"), ArtifactType(artifactId.value), receipt.resultFile,
            ArtifactHash(receipt.resultHash), record.executionId, receipt.acceptedAt)
        when (val saved = runtimeStore.saveArtifact(root, artifact)) { is SddResult.Failure -> return saved; else -> Unit }
        val evidence = Evidence(EvidenceId("${artifactId.value}-valid-${record.executionId.value}"), GateId("${artifactId.value}-valid"),
            artifact.id, artifact.hash, record.executionId,
            EvidenceBinding(FeatureWorkflow.id, record.workflowVersion, record.outputSchemaId, record.outputSchemaHash,
                record.revision.commitId, record.revision.snapshotHash, record.contextInputs), receipt.acceptedAt)
        return runtimeStore.saveEvidence(root, evidence)
    }

    private fun proposalExecution(root: Path, changeId: ChangeId, state: AuthoringState,
                                  proposalId: AuthoringArtifactId): SddResult<ExecutionId> {
        state.revisions.lastOrNull { it.artifactId == proposalId && it.disposition == RecordDisposition.CURRENT }
            ?.executionId?.let { return SddResult.Success(it) }
        return when (val loaded = freshness.load(root, changeId)) {
            is SddResult.Failure -> loaded
            is SddResult.Success -> loaded.value?.executionId?.let { SddResult.Success(it) }
                ?: failure(FailureCode.RUNTIME_CONFLICT, "Proposal execution is missing")
        }
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))
}

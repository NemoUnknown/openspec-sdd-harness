package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.generic.*
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FilePromotionStore
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.evidence.EvidenceBinding
import dev.sdd.harness.core.id.*
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Files
import java.nio.file.Path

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
        if (contract.kind == dev.sdd.harness.agent.AuthoringExecutionKind.QUESTION_REVIEW) {
            return submitQuestionReview(root, record, resultFile, contract, loaded.state, resolved)
        }
        val artifactId = resolved.plan.mapping.proposal
        if (contract.artifactIds != listOf(artifactId) || contract.graphHash != resolved.plan.schema.graphHash ||
            contract.instructionHash != resolved.instructionHash(artifactId) || contract.targets != resolved.plan.artifacts.single { it.id == artifactId }.targets ||
            record.roleId != AuthoringRoles.proposal.id || record.roleVersion != AuthoringRoles.proposal.version ||
            record.outputSchemaId != AuthoringRoles.output.schemaId || record.outputSchemaHash != authoringHash(AuthoringRoles.SCHEMA.encodeToByteArray())) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Authoring execution contract is stale")
        }
        val nextRevision = (loaded.state.revisions.filter { it.artifactId == artifactId }.maxOfOrNull { it.revision } ?: 0) + 1
        val alreadyRecorded = loaded.state.revisions.firstOrNull { it.artifactId == artifactId && it.executionId == record.executionId }
        if (contract.revision != nextRevision && alreadyRecorded == null) return failure(FailureCode.RUNTIME_CONFLICT, "Authoring revision is stale")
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
            record.contextInputs.filterNot { it.path == loaded.state.intake.path }.sortedBy { it.path })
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
        val expectedInputs = (listOf(loaded.state.intake.path to loaded.state.intake.hash) +
            currentBundle.artifacts.map { it.path.joinToString("/") to it.hash }).sortedBy { it.first }
        if (promotionReceipt == null && (currentRevision.commitId != record.revision.commitId || currentRevision.snapshotHash != record.revision.snapshotHash ||
            expectedInputs != record.contextInputs.map { it.path to it.hash }.sortedBy { it.first })) {
            return failure(FailureCode.RUNTIME_CONFLICT, "Repository or OpenSpec inputs changed")
        }
        val validator = AuthoringResultValidator(record.executionId, contract, record.directory,
            loaded.state.revisions.lastOrNull { it.artifactId == artifactId && it.disposition == RecordDisposition.CURRENT }
                ?.files?.map { it.path.substringAfter("openspec/changes/${record.changeId.value}/") }?.toSet().orEmpty())
        val receipt = when (val result = submissions.submit(root, record.executionId, resultFile, validator)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val parsed = when (val result = validator.decode(Files.readAllBytes(receipt.resultFile))) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (parsed.status != RoleResultStatus.COMPLETED) return failure(FailureCode.ROLE_OUTPUT_INVALID, "Proposal authoring must complete before publication")
        if (alreadyRecorded != null) {
            if (alreadyRecorded.revision != contract.revision) return failure(FailureCode.RUNTIME_CONFLICT, "Recorded revision identity differs")
            when (val saved = persistMetadata(root, record, receipt)) { is SddResult.Failure -> return saved; else -> Unit }
            val baseline = when (val loaded = freshness.load(root, record.changeId)) {
                is SddResult.Failure -> return loaded
                is SddResult.Success -> loaded.value
            }
            if (baseline?.executionId != record.executionId) return failure(FailureCode.RUNTIME_CONFLICT, "Published proposal freshness record is missing")
            when (val marked = promotion.markStateRecorded(root, record.executionId)) { is SddResult.Failure -> return marked; else -> Unit }
            return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash, alreadyRecorded.files))
        }
        val previous = loaded.state.revisions.lastOrNull { it.artifactId == artifactId && it.disposition == RecordDisposition.CURRENT }?.files.orEmpty()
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
        when (val saved = persistMetadata(root, record, receipt)) { is SddResult.Failure -> return saved; else -> Unit }
        val afterPromotionRevision = when (val result = revisionSource.capture(root)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        val afterPromotionBundle = when (val result = changeSource.load(root, record.changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        when (val saved = freshness.save(root, record.changeId,
            freshness.capture(record.executionId, afterPromotionRevision, afterPromotionBundle))) {
            is SddResult.Failure -> return saved
            else -> Unit
        }
        val updated = invalidator.revise(resolved.plan, loaded.state,
            ArtifactRevision(artifactId, contract.revision, promoted.bindings, RevisionProducer.AGENT, record.executionId))
        when (val saved = authoringStore.save(root, updated)) { is SddResult.Failure -> return saved; else -> Unit }
        when (val marked = promotion.markStateRecorded(root, record.executionId)) { is SddResult.Failure -> return marked; else -> Unit }
        return SddResult.Success(AuthoringSubmissionOutcome(record.executionId, receipt.resultHash, promoted.bindings))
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

    private fun persistMetadata(root: Path, record: GenericExecutionRecord, receipt: SubmissionReceipt): SddResult<Unit> {
        val artifact = Artifact(ArtifactId("proposal-${record.executionId.value}"), ArtifactType("proposal"), receipt.resultFile,
            ArtifactHash(receipt.resultHash), record.executionId, receipt.acceptedAt)
        when (val saved = runtimeStore.saveArtifact(root, artifact)) { is SddResult.Failure -> return saved; else -> Unit }
        val evidence = Evidence(EvidenceId("proposal-valid-${record.executionId.value}"), GateId("proposal-valid"),
            artifact.id, artifact.hash, record.executionId,
            EvidenceBinding(FeatureWorkflow.id, record.workflowVersion, record.outputSchemaId, record.outputSchemaHash,
                record.revision.commitId, record.revision.snapshotHash, record.contextInputs), receipt.acceptedAt)
        return runtimeStore.saveEvidence(root, evidence)
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))
}

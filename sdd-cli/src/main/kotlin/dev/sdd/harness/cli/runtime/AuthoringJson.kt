package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ArtifactRevision
import dev.sdd.harness.core.authoring.AuthoringAnswer
import dev.sdd.harness.core.authoring.AuthoringQuestion
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.QuestionRound
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.authoring.RevisionProducer
import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.QuestionRoundId
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
internal data class AuthoringStateEnvelopeJson(
    val formatVersion: Int = 1,
    val state: AuthoringStateJson,
)

@Serializable
internal data class AuthoringStateJson(
    val changeId: String,
    val schemaName: String,
    val mappingHash: String,
    val graphHash: String,
    val intake: ContentBindingJson,
    val revisions: List<ArtifactRevisionJson>,
    val questionRounds: List<QuestionRoundJson>,
    val decisions: List<ApprovalDecisionJson>,
)

@Serializable internal data class ContentBindingJson(val path: String, val hash: String)

@Serializable
internal data class ArtifactRevisionJson(
    val artifactId: String,
    val revision: Int,
    val files: List<ContentBindingJson>,
    val producer: String,
    val executionId: String?,
    val disposition: String,
)

@Serializable
internal data class AuthoringQuestionJson(
    val id: String,
    val text: String,
    val rationale: String,
    val options: List<String>,
    val allowsFreeForm: Boolean,
)

@Serializable internal data class AuthoringAnswerJson(val questionId: String, val value: String)

@Serializable
internal data class QuestionRoundJson(
    val id: String,
    val roundHash: String,
    val boundInputs: List<ContentBindingJson>,
    val questions: List<AuthoringQuestionJson>,
    val answers: List<AuthoringAnswerJson>,
    val resumeArtifacts: List<String>,
    val requestedRevision: Int?,
    val disposition: String,
)

@Serializable
internal data class ApprovalDecisionJson(
    val checkpoint: String,
    val subject: List<ContentBindingJson>,
    val value: String,
    val feedback: String?,
    val decidedAt: String,
)

internal fun AuthoringState.toJson(): AuthoringStateJson = AuthoringStateJson(
    changeId = changeId.value,
    schemaName = schemaName,
    mappingHash = mappingHash.value,
    graphHash = graphHash.value,
    intake = intake.toJson(),
    revisions = revisions.map(ArtifactRevision::toJson),
    questionRounds = questionRounds.map(QuestionRound::toJson),
    decisions = decisions.map(ApprovalDecision::toJson),
)

internal fun AuthoringStateJson.toState(): AuthoringState = AuthoringState(
    changeId = ChangeId(changeId),
    schemaName = schemaName,
    mappingHash = ArtifactHash(mappingHash),
    graphHash = ArtifactHash(graphHash),
    intake = intake.toBinding(),
    revisions = revisions.map(ArtifactRevisionJson::toRevision),
    questionRounds = questionRounds.map(QuestionRoundJson::toRound),
    decisions = decisions.map(ApprovalDecisionJson::toDecision),
)

private fun ContentBinding.toJson(): ContentBindingJson = ContentBindingJson(path, hash.value)
private fun ContentBindingJson.toBinding(): ContentBinding = ContentBinding(path, ArtifactHash(hash))

private fun ArtifactRevision.toJson(): ArtifactRevisionJson = ArtifactRevisionJson(
    artifactId.value,
    revision,
    files.map(ContentBinding::toJson),
    producer.name,
    executionId?.value,
    disposition.name,
)

private fun ArtifactRevisionJson.toRevision(): ArtifactRevision = ArtifactRevision(
    AuthoringArtifactId(artifactId),
    revision,
    files.map(ContentBindingJson::toBinding),
    RevisionProducer.entries.single { it.name == producer },
    executionId?.let(::ExecutionId),
    RecordDisposition.entries.single { it.name == disposition },
)

private fun QuestionRound.toJson(): QuestionRoundJson = QuestionRoundJson(
    id.value,
    roundHash.value,
    boundInputs.map(ContentBinding::toJson),
    questions.map { AuthoringQuestionJson(it.id, it.text, it.rationale, it.options, it.allowsFreeForm) },
    answers.map { AuthoringAnswerJson(it.questionId, it.value) },
    resumeArtifacts.map { it.value },
    requestedRevision,
    disposition.name,
)

private fun QuestionRoundJson.toRound(): QuestionRound = QuestionRound(
    QuestionRoundId(id),
    ArtifactHash(roundHash),
    boundInputs.map(ContentBindingJson::toBinding),
    questions.map { AuthoringQuestion(it.id, it.text, it.rationale, it.options, it.allowsFreeForm) },
    answers.map { AuthoringAnswer(it.questionId, it.value) },
    resumeArtifacts.map(::AuthoringArtifactId),
    requestedRevision,
    RecordDisposition.entries.single { it.name == disposition },
)

private fun ApprovalDecision.toJson(): ApprovalDecisionJson = ApprovalDecisionJson(
    checkpoint.value,
    subject.map(ContentBinding::toJson),
    value.name,
    feedback,
    decidedAt.toString(),
)

private fun ApprovalDecisionJson.toDecision(): ApprovalDecision = ApprovalDecision(
    ApprovalId(checkpoint),
    subject.map(ContentBindingJson::toBinding),
    DecisionValue.entries.single { it.name == value },
    feedback,
    Instant.parse(decidedAt),
)

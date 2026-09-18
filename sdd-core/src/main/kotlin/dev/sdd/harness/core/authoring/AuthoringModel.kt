package dev.sdd.harness.core.authoring

import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.QuestionRoundId
import java.time.Instant

public data class ContentBinding(
    val path: String,
    val hash: ArtifactHash,
)

public data class SchemaIdentity(
    val name: String,
    val graphHash: ArtifactHash,
)

public data class GeneratedTarget(
    val pattern: String,
    val glob: Boolean,
)

public data class AuthoringArtifactNode(
    val id: AuthoringArtifactId,
    val requires: Set<AuthoringArtifactId>,
    val targets: List<GeneratedTarget>,
)

public data class SemanticArtifactMapping(
    val proposal: AuthoringArtifactId,
    val requirements: Set<AuthoringArtifactId>,
    val design: Set<AuthoringArtifactId>,
    val tasks: AuthoringArtifactId,
)

public data class AuthoringPlan(
    val schema: SchemaIdentity,
    val artifacts: List<AuthoringArtifactNode>,
    val mapping: SemanticArtifactMapping,
    val planningApprovalArtifacts: Set<AuthoringArtifactId>,
)

public enum class RevisionProducer {
    AGENT,
    EXTERNAL_EDIT,
}

public enum class RecordDisposition {
    CURRENT,
    SUPERSEDED,
}

public data class ArtifactRevision(
    val artifactId: AuthoringArtifactId,
    val revision: Int,
    val files: List<ContentBinding>,
    val producer: RevisionProducer,
    val executionId: ExecutionId?,
    val disposition: RecordDisposition = RecordDisposition.CURRENT,
)

public data class AuthoringQuestion(
    val id: String,
    val text: String,
    val rationale: String,
    val options: List<String>,
    val allowsFreeForm: Boolean,
)

public data class AuthoringAnswer(
    val questionId: String,
    val value: String,
)

public data class QuestionRound(
    val id: QuestionRoundId,
    val roundHash: ArtifactHash,
    val boundInputs: List<ContentBinding>,
    val questions: List<AuthoringQuestion>,
    val answers: List<AuthoringAnswer>,
    val resumeArtifacts: List<AuthoringArtifactId>,
    val requestedRevision: Int?,
    val disposition: RecordDisposition = RecordDisposition.CURRENT,
)

public enum class DecisionValue {
    APPROVED,
    REJECTED,
}

public data class ApprovalDecision(
    val checkpoint: ApprovalId,
    val subject: List<ContentBinding>,
    val value: DecisionValue,
    val feedback: String?,
    val decidedAt: Instant,
)

public data class AuthoringState(
    val changeId: ChangeId,
    val schemaName: String,
    val mappingHash: ArtifactHash,
    val graphHash: ArtifactHash,
    val intake: ContentBinding,
    val revisions: List<ArtifactRevision>,
    val questionRounds: List<QuestionRound>,
    val decisions: List<ApprovalDecision>,
)

package dev.sdd.harness.core.gate

import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.GateId

public enum class GateDecision {
    SATISFIED,
    BLOCKED,
}

public enum class GateBlockReason {
    ROLE_NOT_COMPLETED,
    STALE_REPOSITORY,
    STALE_OPENSPEC,
    WORKFLOW_VERSION_MISMATCH,
    OUTPUT_SCHEMA_MISMATCH,
    UNRESOLVED_USER_INTENT,
}

public data class GateEvaluation(
    val gateId: GateId,
    val decision: GateDecision,
    val artifactId: ArtifactId,
    val evidenceId: EvidenceId?,
    val reasons: Set<GateBlockReason>,
) {
    init {
        requireValid()
    }

    internal fun requireValid(): Unit {
        when (decision) {
            GateDecision.SATISFIED -> {
                require(evidenceId != null) { "A satisfied gate evaluation requires evidence" }
                require(reasons.isEmpty()) { "A satisfied gate evaluation cannot contain blocking reasons" }
            }
            GateDecision.BLOCKED -> {
                require(evidenceId == null) { "A blocked gate evaluation cannot contain evidence" }
                require(reasons.isNotEmpty()) { "A blocked gate evaluation requires a blocking reason" }
            }
        }
    }
}

public data class ProjectContextGateInput(
    val artifactId: ArtifactId,
    val evidenceId: EvidenceId,
    val roleCompleted: Boolean,
    val workflowMatches: Boolean,
    val outputSchemaMatches: Boolean,
    val repositoryMatches: Boolean,
    val openSpecMatches: Boolean,
    val unresolvedUserIntent: Boolean,
)

public class ProjectContextGateEvaluator {
    public fun evaluate(input: ProjectContextGateInput): GateEvaluation {
        val reasons: LinkedHashSet<GateBlockReason> = linkedSetOf()
        if (!input.roleCompleted) reasons += GateBlockReason.ROLE_NOT_COMPLETED
        if (!input.repositoryMatches) reasons += GateBlockReason.STALE_REPOSITORY
        if (!input.openSpecMatches) reasons += GateBlockReason.STALE_OPENSPEC
        if (!input.workflowMatches) reasons += GateBlockReason.WORKFLOW_VERSION_MISMATCH
        if (!input.outputSchemaMatches) reasons += GateBlockReason.OUTPUT_SCHEMA_MISMATCH
        if (input.unresolvedUserIntent) reasons += GateBlockReason.UNRESOLVED_USER_INTENT

        return if (reasons.isEmpty()) {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.SATISFIED,
                artifactId = input.artifactId,
                evidenceId = input.evidenceId,
                reasons = emptySet(),
            )
        } else {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.BLOCKED,
                artifactId = input.artifactId,
                evidenceId = null,
                reasons = reasons,
            )
        }
    }
}

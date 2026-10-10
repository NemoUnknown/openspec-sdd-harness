package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId

internal data class PromotionRequest(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val artifactIds: List<AuthoringArtifactId>,
    val operations: List<CandidateOperation>,
    val allowedTargets: List<GeneratedTarget>,
    val previousBindings: List<ContentBinding>,
)

internal data class PromotionResult(val bindings: List<ContentBinding>, val recovered: Boolean)

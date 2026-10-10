package dev.sdd.harness.agent

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId

public enum class AuthoringExecutionKind { ARTIFACT, QUESTION_REVIEW, CHECKPOINT_REVISION }

public data class AuthoringExecutionContract(
    val kind: AuthoringExecutionKind,
    val artifactIds: List<AuthoringArtifactId>,
    val revision: Int,
    val graphHash: ArtifactHash,
    val instructionHash: ArtifactHash,
    val targets: List<GeneratedTarget>,
)

package dev.sdd.harness.core.artifact

import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.ArtifactType
import dev.sdd.harness.core.id.ExecutionId
import java.nio.file.Path
import java.time.Instant

public data class Artifact(
    val id: ArtifactId,
    val type: ArtifactType,
    val location: Path,
    val hash: ArtifactHash,
    val producedBy: ExecutionId,
    val createdAt: Instant,
)


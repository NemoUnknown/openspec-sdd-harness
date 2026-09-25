package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId

internal data class StartRequest(
    val changeId: ChangeId,
    val schemaName: String,
    val goalBytes: ByteArray,
)

internal data class StartOutcome(
    val changeId: ChangeId,
    val schemaName: String,
    val recovered: Boolean,
)

internal enum class StartPhase { PREPARED, CHANGE_CREATED, COMPLETE }

internal data class StartReceipt(
    val formatVersion: Int,
    val changeId: ChangeId,
    val schemaName: String,
    val goalHash: ArtifactHash,
    val graphHash: ArtifactHash?,
    val expectedScaffold: List<ContentBinding>,
    val phase: StartPhase,
)

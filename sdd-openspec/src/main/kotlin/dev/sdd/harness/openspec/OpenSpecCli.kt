package dev.sdd.harness.openspec

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Path

public interface OpenSpecCli {
    public fun capabilities(root: Path): SddResult<OpenSpecCapabilities>
    public fun schemas(root: Path): SddResult<List<OpenSpecSchema>>
    public fun createChange(
        root: Path,
        changeId: ChangeId,
        schema: String,
    ): SddResult<CreatedOpenSpecChange>

    public fun status(root: Path, changeId: ChangeId): SddResult<OpenSpecChangeStatus>
    public fun instructions(
        root: Path,
        changeId: ChangeId,
        artifactId: AuthoringArtifactId,
    ): SddResult<OpenSpecInstructions>

    public fun validate(root: Path, changeId: ChangeId): SddResult<OpenSpecValidation>
    public fun applyInstructions(root: Path, changeId: ChangeId): SddResult<OpenSpecApplyInstructions>
}

public data class OpenSpecCapabilities(val commands: Set<String>)
public data class OpenSpecSchema(
    val name: String,
    val artifactIds: List<AuthoringArtifactId>,
)

public data class CreatedOpenSpecChange(
    val changeId: ChangeId,
    val schemaName: String,
    val changeRoot: Path,
)

public enum class OpenSpecArtifactState { COMPLETE, READY, BLOCKED, SKIPPED }

public data class OpenSpecArtifactStatus(
    val id: AuthoringArtifactId,
    val state: OpenSpecArtifactState,
    val requires: Set<AuthoringArtifactId>,
)

public data class OpenSpecChangeStatus(
    val changeId: ChangeId,
    val schemaName: String,
    val artifacts: List<OpenSpecArtifactStatus>,
)

public data class OpenSpecInstructions(
    val artifactId: AuthoringArtifactId,
    val instruction: String,
    val template: String,
    val generatedTargets: List<GeneratedTarget>,
    val dependencyFiles: List<Path>,
)

public data class OpenSpecIssue(
    val severity: String,
    val path: String?,
    val message: String,
)

public data class OpenSpecValidation(
    val valid: Boolean,
    val issues: List<OpenSpecIssue>,
)

public enum class OpenSpecApplyState { BLOCKED, READY, ALL_DONE }

public data class OpenSpecApplyTask(
    val id: String,
    val description: String,
    val done: Boolean,
)

public data class OpenSpecApplyProgress(
    val total: Int,
    val complete: Int,
    val remaining: Int,
)

public data class OpenSpecApplyInstructions(
    val changeId: ChangeId,
    val schemaName: String,
    val state: OpenSpecApplyState,
    val progress: OpenSpecApplyProgress,
    val tasks: List<OpenSpecApplyTask>,
    val contextFiles: Map<AuthoringArtifactId, List<Path>>,
    val missingArtifacts: List<AuthoringArtifactId>,
    val missingPrerequisites: List<AuthoringArtifactId>,
    val taskTrackingConfigured: Boolean,
    val instruction: String,
)

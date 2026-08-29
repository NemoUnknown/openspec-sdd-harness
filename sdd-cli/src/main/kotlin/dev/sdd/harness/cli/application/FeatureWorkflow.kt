package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.OutputContract
import dev.sdd.harness.agent.RoleDefinition
import dev.sdd.harness.agent.RolePermissions
import dev.sdd.harness.agent.ShellMode
import dev.sdd.harness.agent.TaskDefinition
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.core.workflow.ActionDefinition
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.core.workflow.StageDefinition
import dev.sdd.harness.core.workflow.WorkflowDefinition
import dev.sdd.harness.openspec.ChangeBundle
import java.security.MessageDigest

internal object FeatureWorkflow {
    val id = WorkflowId("feature")
    const val VERSION = "1"
    val stageId = StageId("project-exploration")
    val gateId = GateId("project-context-valid")
    val roleId = RoleId("project-explorer")
    const val ROLE_VERSION = "1"
    const val OUTPUT_SCHEMA_ID = "project-context-v1"
    const val OUTPUT_SCHEMA = "{\"type\":\"object\",\"required\":[\"executionId\",\"status\",\"project\",\"dependencies\",\"conventions\",\"analogousImplementations\",\"reuseCandidates\",\"userIntentGaps\"]}\n"
    val outputSchemaHash: String = sha256(OUTPUT_SCHEMA.toByteArray())

    val permissions = RolePermissions(
        repositoryRead = true,
        repositoryWriteScopes = emptyList(),
        openspecRead = true,
        openspecWrite = false,
        shellMode = ShellMode.SAFE_READ_ONLY,
        outputWriteScopes = listOf("project-context.json"),
    )
    val role = RoleDefinition(
        id = roleId,
        version = ROLE_VERSION,
        description = "Inspect project evidence",
        instructions = "Inspect the project.",
        contextPolicy = ContextPolicyId("project-exploration"),
        outputSchemaId = OUTPUT_SCHEMA_ID,
        permissions = permissions,
    )
    val task = TaskDefinition("Explore project", "Inspect the project.")
    val outputContract = OutputContract(OUTPUT_SCHEMA_ID, OUTPUT_SCHEMA)

    val definition = WorkflowDefinition(
        id,
        VERSION,
        listOf(StageDefinition(stageId, listOf(ActionDefinition.ExecuteRole(roleId)), listOf(gateId))),
    )

    fun fingerprint(
        bundle: ChangeBundle,
        revision: RepositoryRevision,
        role: RoleDefinition,
    ): ExecutionFingerprint = ExecutionFingerprint(
        workflowId = id,
        workflowVersion = VERSION,
        roleId = role.id,
        roleVersion = role.version,
        outputSchemaId = role.outputSchemaId,
        outputSchemaHash = outputSchemaHash,
        repositoryCommitId = revision.commitId,
        repositorySnapshotHash = revision.snapshotHash,
        openSpecInputs = bundle.artifacts
            .map { EvidenceInput(it.path.joinToString("/"), it.hash) }
            .sortedBy(EvidenceInput::path),
    )

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }
}

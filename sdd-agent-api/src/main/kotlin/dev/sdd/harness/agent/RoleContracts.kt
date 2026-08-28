package dev.sdd.harness.agent

import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.RoleId

public data class RoleDefinition(
    val id: RoleId,
    val version: String,
    val description: String,
    val instructions: String,
    val contextPolicy: ContextPolicyId,
    val outputSchemaId: String,
    val permissions: RolePermissions,
)

public data class RolePermissions(
    val repositoryRead: Boolean,
    val repositoryWriteScopes: List<String>,
    val openspecRead: Boolean,
    val openspecWrite: Boolean,
    val shellMode: ShellMode,
    val outputWriteScopes: List<String>,
)

public enum class ShellMode { NONE, SAFE_READ_ONLY, NAMED_COMMANDS }

public data class TaskDefinition(
    val title: String,
    val instructions: String,
)

public data class OutputContract(
    val schemaId: String,
    val schema: String,
)


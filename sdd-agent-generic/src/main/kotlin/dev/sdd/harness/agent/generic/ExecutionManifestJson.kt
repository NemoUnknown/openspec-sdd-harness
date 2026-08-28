package dev.sdd.harness.agent.generic

import kotlinx.serialization.Serializable

@Serializable
internal data class ExecutionManifestJson(
    val executionId: String,
    val changeId: String,
    val workflowVersion: String,
    val role: RoleJson,
    val revision: RevisionJson,
    val context: List<ContextJson>,
    val output: OutputJson,
    val permissions: PermissionsJson,
    val createdAt: String,
)

@Serializable internal data class RoleJson(val id: String, val version: String)
@Serializable
internal data class RevisionJson(
    val commitId: String,
    val changedPaths: List<String>,
    val snapshotHash: String,
)
@Serializable internal data class ContextJson(val path: String, val hash: String, val reason: String)
@Serializable internal data class OutputJson(val schemaId: String, val schemaHash: String)
@Serializable
internal data class PermissionsJson(
    val repositoryRead: Boolean,
    val repositoryWriteScopes: List<String>,
    val openspecRead: Boolean,
    val openspecWrite: Boolean,
    val shellMode: String,
    val outputWriteScopes: List<String>,
)

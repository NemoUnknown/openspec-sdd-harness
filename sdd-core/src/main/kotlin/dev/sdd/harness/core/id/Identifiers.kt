package dev.sdd.harness.core.id

@JvmInline public value class WorkflowId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class StageId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class RoleId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ChangeId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ExecutionId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactType(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactHash(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class GateId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class CommandId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ApprovalId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class AgentId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ContextPolicyId(public val value: String) { init { require(value.isNotBlank()) } }


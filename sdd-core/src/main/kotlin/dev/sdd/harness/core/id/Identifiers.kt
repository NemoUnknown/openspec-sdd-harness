package dev.sdd.harness.core.id

@JvmInline public value class WorkflowId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class StageId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class RoleId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ChangeId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ExecutionId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactType(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ArtifactHash(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class EvidenceId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class GateId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class CommandId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ApprovalId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class AgentId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class ContextPolicyId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class AuthoringArtifactId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class QuestionRoundId(public val value: String) { init { require(value.isNotBlank()) } }

public object RuntimeIdentifierPolicy {
    private val grammar: Regex = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

    public fun isValid(value: String): Boolean = grammar.matches(value)
}

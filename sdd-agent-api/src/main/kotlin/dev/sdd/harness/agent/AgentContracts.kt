package dev.sdd.harness.agent

import dev.sdd.harness.core.id.AgentId
import dev.sdd.harness.core.id.ExecutionId

public interface AgentAdapter {
    public val id: AgentId
    public fun capabilities(): AgentCapabilities
    public fun execute(request: AgentExecutionRequest): AgentExecutionResult
}

public data class AgentCapabilities(
    val filesystemRead: Boolean,
    val filesystemWrite: Boolean,
    val shell: Boolean,
    val structuredOutput: Boolean,
    val toolCalling: Boolean,
)

public data class AgentExecutionRequest(val executionPackage: ExecutionPackage)

public data class AgentExecutionResult(
    val executionId: ExecutionId,
    val status: RoleResultStatus,
    val content: String,
)

public enum class RoleResultStatus {
    COMPLETED,
    BLOCKED,
    NEEDS_CONTEXT,
    NEEDS_USER_INPUT,
    SPEC_CONFLICT,
    DESIGN_CONFLICT,
    PERMISSION_ERROR,
}


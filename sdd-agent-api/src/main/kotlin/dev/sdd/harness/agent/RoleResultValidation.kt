package dev.sdd.harness.agent

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId

public data class ValidatedRoleResult(
    val executionId: ExecutionId,
    val status: RoleResultStatus,
    val attributes: Map<String, String> = emptyMap(),
)

public fun interface RoleResultValidator {
    public fun validate(bytes: ByteArray): SddResult<ValidatedRoleResult>
}

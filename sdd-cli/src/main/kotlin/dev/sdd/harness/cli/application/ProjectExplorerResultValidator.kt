package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.RoleResultValidator
import dev.sdd.harness.agent.ValidatedRoleResult
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class ProjectExplorerResultValidator : RoleResultValidator {
    override fun validate(bytes: ByteArray): SddResult<ValidatedRoleResult> = try {
        val result = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        val executionId = ExecutionId(result.getValue("executionId").jsonPrimitive.content)
        val status = RoleResultStatus.valueOf(result.getValue("status").jsonPrimitive.content)
        result.getValue("project").jsonObject
        listOf("dependencies", "conventions", "analogousImplementations", "reuseCandidates", "userIntentGaps")
            .forEach { result.getValue(it).jsonArray }
        SddResult.Success(ValidatedRoleResult(executionId, status,
            mapOf("userIntentGapCount" to result.getValue("userIntentGaps").jsonArray.size.toString())))
    } catch (_: Exception) {
        SddResult.Failure(SddFailure(FailureCode.ROLE_OUTPUT_INVALID, "Project explorer output is invalid"))
    }
}

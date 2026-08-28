package dev.sdd.harness.agent.generic

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.agent.RoleResultStatus
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlin.io.path.isDirectory
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

public data class SubmissionReceipt(
    val executionId: ExecutionId,
    val resultHash: String,
    val resultFile: Path,
)

public class GenericSubmissionService {
    public fun submit(root: Path, expectedExecutionId: ExecutionId, submittedFile: Path): SddResult<SubmissionReceipt> {
        val executionDirectory = root.resolve(".sdd/runtime/executions").resolve(expectedExecutionId.value)
        if (!executionDirectory.isDirectory()) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${expectedExecutionId.value}' was not found")
        }

        return try {
            val bytes = Files.readAllBytes(submittedFile)
            require(bytes.size <= MAX_RESULT_BYTES) { "result exceeds 1048576 bytes" }
            val submittedExecutionId = validateProjectExplorerResult(bytes.decodeToString())
            if (submittedExecutionId != expectedExecutionId.value) {
                return failure(
                    FailureCode.EXECUTION_ID_MISMATCH,
                    "Expected execution '${expectedExecutionId.value}', received '$submittedExecutionId'",
                )
            }
            val hash = sha256(bytes)
            val resultFile = executionDirectory.resolve("result.json")
            if (Files.exists(resultFile)) {
                val existingHash = sha256(Files.readAllBytes(resultFile))
                return if (existingHash == hash) {
                    SddResult.Success(SubmissionReceipt(expectedExecutionId, hash, resultFile))
                } else {
                    failure(
                        FailureCode.EXECUTION_ALREADY_COMPLETED,
                        "Execution '${expectedExecutionId.value}' already has a different result",
                    )
                }
            }
            val temporary = executionDirectory.resolve(".result-${UUID.randomUUID()}.tmp")
            temporary.writeBytes(bytes)
            Files.move(temporary, resultFile, StandardCopyOption.ATOMIC_MOVE)
            executionDirectory.resolve("submission.json")
                .writeText("{\"executionId\":\"${expectedExecutionId.value}\",\"resultHash\":\"$hash\"}\n")
            SddResult.Success(SubmissionReceipt(expectedExecutionId, hash, resultFile))
        } catch (error: Exception) {
            failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: ${error.message}")
        }
    }

    private fun validateProjectExplorerResult(content: String): String {
        val result = Json.parseToJsonElement(content).jsonObject
        val executionId = result.getValue("executionId").jsonPrimitive.content
        val status = result.getValue("status").jsonPrimitive.content
        require(RoleResultStatus.entries.any { it.name == status }) { "unsupported status '$status'" }
        result.getValue("project").jsonObject
        REQUIRED_ARRAYS.forEach { result.getValue(it).jsonArray }
        return executionId
    }

    private fun failure(code: FailureCode, message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(code, message))

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_RESULT_BYTES = 1_048_576
        val REQUIRED_ARRAYS = listOf(
            "dependencies",
            "conventions",
            "analogousImplementations",
            "reuseCandidates",
            "userIntentGaps",
        )
    }
}

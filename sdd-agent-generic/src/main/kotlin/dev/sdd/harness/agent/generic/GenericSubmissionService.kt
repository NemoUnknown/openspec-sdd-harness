package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

public data class SubmissionReceipt(
    val executionId: ExecutionId,
    val resultHash: String,
    val resultFile: Path,
    val status: RoleResultStatus,
    val userIntentGapCount: Int,
    val acceptedAt: Instant,
)

public class GenericSubmissionService(
    private val clock: Clock = Clock.systemUTC(),
) {
    public fun submit(root: Path, expectedExecutionId: ExecutionId, submittedFile: Path): SddResult<SubmissionReceipt> {
        val directoryResult = resolveExecutionDirectory(root, expectedExecutionId, createExecutionsRoot = false)
        if (directoryResult is SddResult.Failure) return directoryResult
        val executionDirectory = (directoryResult as SddResult.Success).value
        if (!Files.isDirectory(executionDirectory)) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${expectedExecutionId.value}' was not found")
        }

        val bytes = try {
            Files.readAllBytes(submittedFile)
        } catch (error: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read submitted result: ${error.message}")
        }
        if (bytes.size > MAX_RESULT_BYTES) {
            return failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: result exceeds 1048576 bytes")
        }
        val parsedResult = parseProjectExplorerResult(bytes.decodeToString())
        if (parsedResult is SddResult.Failure) return parsedResult
        val parsed = (parsedResult as SddResult.Success).value
        if (parsed.executionId != expectedExecutionId.value) {
            return failure(
                FailureCode.EXECUTION_ID_MISMATCH,
                "Expected execution '${expectedExecutionId.value}', received '${parsed.executionId}'",
            )
        }

        val hash = sha256(bytes)
        val resultFile = executionDirectory.resolve("result.json")
        val existingReceipt = readReceipt(executionDirectory, expectedExecutionId, resultFile)
        if (existingReceipt is SddResult.Failure) return existingReceipt
        var receipt = (existingReceipt as SddResult.Success).value
        if (receipt == null) {
            val candidate = SubmissionReceipt(
                expectedExecutionId,
                hash,
                resultFile,
                parsed.status,
                parsed.userIntentGapCount,
                clock.instant(),
            )
            try {
                writeReceiptCreateNew(executionDirectory, candidate)
                receipt = candidate
            } catch (_: FileAlreadyExistsException) {
                val recoveredReceipt = readReceipt(executionDirectory, expectedExecutionId, resultFile)
                if (recoveredReceipt is SddResult.Failure) return recoveredReceipt
                receipt = (recoveredReceipt as SddResult.Success).value
                    ?: return failure(FailureCode.IO_FAILURE, "Submission receipt disappeared during creation")
            } catch (error: Exception) {
                return failure(FailureCode.IO_FAILURE, "Could not write submission receipt: ${error.message}")
            }
        }

        if (receipt.resultHash != hash) {
            return failure(FailureCode.EXECUTION_ALREADY_COMPLETED, "Execution already has different content")
        }
        if (receipt.status != parsed.status || receipt.userIntentGapCount != parsed.userIntentGapCount) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt does not match its result")
        }
        val persistedResult = writeOrVerifyResult(resultFile, bytes)
        if (persistedResult is SddResult.Failure) return persistedResult
        return SddResult.Success(receipt)
    }

    private data class ParsedProjectExplorerResult(
        val executionId: String,
        val status: RoleResultStatus,
        val userIntentGapCount: Int,
    )

    private fun parseProjectExplorerResult(content: String): SddResult<ParsedProjectExplorerResult> = try {
        val result = Json.parseToJsonElement(content).jsonObject
        val executionId = result.getValue("executionId").jsonPrimitive.content
        val status = RoleResultStatus.entries.singleOrNull { it.name == result.getValue("status").jsonPrimitive.content }
            ?: error("unsupported status '${result.getValue("status").jsonPrimitive.content}'")
        result.getValue("project").jsonObject
        REQUIRED_ARRAYS.forEach { result.getValue(it).jsonArray }
        SddResult.Success(
            ParsedProjectExplorerResult(executionId, status, result.getValue("userIntentGaps").jsonArray.size),
        )
    } catch (error: Exception) {
        failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: ${error.message}")
    }

    private fun readReceipt(
        executionDirectory: Path,
        expectedExecutionId: ExecutionId,
        resultFile: Path,
    ): SddResult<SubmissionReceipt?> {
        val receiptFile = executionDirectory.resolve("submission.json")
        if (!Files.exists(receiptFile, NOFOLLOW_LINKS)) return SddResult.Success(null)
        return try {
            if (!receiptFile.toRealPath().startsWith(executionDirectory.toRealPath())) {
                return failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt escapes its execution directory")
            }
            val stored = try {
                Json.decodeFromString<SubmissionReceiptJson>(Files.readString(receiptFile))
            } catch (error: java.io.IOException) {
                return failure(FailureCode.IO_FAILURE, "Could not read submission receipt: ${error.message}")
            }
            val status = RoleResultStatus.entries.singleOrNull { it.name == stored.status }
                ?: error("unsupported status '${stored.status}'")
            require(stored.executionId == expectedExecutionId.value) { "receipt execution ID does not match directory" }
            require(stored.userIntentGapCount >= 0) { "receipt user intent gap count is negative" }
            SddResult.Success(
                SubmissionReceipt(
                    expectedExecutionId,
                    stored.resultHash,
                    resultFile,
                    status,
                    stored.userIntentGapCount,
                    Instant.parse(stored.acceptedAt),
                ),
            )
        } catch (error: Exception) {
            failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt is invalid: ${error.message}")
        }
    }

    private fun writeReceiptCreateNew(executionDirectory: Path, receipt: SubmissionReceipt) {
        val serialized = Json.encodeToString(
            SubmissionReceiptJson(
                receipt.executionId.value,
                receipt.resultHash,
                receipt.status.name,
                receipt.userIntentGapCount,
                receipt.acceptedAt.toString(),
            ),
        ) + "\n"
        Files.newOutputStream(executionDirectory.resolve("submission.json"), CREATE_NEW, WRITE).use {
            it.write(serialized.encodeToByteArray())
        }
    }

    private fun writeOrVerifyResult(resultFile: Path, bytes: ByteArray): SddResult<Unit> {
        if (Files.exists(resultFile, NOFOLLOW_LINKS)) {
            return try {
                val existing = Files.readAllBytes(resultFile)
                if (existing.contentEquals(bytes)) SddResult.Success(Unit)
                else failure(FailureCode.EXECUTION_ALREADY_COMPLETED, "Execution already has different content")
            } catch (error: Exception) {
                failure(FailureCode.IO_FAILURE, "Could not verify submitted result: ${error.message}")
            }
        }
        return try {
            Files.newOutputStream(resultFile, CREATE_NEW, WRITE).use { it.write(bytes) }
            SddResult.Success(Unit)
        } catch (_: FileAlreadyExistsException) {
            writeOrVerifyResult(resultFile, bytes)
        } catch (error: Exception) {
            failure(FailureCode.IO_FAILURE, "Could not write submitted result: ${error.message}")
        }
    }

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

@Serializable
private data class SubmissionReceiptJson(
    val executionId: String,
    val resultHash: String,
    val status: String,
    val userIntentGapCount: Int,
    val acceptedAt: String,
)

private fun failure(code: FailureCode, message: String): SddResult.Failure =
    SddResult.Failure(SddFailure(code, message))

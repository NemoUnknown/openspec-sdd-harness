package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.RoleResultValidator
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction.REPORT
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

public data class SubmissionReceipt(
    val executionId: ExecutionId,
    val resultHash: String,
    val resultFile: Path,
    val status: RoleResultStatus,
    val attributes: Map<String, String>,
    val acceptedAt: Instant,
)

public class GenericSubmissionService(
    private val clock: Clock = Clock.systemUTC(),
) {
    public fun submit(root: Path, expectedExecutionId: ExecutionId, submittedFile: Path, validator: RoleResultValidator): SddResult<SubmissionReceipt> {
        val directoryResult = resolveExecutionDirectory(root, expectedExecutionId, createExecutionsRoot = false)
        if (directoryResult is SddResult.Failure) return directoryResult
        val executionDirectory = (directoryResult as SddResult.Success).value
        if (!Files.isDirectory(executionDirectory)) {
            return failure(FailureCode.EXECUTION_NOT_FOUND, "Execution '${expectedExecutionId.value}' was not found")
        }

        val bytes = try {
            if (Files.size(submittedFile) > MAX_RESULT_BYTES) {
                return failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: result exceeds 1048576 bytes")
            }
            Files.newInputStream(submittedFile).use { it.readNBytes(MAX_RESULT_BYTES + 1) }
        } catch (error: Exception) {
            return failure(FailureCode.IO_FAILURE, "Could not read submitted result: ${error.message}")
        }
        if (bytes.size > MAX_RESULT_BYTES) {
            return failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: result exceeds 1048576 bytes")
        }
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(REPORT)
                .onUnmappableCharacter(REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return failure(FailureCode.ROLE_OUTPUT_INVALID, "Role output is invalid: result is not valid UTF-8")
        }
        val parsedResult = validator.validate(bytes)
        if (parsedResult is SddResult.Failure) return parsedResult
        val parsed = (parsedResult as SddResult.Success).value
        if (parsed.executionId != expectedExecutionId) {
            return failure(
                FailureCode.EXECUTION_ID_MISMATCH,
                "Expected execution '${expectedExecutionId.value}', received '${parsed.executionId.value}'",
            )
        }
        val cleanup = cleanInterruptedTemporaryFiles(executionDirectory)
        if (cleanup is SddResult.Failure) return cleanup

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
                parsed.attributes.toSortedMap(),
                clock.instant(),
            )
            when (writeReceiptCreateNew(executionDirectory, candidate)) {
                is SddResult.Success -> receipt = candidate
                is SddResult.Failure -> {
                    val recoveredReceipt = readReceipt(executionDirectory, expectedExecutionId, resultFile)
                    if (recoveredReceipt is SddResult.Failure) return recoveredReceipt
                    receipt = (recoveredReceipt as SddResult.Success).value
                        ?: return failure(FailureCode.IO_FAILURE, "Submission receipt disappeared during creation")
                }
            }
        }

        if (receipt.resultHash != hash) {
            return failure(FailureCode.EXECUTION_ALREADY_COMPLETED, "Execution already has different content")
        }
        if (receipt.status != parsed.status || receipt.attributes != parsed.attributes) {
            return failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt does not match its result")
        }
        val persistedResult = writeOrVerifyResult(executionDirectory, resultFile, bytes)
        if (persistedResult is SddResult.Failure) return persistedResult
        return SddResult.Success(receipt)
    }

    private fun readReceipt(
        executionDirectory: Path,
        expectedExecutionId: ExecutionId,
        resultFile: Path,
    ): SddResult<SubmissionReceipt?> {
        val receiptFile = executionDirectory.resolve("submission.json")
        if (!Files.exists(receiptFile, NOFOLLOW_LINKS)) return SddResult.Success(null)
        val receiptContent = try {
            val realDirectory = executionDirectory.toRealPath()
            val realReceipt = receiptFile.toRealPath()
            if (!realReceipt.startsWith(realDirectory)) {
                return failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt escapes its execution directory")
            }
            Files.readString(receiptFile)
        } catch (error: java.io.IOException) {
            return failure(FailureCode.IO_FAILURE, "Could not read submission receipt: ${error.message}")
        }
        return try {
            val stored = Json.decodeFromString<SubmissionReceiptJson>(receiptContent)
            val status = RoleResultStatus.entries.singleOrNull { it.name == stored.status }
                ?: error("unsupported status '${stored.status}'")
            require(stored.executionId == expectedExecutionId.value) { "receipt execution ID does not match directory" }
            require(SHA256_REGEX.matches(stored.resultHash)) { "receipt result hash is invalid" }
            require(stored.userIntentGapCount == null || stored.userIntentGapCount >= 0) { "receipt user intent gap count is negative" }
            require(stored.userIntentGapCount == null || stored.attributes.isEmpty()) { "receipt mixes legacy and generic attributes" }
            SddResult.Success(
                SubmissionReceipt(
                    expectedExecutionId,
                    stored.resultHash,
                    resultFile,
                    status,
                    if (stored.userIntentGapCount != null) mapOf("userIntentGapCount" to stored.userIntentGapCount.toString()) else stored.attributes.toSortedMap(),
                    Instant.parse(stored.acceptedAt),
                ),
            )
        } catch (error: Exception) {
            failure(FailureCode.RUNTIME_DATA_INVALID, "Submission receipt is invalid: ${error.message}")
        }
    }

    private fun writeReceiptCreateNew(executionDirectory: Path, receipt: SubmissionReceipt): SddResult<Unit> =
        writeTemporaryAndInstall(
            executionDirectory.resolve("submission.json"),
            (Json.encodeToString(
                SubmissionReceiptJson(
                    receipt.executionId.value,
                    receipt.resultHash,
                    receipt.status.name,
                    acceptedAt = receipt.acceptedAt.toString(),
                    attributes = receipt.attributes.toSortedMap(),
                ),
            ) + "\n").encodeToByteArray(),
            ".submission-",
        )

    private fun writeOrVerifyResult(executionDirectory: Path, resultFile: Path, bytes: ByteArray): SddResult<Unit> {
        repeat(MAX_WINNER_VERIFICATION_ATTEMPTS) {
            val existing = verifyExistingResult(executionDirectory, resultFile, bytes)
            if (existing != null) return existing
            when (val installed = writeTemporaryAndInstall(resultFile, bytes, ".result-")) {
                is SddResult.Success -> return installed
                is SddResult.Failure -> {
                    val winner = verifyExistingResult(executionDirectory, resultFile, bytes)
                    if (winner != null) return winner
                }
            }
        }
        return failure(FailureCode.IO_FAILURE, "Could not determine submitted result winner")
    }

    private fun verifyExistingResult(executionDirectory: Path, resultFile: Path, bytes: ByteArray): SddResult<Unit>? {
        if (!Files.exists(resultFile, NOFOLLOW_LINKS)) return null
        return try {
            val realDirectory = executionDirectory.toRealPath()
            val realResult = resultFile.toRealPath()
            if (!realResult.startsWith(realDirectory)) {
                return failure(FailureCode.RUNTIME_DATA_INVALID, "Submitted result escapes its execution directory")
            }
            val existing = Files.readAllBytes(resultFile)
            if (existing.contentEquals(bytes)) SddResult.Success(Unit)
            else failure(FailureCode.EXECUTION_ALREADY_COMPLETED, "Execution already has different content")
        } catch (error: java.io.IOException) {
            failure(FailureCode.IO_FAILURE, "Could not verify submitted result: ${error.message}")
        }
    }

    private fun writeTemporaryAndInstall(target: Path, bytes: ByteArray, prefix: String): SddResult<Unit> {
        val temporary = try {
            Files.createTempFile(target.parent, prefix, ".tmp")
        } catch (error: java.io.IOException) {
            return failure(FailureCode.IO_FAILURE, "Could not create temporary runtime file: ${error.message}")
        }
        return try {
            Files.write(temporary, bytes)
            Files.createLink(target, temporary)
            SddResult.Success(Unit)
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            failure(FailureCode.RUNTIME_CONFLICT, "Runtime file already exists")
        } catch (error: java.io.IOException) {
            failure(FailureCode.IO_FAILURE, "Could not install runtime file: ${error.message}")
        } finally {
            try {
                Files.deleteIfExists(temporary)
            } catch (_: java.io.IOException) {
                // The next submission removes an interrupted temporary sibling before retrying.
            }
        }
    }

    private fun cleanInterruptedTemporaryFiles(executionDirectory: Path): SddResult<Unit> = try {
        Files.list(executionDirectory).use { entries ->
            entries.filter { entry ->
                val name = entry.fileName.toString()
                (name.startsWith(".submission-") || name.startsWith(".result-")) && name.endsWith(".tmp")
            }.forEach(Files::deleteIfExists)
        }
        SddResult.Success(Unit)
    } catch (error: java.io.IOException) {
        failure(FailureCode.IO_FAILURE, "Could not clean interrupted runtime files: ${error.message}")
    }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_RESULT_BYTES = 1_048_576
        const val MAX_WINNER_VERIFICATION_ATTEMPTS = 2
        val SHA256_REGEX = Regex("[0-9a-f]{64}")
    }
}

@Serializable
private data class SubmissionReceiptJson(
    val executionId: String,
    val resultHash: String,
    val status: String,
    val acceptedAt: String,
    val attributes: Map<String, String> = emptyMap(),
    val userIntentGapCount: Int? = null,
)

private fun failure(code: FailureCode, message: String): SddResult.Failure =
    SddResult.Failure(SddFailure(code, message))

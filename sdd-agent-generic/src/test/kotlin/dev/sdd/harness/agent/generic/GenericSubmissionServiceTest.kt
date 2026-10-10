package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GenericSubmissionServiceTest {
    @Test
    fun `bounds result size before allocating submitted bytes`() {
        val root = executionRoot()
        val submitted = root.resolve("oversized.json")
        Files.newByteChannel(submitted, java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use {
            it.position(Int.MAX_VALUE.toLong() + 1)
            it.write(java.nio.ByteBuffer.wrap(byteArrayOf(0)))
        }
        try {
            val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)
            assertEquals(FailureCode.ROLE_OUTPUT_INVALID, (result as SddResult.Failure).failure.code)
            assertFalse(Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/submission.json")))
            assertFalse(Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/result.json")))
        } finally {
            Files.deleteIfExists(submitted)
        }
    }

    @Test
    fun `persists arbitrary caller validated results and sorted scalar attributes idempotently`() {
        val root = executionRoot()
        val submitted = root.resolve("arbitrary.json").also { it.writeText("{\"answer\":42}") }
        val validator = dev.sdd.harness.agent.RoleResultValidator {
            SddResult.Success(dev.sdd.harness.agent.ValidatedRoleResult(
                ExecutionId("exec-0001"), RoleResultStatus.COMPLETED,
                linkedMapOf("z" to "last", "a" to "first"),
            ))
        }
        val service = GenericSubmissionService()
        val first = service.submit(root, ExecutionId("exec-0001"), submitted, validator)
        val second = service.submit(root, ExecutionId("exec-0001"), submitted, validator)
        assertEquals(first, second)
        val receipt = (first as SddResult.Success).value
        assertEquals(mapOf("a" to "first", "z" to "last"), receipt.attributes)
        assertEquals("{\"answer\":42}", receipt.resultFile.readText())
        val saved = root.resolve(".sdd/runtime/executions/exec-0001/submission.json").readText()
        assertEquals(true, saved.indexOf("\"a\"") < saved.indexOf("\"z\""))
    }

    @Test
    fun `accepts and stores a valid project explorer result`() {
        val root = executionRoot()
        val resultFile = root.resolve("result-input.json").also { it.writeText(validResult) }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), resultFile)

        val receipt = (result as SddResult.Success).value
        assertEquals("7f14d8aa01afc3ee7305adf22554620e16114d20bee6fb64b74e8e2940cfbcee", receipt.resultHash)
        assertEquals(validResult, receipt.resultFile.readText())
        assertEquals(validResult, root.resolve(".sdd/runtime/executions/exec-0001/result.json").readText())
    }

    @Test
    fun `preserves status gap count and fixed accepted time for every standard status`() {
        val acceptedAt = Instant.parse("2026-08-28T12:00:00Z")
        RoleResultStatus.entries.forEach { status ->
            val root = executionRoot()
            val submitted = root.resolve("$status.json").also { it.writeText(result(status, gapCount = 2)) }

            val receipt = (GenericSubmissionService(Clock.fixed(acceptedAt, ZoneOffset.UTC))
                .submit(root, ExecutionId("exec-0001"), submitted) as SddResult.Success).value

            assertEquals(status, receipt.status)
            assertEquals("2", receipt.attributes["userIntentGapCount"])
            assertEquals(acceptedAt, receipt.acceptedAt)
        }
    }

    @Test
    fun `rejects a result for a different execution`() {
        val root = executionRoot()
        val resultFile = root.resolve("mismatch.json").also {
            it.writeText(validResult.replace("exec-0001", "exec-0002"))
        }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), resultFile)

        assertEquals(
            FailureCode.EXECUTION_ID_MISMATCH,
            (result as SddResult.Failure).failure.code,
        )
    }

    @Test
    fun `identical resubmission is idempotent and conflicting content is rejected`() {
        val root = executionRoot()
        val firstFile = root.resolve("first.json").also { it.writeText(validResult) }
        val secondFile = root.resolve("second.json").also { it.writeText(validResult) }
        val conflictingFile = root.resolve("conflicting.json").also {
            it.writeText(validResult.replace("COMPLETED", "BLOCKED"))
        }
        val service = GenericSubmissionService(Clock.fixed(Instant.parse("2026-08-28T12:01:00Z"), ZoneOffset.UTC))

        val first = service.submit(root, ExecutionId("exec-0001"), firstFile)
        val second = service.submit(root, ExecutionId("exec-0001"), secondFile)
        val conflicting = service.submit(root, ExecutionId("exec-0001"), conflictingFile)

        assertEquals(first, second)
        assertEquals(
            FailureCode.EXECUTION_ALREADY_COMPLETED,
            (conflicting as SddResult.Failure).failure.code,
        )
        assertEquals(validResult, root.resolve(".sdd/runtime/executions/exec-0001/result.json").readText())
    }

    @Test
    fun `recovers a missing result from a matching prewritten receipt without changing its acceptance time`() {
        val root = executionRoot()
        val submitted = root.resolve("result-input.json").also { it.writeText(validResult) }
        val receiptTime = Instant.parse("2026-08-28T12:02:00Z")
        root.resolve(".sdd/runtime/executions/exec-0001/submission.json").writeText(
            receiptJson("7f14d8aa01afc3ee7305adf22554620e16114d20bee6fb64b74e8e2940cfbcee", receiptTime),
        )

        val result = GenericSubmissionService(Clock.fixed(Instant.parse("2026-08-28T12:03:00Z"), ZoneOffset.UTC))
            .submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(
            SubmissionReceipt(
                ExecutionId("exec-0001"),
                "7f14d8aa01afc3ee7305adf22554620e16114d20bee6fb64b74e8e2940cfbcee",
                root.resolve(".sdd/runtime/executions/exec-0001/result.json"),
                RoleResultStatus.COMPLETED,
                mapOf("userIntentGapCount" to "0"),
                receiptTime,
            ),
            (result as SddResult.Success).value,
        )
        assertEquals(validResult, root.resolve(".sdd/runtime/executions/exec-0001/result.json").readText())
    }

    @Test
    fun `rejects different bytes recorded by a receipt without writing a result`() {
        val root = executionRoot()
        val submitted = root.resolve("different.json").also { it.writeText(result(RoleResultStatus.BLOCKED, gapCount = 0)) }
        root.resolve(".sdd/runtime/executions/exec-0001/submission.json").writeText(
            receiptJson("7f14d8aa01afc3ee7305adf22554620e16114d20bee6fb64b74e8e2940cfbcee", Instant.parse("2026-08-28T12:02:00Z")),
        )

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(FailureCode.EXECUTION_ALREADY_COMPLETED, (result as SddResult.Failure).failure.code)
        assertEquals(false, Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/result.json")))
    }

    @Test
    fun `propagates caller validation failure without persisting the result`() {
        val root = executionRoot()
        val invalid = root.resolve("invalid-status.json").also {
            it.writeText(validResult.replace("COMPLETED", "DONE"))
        }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), invalid)

        assertEquals(FailureCode.ROLE_OUTPUT_INVALID, (result as SddResult.Failure).failure.code)
        assertFalse(Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/submission.json")))
        assertFalse(Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/result.json")))
    }

    @Test
    fun `rejects an invalid execution id before resolving an execution directory`() {
        val parent = createTempDirectory("sdd-generic-submit-invalid-root")
        val root = parent.resolve("missing-repository")
        val submitted = parent.resolve("missing-result.json")

        val result = GenericSubmissionService().submit(root, ExecutionId("../../outside"), submitted)

        assertEquals(FailureCode.INVALID_IDENTIFIER, (result as SddResult.Failure).failure.code)
        assertFalse(Files.exists(root))
        assertFalse(Files.exists(submitted))
    }

    @Test
    fun `classifies an unreadable submitted result as an io failure`() {
        val root = executionRoot()

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), root.resolve("missing.json"))

        assertEquals(FailureCode.IO_FAILURE, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `recovers interrupted receipt and result temporary files before accepting a retry`() {
        val root = executionRoot()
        val submitted = root.resolve("result-input.json").also { it.writeText(validResult) }
        val execution = root.resolve(".sdd/runtime/executions/exec-0001")
        val receiptTemporary = execution.resolve(".submission-interrupted.tmp").also { it.writeText("{\"executionId\"") }
        val resultTemporary = execution.resolve(".result-interrupted.tmp").also { it.writeText("{\"executionId\"") }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(validResult, ((result as SddResult.Success).value.resultFile).readText())
        assertEquals(false, Files.exists(receiptTemporary))
        assertEquals(false, Files.exists(resultTemporary))
    }

    @Test
    fun `does not read an external result symlink when verifying a matching receipt`() {
        val root = executionRoot()
        val submitted = root.resolve("result-input.json").also { it.writeText(validResult) }
        val execution = root.resolve(".sdd/runtime/executions/exec-0001")
        execution.resolve("submission.json").writeText(
            receiptJson("7f14d8aa01afc3ee7305adf22554620e16114d20bee6fb64b74e8e2940cfbcee", Instant.parse("2026-08-28T12:02:00Z")),
        )
        val outside = createTempDirectory("sdd-generic-result-outside").resolve("result.json").also { it.writeText(validResult) }
        Files.createSymbolicLink(execution.resolve("result.json"), outside)

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(FailureCode.RUNTIME_DATA_INVALID, (result as SddResult.Failure).failure.code)
        assertEquals(validResult, outside.readText())
    }

    @Test
    fun `classifies a broken receipt symlink as an io failure`() {
        val root = executionRoot()
        val submitted = root.resolve("result-input.json").also { it.writeText(validResult) }
        val receipt = root.resolve(".sdd/runtime/executions/exec-0001/submission.json")
        Files.createSymbolicLink(receipt, Path.of("/definitely-missing-sdd-receipt.json"))

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(FailureCode.IO_FAILURE, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `rejects a receipt with a malformed result hash as runtime data`() {
        val root = executionRoot()
        val submitted = root.resolve("result-input.json").also { it.writeText(validResult) }
        root.resolve(".sdd/runtime/executions/exec-0001/submission.json").writeText(
            receiptJson("not-a-sha256-hash", Instant.parse("2026-08-28T12:02:00Z")),
        )

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(FailureCode.RUNTIME_DATA_INVALID, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `rejects invalid utf8 result bytes without persisting a receipt or result`() {
        val root = executionRoot()
        val bytes = validResult.toByteArray().also { content ->
            val replacement = "GRADLE".toByteArray()
            val index = content.indices.first { start -> content.copyOfRange(start, start + replacement.size).contentEquals(replacement) }
            content[index + 2] = 0xff.toByte()
        }
        val submitted = root.resolve("invalid-utf8.json").also { Files.write(it, bytes) }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), submitted)

        assertEquals(FailureCode.ROLE_OUTPUT_INVALID, (result as SddResult.Failure).failure.code)
        assertEquals(false, Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/submission.json")))
        assertEquals(false, Files.exists(root.resolve(".sdd/runtime/executions/exec-0001/result.json")))
    }

    private fun executionRoot() = createTempDirectory("sdd-submit").also {
        it.resolve(".sdd/runtime/executions/exec-0001").createDirectories()
    }

    private fun GenericSubmissionService.submit(root: Path, id: ExecutionId, file: Path): SddResult<SubmissionReceipt> =
        submit(root, id, file, dev.sdd.harness.agent.RoleResultValidator { bytes ->
            try {
                val value = kotlinx.serialization.json.Json.parseToJsonElement(bytes.decodeToString())
                    as kotlinx.serialization.json.JsonObject
                val status = RoleResultStatus.valueOf((value.getValue("status") as kotlinx.serialization.json.JsonPrimitive).content)
                SddResult.Success(dev.sdd.harness.agent.ValidatedRoleResult(
                    ExecutionId((value.getValue("executionId") as kotlinx.serialization.json.JsonPrimitive).content),
                    status, mapOf("userIntentGapCount" to (value.getValue("userIntentGaps") as kotlinx.serialization.json.JsonArray).size.toString()),
                ))
            } catch (_: Exception) {
                SddResult.Failure(dev.sdd.harness.core.error.SddFailure(FailureCode.ROLE_OUTPUT_INVALID, "Invalid fixture result"))
            }
        })

    private val validResult = """{"executionId":"exec-0001","status":"COMPLETED","project":{"buildSystem":"GRADLE","javaVersion":"21","springBootVersion":"3.5.1"},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}"""

    private fun result(status: RoleResultStatus, gapCount: Int): String =
        """{"executionId":"exec-0001","status":"${status.name}","project":{"buildSystem":"GRADLE"},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[${List(gapCount) { "\"gap\"" }.joinToString(",")}]}"""

    private fun receiptJson(hash: String, acceptedAt: Instant): String =
        """{"executionId":"exec-0001","resultHash":"$hash","status":"COMPLETED","userIntentGapCount":0,"acceptedAt":"$acceptedAt"}"""
}

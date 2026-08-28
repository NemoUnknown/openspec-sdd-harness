package dev.sdd.harness.agent.generic

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class GenericSubmissionServiceTest {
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
        val service = GenericSubmissionService()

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
    fun `rejects an unsupported role result status`() {
        val root = executionRoot()
        val invalid = root.resolve("invalid-status.json").also {
            it.writeText(validResult.replace("COMPLETED", "DONE"))
        }

        val result = GenericSubmissionService().submit(root, ExecutionId("exec-0001"), invalid)

        assertEquals(FailureCode.ROLE_OUTPUT_INVALID, (result as SddResult.Failure).failure.code)
    }

    private fun executionRoot() = createTempDirectory("sdd-submit").also {
        it.resolve(".sdd/runtime/executions/exec-0001").createDirectories()
    }

    private val validResult = """{"executionId":"exec-0001","status":"COMPLETED","project":{"buildSystem":"GRADLE","javaVersion":"21","springBootVersion":"3.5.1"},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}"""
}

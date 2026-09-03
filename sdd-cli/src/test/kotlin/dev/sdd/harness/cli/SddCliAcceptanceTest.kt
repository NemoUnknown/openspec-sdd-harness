package dev.sdd.harness.cli

import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SddCliAcceptanceTest {
    @Test
    fun `submit rejects blank execution identifiers before runtime access or writes`() {
        listOf("", "   ").forEach { executionId ->
            val fixture = CliTestFixture.create()
            val runtime = fixture.root.resolve(".sdd/runtime")

            val result = fixture.run("submit", executionId, "missing-result.json")

            assertEquals(1, result.exitCode, "executionId='$executionId'")
            assertEquals("", result.output, "executionId='$executionId'")
            assertTrue(
                result.error.startsWith("INVALID_IDENTIFIER:"),
                "executionId='$executionId' error=${result.error}",
            )
            assertFalse(runtime.exists(), "executionId='$executionId'")
        }
    }

    @Test
    fun `status requires exactly one change argument`() {
        val fixture = CliTestFixture.create()
        val usage = "Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>\n"

        listOf(
            fixture.run("status"),
            fixture.run("status", fixture.changeId.value, "extra"),
        ).forEach { result ->
            assertEquals(2, result.exitCode)
            assertEquals("", result.output)
            assertEquals(usage, result.error)
        }
    }

    @Test
    fun `malformed legacy commands retain the generic usage contract`() {
        val fixture = CliTestFixture.create()
        val usage = "Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>\n"

        listOf(
            fixture.run("next"),
            fixture.run("submit", "exec-0001"),
            fixture.run("status", fixture.changeId.value, "extra"),
            fixture.run("unknown"),
        ).forEach { result ->
            assertEquals(2, result.exitCode)
            assertEquals("", result.output)
            assertEquals(usage, result.error)
        }
    }

    @Test
    fun `next creates a generic project explorer execution`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("next", "sample-change")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Execution exec-0001 ready"))
        assertTrue(result.output.contains("Role: project-explorer"))
        assertTrue(fixture.root.resolve(".sdd/runtime/executions/exec-0001/manifest.json").exists())
        assertTrue(fixture.root.resolve(".sdd/runtime/executions/exec-0001/context/proposal.md").exists())
    }

    @Test
    fun `submit accepts a matching structured result`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val submitted = fixture.root.resolve(".sdd/runtime/executions/exec-0001/submitted.json")
        submitted.writeText(
            """{"executionId":"exec-0001","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""",
        )

        val result = fixture.run("submit", "exec-0001", fixture.root.relativize(submitted).toString())

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.startsWith("Accepted exec-0001:"))
        assertTrue(result.output.contains("Gate project-context-valid: SATISFIED"))
    }

}

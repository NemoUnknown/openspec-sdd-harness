package dev.sdd.harness.cli

import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SddCliAcceptanceTest {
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
        fixture.root.resolve(".sdd/runtime/executions/exec-0001").createDirectories()
        fixture.root.resolve("result.json").writeText(
            """{"executionId":"exec-0001","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""",
        )

        val result = fixture.run("submit", "exec-0001", "result.json")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.startsWith("Accepted exec-0001:"))
    }

}

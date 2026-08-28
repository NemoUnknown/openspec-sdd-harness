package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.testkit.FixtureProject
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SddCliAcceptanceTest {
    @Test
    fun `next creates a generic project explorer execution`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve("openspec/changes/sample-change").createDirectories()
            .resolve("proposal.md").writeText("# Proposal\n\nExplore the project.\n")
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()

        val exit = testCli().run(listOf("next", "sample-change"), fixture.root, PrintStream(out), PrintStream(err))

        assertEquals(0, exit)
        assertEquals("", err.toString())
        assertTrue(out.toString().contains("Execution exec-0001 ready"))
        assertTrue(out.toString().contains("Role: project-explorer"))
        assertTrue(fixture.root.resolve(".sdd/runtime/executions/exec-0001/manifest.json").exists())
        assertTrue(fixture.root.resolve(".sdd/runtime/executions/exec-0001/context/proposal.md").exists())
    }

    @Test
    fun `submit accepts a matching structured result`() {
        val fixture = FixtureProject.gitRepository()
        fixture.root.resolve(".sdd/runtime/executions/exec-0001").createDirectories()
        fixture.root.resolve("result.json").writeText(
            """{"executionId":"exec-0001","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""",
        )
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()

        val exit = testCli().run(listOf("submit", "exec-0001", "result.json"), fixture.root, PrintStream(out), PrintStream(err))

        assertEquals(0, exit)
        assertEquals("", err.toString())
        assertTrue(out.toString().startsWith("Accepted exec-0001:"))
    }

    private fun testCli(): SddCli = SddCli(
        NextCommand(
            FileOpenSpecChangeSource(),
            ProcessGitRevisionSource(),
            GenericExecutionExporter(),
            ExecutionIdSource { ExecutionId("exec-0001") },
            Clock.fixed(Instant.parse("2026-08-28T10:15:30Z"), ZoneOffset.UTC),
        ),
        SubmitCommand(GenericSubmissionService()),
    )
}

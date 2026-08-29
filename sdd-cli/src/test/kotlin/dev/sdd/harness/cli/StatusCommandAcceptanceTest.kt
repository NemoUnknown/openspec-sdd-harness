package dev.sdd.harness.cli

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.core.error.FailureCode
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatusCommandAcceptanceTest {
    @Test
    fun `valid change without state reports initial ready action without creating runtime`() {
        val fixture = CliTestFixture.create()
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertEquals(
            """
            Change: sample-change
            Workflow: feature
            Workflow version: 1
            Stage: project-exploration
            Active execution: none
            Last execution: none
            Gate: not evaluated
            Reasons: none
            Next: project-explorer

            """.trimIndent(),
            result.output,
        )
        assertEquals(before, after)
        assertFalse(fixture.root.resolve(".sdd/runtime").exists())
    }

    @Test
    fun `status after next reports the active execution without changing runtime`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Active execution: exec-0001\n"), result.output)
        assertTrue(result.output.contains("Last execution: exec-0001\n"), result.output)
        assertTrue(result.output.contains("Gate: not evaluated\n"), result.output)
        assertTrue(result.output.endsWith("Next: project-explorer\n"), result.output)
        assertEquals(before, after)
    }

    @Test
    fun `status after blocked submit reports every reason and makes the role ready again without changing runtime`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("dirty version one\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve("tracked.txt").writeText("dirty version two\n")
        fixture.proposal.writeText("# Changed proposal\n")
        mutateManifest(fixture) { content ->
            content
                .replace("\"workflowVersion\": \"1\"", "\"workflowVersion\": \"2\"")
                .replace("\"schemaId\": \"project-context-v1\"", "\"schemaId\": \"another-schema\"")
        }
        val submitted = writeResult(fixture, RoleResultStatus.BLOCKED, listOf("Need a decision"))
        assertEquals(
            0,
            fixture.run("submit", "exec-0001", fixture.root.relativize(submitted).toString()).exitCode,
        )
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Active execution: none\n"), result.output)
        assertTrue(result.output.contains("Last execution: exec-0001\n"), result.output)
        assertTrue(result.output.contains("Gate: project-context-valid BLOCKED\n"), result.output)
        assertTrue(
            result.output.contains(
                "Reasons: ROLE_NOT_COMPLETED, STALE_REPOSITORY, STALE_OPENSPEC, WORKFLOW_VERSION_MISMATCH, OUTPUT_SCHEMA_MISMATCH, UNRESOLVED_USER_INTENT\n",
            ),
            result.output,
        )
        assertTrue(result.output.endsWith("Next: project-explorer\n"), result.output)
        assertEquals(before, after)
    }

    @Test
    fun `status after satisfied submit reports the gate and completion without changing runtime`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val submitted = writeResult(fixture, RoleResultStatus.COMPLETED, emptyList())
        assertEquals(
            0,
            fixture.run("submit", "exec-0001", fixture.root.relativize(submitted).toString()).exitCode,
        )
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Active execution: none\n"), result.output)
        assertTrue(result.output.contains("Last execution: exec-0001\n"), result.output)
        assertTrue(result.output.contains("Gate: project-context-valid SATISFIED\n"), result.output)
        assertTrue(result.output.contains("Reasons: none\n"), result.output)
        assertTrue(result.output.endsWith("Next: complete\n"), result.output)
        assertEquals(before, after)
    }

    @Test
    fun `unsafe change identifier is rejected before runtime access`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("status", "../../outside")

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.INVALID_IDENTIFIER}:"), result.error)
        assertFalse(fixture.root.resolve(".sdd").exists())
    }

    @Test
    fun `missing OpenSpec change is a domain failure without runtime creation`() {
        val fixture = CliTestFixture.create()
        fixture.proposal.deleteExisting()
        fixture.proposal.parent.deleteExisting()

        val result = fixture.run("status", fixture.changeId.value)

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.CHANGE_NOT_FOUND}:"), result.error)
        assertFalse(fixture.root.resolve(".sdd").exists())
    }

    private fun snapshotRuntime(root: Path): RuntimeSnapshot {
        val runtime = root.resolve(".sdd/runtime")
        if (!runtime.exists()) return RuntimeSnapshot(emptyMap())
        val files = Files.walk(runtime).use { paths ->
            paths
                .filter { Files.isRegularFile(it) }
                .sorted()
                .iterator()
                .asSequence()
                .associate { path: Path ->
                    runtime.relativize(path).toString() to Files.readAllBytes(path).toList()
                }
        }
        return RuntimeSnapshot(files)
    }

    private fun mutateManifest(fixture: CliTestFixture, mutation: (String) -> String) {
        val path = fixture.root.resolve(".sdd/runtime/executions/exec-0001/manifest.json")
        val original = path.readText()
        val changed = mutation(original)
        assertFalse(original == changed)
        path.writeText(changed)
    }

    private fun writeResult(
        fixture: CliTestFixture,
        status: RoleResultStatus,
        gaps: List<String>,
    ): Path {
        val gapJson = gaps.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val content = """{"executionId":"exec-0001","status":"${status.name}","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":$gapJson}"""
        return fixture.root.resolve(".sdd/runtime/executions/exec-0001/submitted.json")
            .also { it.writeText(content) }
    }

    private data class RuntimeSnapshot(val files: Map<String, List<Byte>>)
}

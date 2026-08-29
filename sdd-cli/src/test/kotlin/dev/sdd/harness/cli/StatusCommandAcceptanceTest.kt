package dev.sdd.harness.cli

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.core.error.FailureCode
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.createDirectories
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
    fun `status reports the final stored attempt after a real supersession without changing runtime`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.proposal.writeText("# Proposal\n\nChanged input.\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Active execution: exec-0002\n"), result.output)
        assertTrue(result.output.contains("Last execution: exec-0002\n"), result.output)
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
    fun `empty change identifier is rejected before runtime access`() {
        assertInvalidRawChange("")
    }

    @Test
    fun `whitespace change identifier is rejected before runtime access`() {
        assertInvalidRawChange(" \t")
    }

    @Test
    fun `status does not acquire or touch the mutating change lock`() {
        val fixture = CliTestFixture.create()
        val runtime = fixture.root.resolve(".sdd/runtime").also { it.createDirectories() }
        runtime.resolve("locks").writeText("not a lock directory\n")
        val before = snapshotRuntime(fixture.root)

        val result = fixture.run("status", fixture.changeId.value)

        val after = snapshotRuntime(fixture.root)
        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.endsWith("Next: project-explorer\n"), result.output)
        assertEquals(before, after)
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
        val entries = Files.walk(runtime).use { paths ->
            paths
                .sorted()
                .iterator()
                .asSequence()
                .associate { path: Path ->
                    val relative = runtime.relativize(path).toString().ifEmpty { "." }
                    relative to snapshotEntry(path)
                }
        }
        return RuntimeSnapshot(entries)
    }

    private fun snapshotEntry(path: Path): RuntimeEntry = when {
        Files.isSymbolicLink(path) -> RuntimeEntry(
            kind = RuntimeEntryKind.SYMBOLIC_LINK,
            symlinkTarget = Files.readSymbolicLink(path).toString(),
        )
        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) -> RuntimeEntry(
            kind = RuntimeEntryKind.REGULAR_FILE,
            bytes = Files.readAllBytes(path).toList(),
        )
        Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) -> RuntimeEntry(RuntimeEntryKind.DIRECTORY)
        else -> RuntimeEntry(RuntimeEntryKind.OTHER)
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

    private fun assertInvalidRawChange(change: String) {
        val fixture = CliTestFixture.create()

        val result = fixture.run("status", change)

        assertEquals(1, result.exitCode)
        assertEquals("", result.output)
        assertTrue(result.error.startsWith("${FailureCode.INVALID_IDENTIFIER}:"), result.error)
        assertFalse(fixture.root.resolve(".sdd").exists())
    }

    private data class RuntimeSnapshot(val entries: Map<String, RuntimeEntry>)

    private data class RuntimeEntry(
        val kind: RuntimeEntryKind,
        val bytes: List<Byte>? = null,
        val symlinkTarget: String? = null,
    )

    private enum class RuntimeEntryKind {
        DIRECTORY,
        REGULAR_FILE,
        SYMBOLIC_LINK,
        OTHER,
    }
}

package dev.sdd.harness.cli

import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class StartCommandAcceptanceTest {
    @Test
    fun `start resolves a relative OpenSpec change root within the repository`() {
        val fixture = startFixture()
        fixture.openSpec.returnedRoot = { _, id -> Path.of("openspec/changes/${id.value}") }

        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")

        assertEquals(0, result.exitCode, result.error)
        assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").exists())
    }

    @Test
    fun `start rejects an escaping OpenSpec change root`() {
        val fixture = startFixture()
        fixture.openSpec.returnedRoot = { _, _ -> Path.of("../other-change") }

        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")

        assertEquals(1, result.exitCode)
        assertTrue(result.error.contains(FailureCode.OPENSPEC_OUTPUT_INVALID.name))
        assertFalse(fixture.root.resolve("openspec/changes/add-cache").exists())
    }

    @Test
    fun `start creates OpenSpec metadata durable intake and initial authoring state`() {
        val fixture = startFixture()
        val goal = fixture.root.resolve("goal.md").also { it.writeText("Add cache invalidation.\n") }

        val result = fixture.run("start", "add-cache", "--goal-file", goal.toString())

        assertEquals(0, result.exitCode)
        assertEquals("Add cache invalidation.\n", fixture.root.resolve(".sdd/changes/add-cache/intake.md").readText())
        assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").exists())
        val state = assertIs<SddResult.Success<*>>(FileAuthoringStore().load(fixture.root, ChangeId("add-cache")))
        assertTrue(state.value != null)
    }

    @Test
    fun `stdin and an explicit schema are accepted`() {
        val fixture = startFixture()
        fixture.openSpec.schemaNames += "custom"
        fixture.root.resolve(".sdd").toFile().mkdirs()
        fixture.root.resolve(".sdd/authoring.json").writeText(
            """{"formatVersion":1,"schemas":{"custom":{"proposal":"proposal","requirements":["specs"],"design":["design"],"tasks":"tasks"}}}""",
        )

        val result = fixture.runWithInput("A goal\n", "start", "add-cache", "--goal-stdin", "--schema", "custom")

        assertEquals(0, result.exitCode)
        assertEquals("A goal\n", fixture.root.resolve(".sdd/changes/add-cache/intake.md").readText())
        assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").readText().contains("custom"))
    }

    @Test
    fun `invalid arguments fail before OpenSpec creation`() {
        val fixture = startFixture()
        val missing = fixture.run("start", "add-cache")
        assertEquals(2, missing.exitCode)
        val invalid = fixture.run("start", "../escape", "--goal-stdin")
        assertEquals(2, invalid.exitCode)
        assertFalse(fixture.root.resolve("openspec/changes/add-cache").exists())
        assertEquals(0, fixture.openSpec.createCalls)
    }

    @Test
    fun `incompatible OpenSpec fails before canonical creation`() {
        val fixture = startFixture()
        fixture.openSpec.compatible = false
        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, result.exitCode)
        assertTrue(result.error.contains(FailureCode.OPENSPEC_CLI_INCOMPATIBLE.name))
        assertEquals(0, fixture.openSpec.createCalls)
    }

    @Test
    fun `identical retry succeeds and different goal conflicts`() {
        val fixture = startFixture()
        assertEquals(0, fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin").exitCode)
        assertEquals(0, fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin").exitCode)
        val conflict = fixture.runWithInput("Different", "start", "add-cache", "--goal-stdin")
        assertEquals(1, conflict.exitCode)
        assertTrue(conflict.error.contains(FailureCode.AUTHORING_START_CONFLICT.name))
        val otherSchema = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin", "--schema", "custom")
        assertEquals(1, otherSchema.exitCode)
        assertTrue(otherSchema.error.contains(FailureCode.AUTHORING_START_CONFLICT.name))
    }

    @Test
    fun `unowned existing OpenSpec change is not adopted`() {
        val fixture = startFixture()
        val change = fixture.root.resolve("openspec/changes/add-cache")
        Files.createDirectories(change)
        change.resolve(".openspec.yaml").writeText("schema: spec-driven\n")
        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, result.exitCode)
        assertTrue(result.error.contains(FailureCode.AUTHORING_CHANGE_ALREADY_EXISTS.name))
    }

    @Test
    fun `invalid mapping is rejected before canonical change creation`() {
        val fixture = startFixture()
        Files.createDirectories(fixture.root.resolve(".sdd"))
        fixture.root.resolve(".sdd/authoring.json").writeText("not json")
        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, result.exitCode)
        assertTrue(result.error.contains(FailureCode.SCHEMA_MAPPING_INVALID.name))
        assertFalse(fixture.root.resolve("openspec/changes/add-cache").exists())
    }

    @Test
    fun `missing CLI and invalid goal input leave canonical tree untouched`() {
        val fixture = startFixture()
        fixture.openSpec.available = false
        val missingCli = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, missingCli.exitCode)
        assertTrue(missingCli.error.contains(FailureCode.OPENSPEC_CLI_NOT_FOUND.name))
        fixture.openSpec.available = true
        val empty = fixture.runWithInput(" \n", "start", "add-cache", "--goal-stdin")
        assertEquals(2, empty.exitCode)
        val oversized = fixture.runWithInput("x".repeat(1024 * 1024 + 1), "start", "add-cache", "--goal-stdin")
        assertEquals(2, oversized.exitCode)
        val both = fixture.run("start", "add-cache", "--goal-stdin", "--goal-file", "goal.md")
        assertEquals(2, both.exitCode)
        assertEquals(2, fixture.run("start", "add-cache", "--goal-file", "missing.md").exitCode)
        val oversizedFile = fixture.root.resolve("oversized.md")
        oversizedFile.writeText("x".repeat(1024 * 1024 + 1))
        assertEquals(2, fixture.run("start", "add-cache", "--goal-file", oversizedFile.toString()).exitCode)
        assertFalse(fixture.root.resolve("openspec/changes/add-cache").exists())
    }

    @Test
    fun `retry recovers after interruption immediately after canonical creation`() {
        val fixture = startFixture()
        fixture.openSpec.interruptAfterCanonicalCreate = true
        assertFailsWith<IllegalStateException> {
            fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        }
        assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").exists())
        val recovered = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(0, recovered.exitCode)
        assertTrue(recovered.output.contains("recovered"))
        assertEquals("A goal", fixture.root.resolve(".sdd/changes/add-cache/intake.md").readText())
    }

    @Test
    fun `retry never adopts a scaffold modified after interruption`() {
        val fixture = startFixture()
        fixture.openSpec.interruptAfterCanonicalCreate = true
        assertFailsWith<IllegalStateException> {
            fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        }
        val metadata = fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml")
        metadata.writeText("schema: spec-driven\n# user edit\n")
        val retry = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, retry.exitCode)
        assertTrue(retry.error.contains(FailureCode.AUTHORING_START_CONFLICT.name))
        assertTrue(metadata.readText().contains("# user edit"))
    }

    @Test
    fun `retry completes receipt after durable state was written`() {
        val fixture = startFixture()
        assertEquals(0, fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin").exitCode)
        val receipt = fixture.root.resolve(".sdd/runtime/start/add-cache.json")
        receipt.writeText(receipt.readText().replace("\"COMPLETE\"", "\"CHANGE_CREATED\""))
        Files.createDirectories(fixture.root.resolve("openspec"))
        fixture.root.resolve("openspec/config.yaml").writeText("drift\n")
        val recovered = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(0, recovered.exitCode)
        assertTrue(receipt.readText().contains("\"COMPLETE\""))
        assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").exists())
    }

    @Test
    fun `graph drift after preflight never writes durable authoring state`() {
        val fixture = startFixture()
        fixture.openSpec.driftOnCanonicalCreate = true
        val result = fixture.runWithInput("A goal", "start", "add-cache", "--goal-stdin")
        assertEquals(1, result.exitCode)
        assertTrue(result.error.contains(FailureCode.STALE_CONFIGURATION.name))
        assertFalse(fixture.root.resolve(".sdd/changes/add-cache/authoring-state.json").exists())
        assertFalse(fixture.root.resolve("openspec/changes/add-cache").exists())
    }

    @Test
    fun `JSON start returns versioned success and usage envelopes`() {
        val fixture = startFixture()
        val usage = fixture.jsonResponse(fixture.run("--format", "json", "start", "add-cache"))
        assertEquals("USAGE_ERROR", usage.getValue("failure").toString().substringAfter("\"code\":\"").substringBefore('"'))
        val result = fixture.runWithInput("A goal", "--format", "json", "start", "add-cache", "--goal-stdin")
        assertEquals(0, result.exitCode)
        val response = fixture.jsonResponse(result)
        assertEquals("STARTED", fixture.outcomeType(response))
        assertEquals("add-cache", fixture.outcomeString(response, "changeId"))
    }
}

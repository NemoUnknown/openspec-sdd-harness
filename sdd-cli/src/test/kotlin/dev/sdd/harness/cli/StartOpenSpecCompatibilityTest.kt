package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.AuthoringPlanResolver
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.StartReceiptStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.openspec.ProcessOpenSpecCli
import dev.sdd.harness.testkit.FixtureProject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Tag("openspec-compatibility")
class StartOpenSpecCompatibilityTest {
    @TempDir lateinit var root: Path

    // Break: the complete start workflow cannot consume the real 1.13.2 create/status/instructions contract.
    @Test
    fun `real OpenSpec start creates one durable change and no preflight change`() {
        prepareProject()
        val result = start("Add a bounded CSV export.\n")

        assertEquals(0, result.first, result.second)
        val change = root.resolve("openspec/changes/compat-feature")
        assertTrue(Files.isRegularFile(change.resolve(".openspec.yaml")))
        assertEquals("Add a bounded CSV export.\n", Files.readString(root.resolve(".sdd/changes/compat-feature/intake.md")))
        val loaded = FileAuthoringStore().load(root, ChangeId("compat-feature"))
        assertTrue(loaded is SddResult.Success)
        val state = assertNotNull(loaded.value)
        assertEquals("spec-driven", state.state.schemaName)
        Files.list(root.resolve("openspec/changes")).use { changes ->
            assertEquals(listOf("compat-feature"), changes.map { it.fileName.toString() }
                .filter { it != "archive" }.sorted().toList())
        }
    }

    // Break: a retry recreates or rewrites the change, or conflicting input mutates durable state.
    @Test
    fun `real OpenSpec start is idempotent and rejects changed input`() {
        prepareProject()
        assertEquals(0, start("Add a bounded CSV export.\n").first)
        val intake = root.resolve(".sdd/changes/compat-feature/intake.md")
        val state = root.resolve(".sdd/changes/compat-feature/authoring-state.json")
        val metadata = root.resolve("openspec/changes/compat-feature/.openspec.yaml")
        val before = listOf(intake, state, metadata).map(Files::readAllBytes)

        assertEquals(0, start("Add a bounded CSV export.\n").first)
        val differentGoal = start("Different goal.\n")
        assertEquals(1, differentGoal.first)
        assertTrue(differentGoal.second.contains("AUTHORING_START_CONFLICT"))
        val differentSchema = start("Add a bounded CSV export.\n", "other-schema")
        assertEquals(1, differentSchema.first)
        assertTrue(differentSchema.second.contains("AUTHORING_START_CONFLICT"))
        for ((index, path) in listOf(intake, state, metadata).withIndex()) {
            assertTrue(before[index].contentEquals(Files.readAllBytes(path)))
        }
    }

    private fun prepareProject() {
        val version = ProcessBuilder("openspec", "--version").start()
        assertEquals(0, version.waitFor())
        assertEquals("1.13.2", version.inputStream.bufferedReader().readText().trim())
        Files.createDirectories(root.resolve("openspec"))
        Files.writeString(root.resolve("openspec/config.yaml"), "schema: spec-driven\n")
    }

    private fun start(goal: String, schema: String? = null): Pair<Int, String> {
        val command = StartCommand(StartWorkflow(
            ProcessOpenSpecCli(), AuthoringPlanResolver(), FileAuthoringStore(), StartReceiptStore(), ChangeLock(),
        ))
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val arguments = listOf("start", "compat-feature", "--goal-stdin") +
            (schema?.let { listOf("--schema", it) } ?: emptyList())
        val code = command.run(
            root, arguments, CliOutputFormat.HUMAN,
            ByteArrayInputStream(goal.toByteArray()), PrintStream(stdout), PrintStream(stderr),
        )
        return code to stderr.toString()
    }
}

@Tag("openspec-compatibility")
class RealAuthoringLifecycleCompatibilityTest {
    @Test
    fun `real OpenSpec change reaches approved delivery boundary`() {
        val project = FixtureProject.gitRepository()
        val root = project.root
        Files.createDirectories(root.resolve("openspec"))
        Files.writeString(root.resolve("openspec/config.yaml"), "schema: spec-driven\n")
        val cli = CliTestFixture.createForStart(project, ProcessOpenSpecCli())
        val change = "compat-feature"

        fun command(vararg args: String): kotlinx.serialization.json.JsonObject {
            val result = cli.run("--format", "json", *args)
            assertEquals(0, result.exitCode, args.joinToString(" ") + ": " + result.output + result.error)
            return Json.parseToJsonElement(result.output).jsonObject.getValue("outcome").jsonObject
        }
        fun next(): kotlinx.serialization.json.JsonObject = command("next", change)
        fun submit(execution: kotlinx.serialization.json.JsonObject, artifact: String, target: String?, content: String? = null) {
            val id = execution.getValue("executionId").jsonPrimitive.content
            val directory = root.resolve(".sdd/runtime/executions/$id")
            val operations = if (target == null) "[]" else {
                val candidate = directory.resolve("candidate/$target")
                Files.createDirectories(candidate.parent)
                Files.writeString(candidate, requireNotNull(content))
                """[{"type":"WRITE","path":"$target","candidate":"candidate/$target"}]"""
            }
            val result = directory.resolve("submitted.json")
            Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["$artifact"],"operations":$operations,"questions":[],"summary":"Verified fixture"}""")
            command("submit", id, root.relativize(result).toString())
        }

        assertEquals("1.13.2", ProcessBuilder("openspec", "--version").start().inputStream.bufferedReader().readText().trim())
        val goal = Files.createTempFile("sdd-real-goal-", ".md")
        Files.writeString(goal, "Add bounded CSV export.\n")
        assertEquals("STARTED", command("start", change, "--goal-file", goal.toString()).getValue("type").jsonPrimitive.content)
        val exploration = next()
        assertEquals("project-explorer", exploration.getValue("roleId").jsonPrimitive.content)
        val explorationId = exploration.getValue("executionId").jsonPrimitive.content
        val explorationResult = root.resolve(".sdd/runtime/executions/$explorationId/submitted.json")
        Files.writeString(explorationResult, """{"executionId":"$explorationId","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
        command("submit", explorationId, root.relativize(explorationResult).toString())

        submit(next(), "proposal", "proposal.md", "# Proposal\n\n## Why\nProvide a portable data export.\n\n## What Changes\n- Add a CSV export command.\n\n## Capabilities\n### New Capabilities\n- `data-export`: Export data.\n\n## Impact\nNew user command.\n")
        assertEquals("proposal-approved", next().getValue("checkpointId").jsonPrimitive.content)
        command("approve", change, "proposal-approved")
        submit(next(), "proposal", null)
        submit(next(), "specs", "specs/data-export/spec.md", "# Spec Delta\n\n## Purpose\nAllow users to export data.\n\n## ADDED Requirements\n\n### Requirement: Export data\nThe system SHALL allow users to export data in CSV format.\n\n#### Scenario: Successful export\n- **WHEN** a user requests export\n- **THEN** the system provides a CSV file containing their data\n")
        submit(next(), "design", "design.md", "# Design\n\n## Context\nExport is unavailable.\n\n## Decisions\nUse a bounded CSV stream.\n")
        assertEquals("planning-approved", next().getValue("checkpointId").jsonPrimitive.content)
        command("approve", change, "planning-approved")
        submit(next(), "tasks", "tasks.md", "# Tasks\n\n## 1. Export\n\n- [ ] 1.1 Add CSV export with a contract test.\n")
        assertEquals("tasks-approved", next().getValue("checkpointId").jsonPrimitive.content)
        command("approve", change, "tasks-approved")
        assertEquals("READY_FOR_DELIVERY", next().getValue("type").jsonPrimitive.content)
        assertTrue(Files.readString(root.resolve("openspec/changes/$change/tasks.md")).contains("- [ ] 1.1"))
    }
}

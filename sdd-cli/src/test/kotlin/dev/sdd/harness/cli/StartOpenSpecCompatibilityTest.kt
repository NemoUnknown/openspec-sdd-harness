package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.AuthoringPlanResolver
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.StartReceiptStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.openspec.ProcessOpenSpecCli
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

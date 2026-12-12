package dev.sdd.harness.openspec

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Tag("openspec-compatibility")
class OpenSpecCliCompatibilityTest {
    @TempDir lateinit var root: Path

    // Break: an incompatible CLI or schema response passes the advertised runtime preflight.
    @Test
    fun `installed OpenSpec 1_13_2 exposes the spec driven contract`() {
        prepareProject()

        val cli = ProcessOpenSpecCli()
        val capabilities = assertSuccess(cli.capabilities(root))
        assertEquals(setOf("schemas", "new change", "status", "instructions", "validate"), capabilities.commands)
        val schema = assertSuccess(cli.schemas(root)).single { it.name == "spec-driven" }
        assertEquals(listOf("proposal", "specs", "design", "tasks"), schema.artifactIds.map { it.value })
    }

    // Break: decoding a fake create/status/instructions response while the real 1.13.2 shapes differ.
    @Test
    fun `real change exposes contained root graph and artifact instructions`() {
        prepareProject()
        val cli = ProcessOpenSpecCli()
        val change = ChangeId("compat-change")
        val created = assertSuccess(cli.createChange(root, change, "spec-driven"))
        assertEquals(Path.of("openspec/changes/compat-change"), created.changeRoot)
        assertTrue(Files.isDirectory(root.resolve(created.changeRoot)))

        val status = assertSuccess(cli.status(root, change))
        assertEquals(change, status.changeId)
        assertEquals("spec-driven", status.schemaName)
        assertEquals(listOf("proposal", "specs", "design", "tasks"), status.artifacts.map { it.id.value })
        assertEquals(setOf(AuthoringArtifactId("proposal")), status.artifacts.single { it.id.value == "specs" }.requires)

        for ((artifact, target) in listOf("proposal" to "proposal.md", "design" to "design.md", "tasks" to "tasks.md")) {
            val instructions = assertSuccess(cli.instructions(root, change, AuthoringArtifactId(artifact)))
            assertEquals(artifact, instructions.artifactId.value)
            assertEquals(listOf(target), instructions.generatedTargets.map { it.pattern })
            assertTrue(instructions.instruction.isNotBlank())
            assertTrue(instructions.template.isNotBlank())
            if (artifact == "tasks") {
                assertEquals(listOf(Path.of("specs/**/*.md"), Path.of("design.md")), instructions.dependencyFiles)
            }
        }
    }

    // Break: treating a structured invalid OpenSpec validation as an opaque command failure.
    @Test
    fun `incomplete change returns structured validation issues`() {
        prepareProject()
        val cli = ProcessOpenSpecCli()
        val change = ChangeId("incomplete-change")
        assertSuccess(cli.createChange(root, change, "spec-driven"))

        val validation = assertSuccess(cli.validate(root, change))
        assertFalse(validation.valid)
        assertTrue(validation.issues.any { it.severity == "ERROR" && it.message.contains("delta") })
    }

    // Break: rejecting the real successful 1.13.2 validation envelope.
    @Test
    fun `complete spec driven change validates`() {
        prepareProject()
        val cli = ProcessOpenSpecCli()
        val change = ChangeId("complete-change")
        assertSuccess(cli.createChange(root, change, "spec-driven"))
        val changeRoot = root.resolve("openspec/changes/complete-change")
        Files.writeString(changeRoot.resolve("proposal.md"), "# Proposal\n\n## Why\nProvide an export capability.\n\n## What Changes\n- Add CSV export.\n\n## Capabilities\n### New Capabilities\n- `data-export`: Export data.\n\n## Impact\nNew user command.\n")
        Files.writeString(changeRoot.resolve("design.md"), "# Design\n\n## Context\nExport is unavailable.\n\n## Decisions\nUse a bounded CSV stream.\n")
        Files.writeString(changeRoot.resolve("tasks.md"), "# Tasks\n\n## 1. Export\n\n- [ ] 1.1 Add CSV export and verify its behavior with a test.\n")
        val spec = changeRoot.resolve("specs/data-export/spec.md")
        Files.createDirectories(spec.parent)
        Files.writeString(spec, "# Spec Delta\n\n## Purpose\nAllow users to export their data in a portable CSV format for migration and backup.\n\n## ADDED Requirements\n\n### Requirement: Export data\nThe system SHALL allow users to export their data in CSV format.\n\n#### Scenario: Successful export\n- **WHEN** a user requests an export\n- **THEN** the system provides a CSV file containing their data\n")

        val validation = assertSuccess(cli.validate(root, change))
        assertTrue(validation.valid)
        assertTrue(validation.issues.isEmpty())
    }

    // Break: applying a fake task-list shape that differs from OpenSpec 1.13.2.
    @Test
    fun `real apply instructions distinguish blocked ready and all done tasks`() {
        prepareProject()
        val cli = ProcessOpenSpecCli()
        val change = ChangeId("apply-change")
        assertSuccess(cli.createChange(root, change, "spec-driven"))
        val blocked = assertSuccess(cli.applyInstructions(root, change))
        assertEquals(OpenSpecApplyState.BLOCKED, blocked.state)
        assertEquals(listOf(AuthoringArtifactId("tasks")), blocked.missingArtifacts)

        val directory = root.resolve("openspec/changes/apply-change")
        Files.writeString(directory.resolve("proposal.md"), "# Proposal\n\n## Why\nNeed export.\n")
        Files.writeString(directory.resolve("design.md"), "# Design\n\n## Decisions\nUse CSV.\n")
        val spec = directory.resolve("specs/data-export/spec.md")
        Files.createDirectories(spec.parent)
        Files.writeString(spec, "## ADDED Requirements\n\n### Requirement: Export data\nThe system SHALL export CSV.\n\n#### Scenario: Export\n- **WHEN** requested\n- **THEN** CSV is provided\n")
        val tasks = directory.resolve("tasks.md")
        Files.writeString(tasks, "# Tasks\n\n- [ ] 1.1 Add export test\n- [ ] 1.2 Implement export\n")

        val ready = assertSuccess(cli.applyInstructions(root, change))
        assertEquals(OpenSpecApplyState.READY, ready.state)
        assertEquals(OpenSpecApplyProgress(2, 0, 2), ready.progress)
        assertEquals(listOf("1", "2"), ready.tasks.map { it.id })
        assertEquals(listOf("1.1 Add export test", "1.2 Implement export"), ready.tasks.map { it.description })
        assertTrue(ready.contextFiles.values.flatten().all { !it.isAbsolute })

        Files.writeString(tasks, Files.readString(tasks).replace("- [ ]", "- [x]"))
        val finished = assertSuccess(cli.applyInstructions(root, change))
        assertEquals(OpenSpecApplyState.ALL_DONE, finished.state)
        assertEquals(OpenSpecApplyProgress(2, 2, 0), finished.progress)
        assertTrue(finished.tasks.all { it.done })
    }

    private fun prepareProject() {
        val version = ProcessBuilder("openspec", "--version").start()
        assertEquals(0, version.waitFor())
        assertEquals("1.13.2", version.inputStream.bufferedReader().readText().trim())
        Files.createDirectories(root.resolve("openspec"))
        Files.writeString(root.resolve("openspec/config.yaml"), "schema: spec-driven\n")
    }

    private fun <T> assertSuccess(result: SddResult<T>): T {
        assertTrue(result is SddResult.Success, "Expected success, got $result")
        return result.value
    }
}

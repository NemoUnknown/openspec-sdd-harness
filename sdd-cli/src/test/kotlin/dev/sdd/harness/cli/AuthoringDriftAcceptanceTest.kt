package dev.sdd.harness.cli

import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.authoring.RevisionProducer
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AuthoringDriftAcceptanceTest {
    @Test
    fun `fresh runtime reexplores project then resumes committed planning approval`() {
        val fixture = approvedPlanningFixture()
        val runtime = fixture.root.resolve(".sdd/runtime")
        Files.walk(runtime).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        val resumed = AuthoringCliTestFixture(fixture.project, fixture.openSpec)
        val status = resumed.jsonResponse(resumed.run("--format", "json", "status", "add-cache"))
        assertEquals("READY", status.getValue("outcome").jsonObject.getValue("next").jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals("project-explorer", status.getValue("outcome").jsonObject.getValue("next").jsonObject.getValue("roleId").jsonPrimitive.content)
        val exploration = resumed.nextJson("add-cache")
        assertEquals("project-explorer", resumed.outcomeString(exploration, "roleId"))
        val id = resumed.outcomeString(exploration, "executionId")
        val result = resumed.root.resolve(".sdd/runtime/executions/$id/submitted.json")
        Files.writeString(result, """{"executionId":"$id","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
        assertEquals(0, resumed.run("submit", id, resumed.root.relativize(result).toString()).exitCode)
        val next = resumed.nextJson("add-cache")
        assertEquals("openspec-tasks-author", resumed.outcomeString(next, "roleId"))
        val state = (FileAuthoringStore().load(resumed.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.decisions.any { it.checkpoint.value == "planning-approved" })
    }

    @Test
    fun `manual tasks edit becomes external revision without losing planning approval`() {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(execution.resolve("candidate"))
        Files.writeString(execution.resolve("candidate/tasks.md"), "Original tasks\n")
        val result = execution.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["tasks"],"operations":[{"type":"WRITE","path":"tasks.md","candidate":"candidate/tasks.md"}],"questions":[],"summary":"Tasks"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)

        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/tasks.md"), "Edited tasks\n")
        val next = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(next))
        assertEquals("tasks-approved", fixture.outcomeString(next, "checkpointId"))
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertEquals(RevisionProducer.EXTERNAL_EDIT, state.revisions.single {
            it.artifactId.value == "tasks" && it.disposition == RecordDisposition.CURRENT
        }.producer)
        assertTrue(state.decisions.any { it.checkpoint.value == "planning-approved" })
    }

    @Test
    fun `manual planning edits supersede tasks but keep unrelated planning artifact`() {
        for (edited in listOf("specs", "design")) {
            val fixture = approvedPlanningFixture()
            Files.writeString(fixture.root.resolve("openspec/changes/add-cache/$edited.md"), "Edited $edited\n")
            val next = fixture.nextJson("add-cache")
            assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(next))
            assertEquals("planning-approved", fixture.outcomeString(next, "checkpointId"))
            val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
            assertEquals(RevisionProducer.EXTERNAL_EDIT, state.revisions.single {
                it.artifactId.value == edited && it.disposition == RecordDisposition.CURRENT
            }.producer)
            val other = if (edited == "specs") "design" else "specs"
            assertEquals(RevisionProducer.AGENT, state.revisions.single {
                it.artifactId.value == other && it.disposition == RecordDisposition.CURRENT
            }.producer)
        }
    }

    @Test
    fun `manual proposal revision supersedes descendants and restarts question review`() {
        val fixture = approvedPlanningFixture()
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/proposal.md"), "Revised proposal\n")
        val approval = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(approval))
        assertEquals("proposal-approved", fixture.outcomeString(approval, "checkpointId"))
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertEquals(setOf("proposal"), state.revisions.filter { it.disposition == RecordDisposition.CURRENT }
            .map { it.artifactId.value }.toSet())
        assertEquals(0, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
        val review = fixture.nextJson("add-cache")
        assertEquals("question-reviewer", fixture.outcomeString(review, "roleId"))
    }

    @Test
    fun `invalid manual edit blocks transition without replacing file`() {
        val fixture = approvedPlanningFixture()
        val design = fixture.root.resolve("openspec/changes/add-cache/design.md")
        Files.writeString(design, "Invalid design\n")
        fixture.openSpec.validationValid = false
        val next = fixture.run("--format", "json", "next", "add-cache")
        assertEquals(1, next.exitCode)
        assertTrue(next.output.contains("ARTIFACT_VALIDATION_FAILED"), next.output)
        assertEquals("Invalid design\n", Files.readString(design))
    }

    @Test
    fun `disappearing current artifact blocks transition`() {
        val fixture = approvedPlanningFixture()
        Files.delete(fixture.root.resolve("openspec/changes/add-cache/design.md"))
        val next = fixture.run("--format", "json", "next", "add-cache")
        assertEquals(1, next.exitCode)
        assertTrue(next.output.contains("ARTIFACT_VALIDATION_FAILED"), next.output)
    }

    @Test
    fun `changed OpenSpec graph blocks authoring without migrating state`() {
        val fixture = approvedPlanningFixture()
        fixture.openSpec.customGraph = linkedMapOf(
            "proposal" to emptySet(),
            "specs" to setOf("proposal"),
            "design" to setOf("specs"),
            "tasks" to setOf("design"),
        )
        val next = fixture.run("--format", "json", "next", "add-cache")
        assertEquals(1, next.exitCode)
        assertTrue(next.output.contains("STALE_CONFIGURATION"), next.output)
    }

    @Test
    fun `changed semantic mapping blocks authoring without migrating state`() {
        val fixture = approvedPlanningFixture()
        Files.writeString(fixture.root.resolve(".sdd/authoring.json"),
            """{"formatVersion":1,"schemas":{"spec-driven":{"proposal":"proposal","requirements":["design"],"design":["specs"],"tasks":"tasks"}}}""")
        val next = fixture.run("--format", "json", "next", "add-cache")
        assertEquals(1, next.exitCode)
        assertTrue(next.output.contains("STALE_CONFIGURATION"), next.output)
    }
}

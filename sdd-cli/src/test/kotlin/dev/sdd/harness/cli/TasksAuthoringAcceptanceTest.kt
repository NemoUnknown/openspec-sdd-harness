package dev.sdd.harness.cli

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class TasksAuthoringAcceptanceTest {
    @Test
    fun `approved tasks end authoring at delivery ready without implementation action`() {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        assertEquals("openspec-tasks-author", fixture.outcomeString(ready, "roleId"))
        publishTasks(fixture, ready, "## 1. Cache\n\n- [ ] 1.1 Add contract test\n")
        val approval = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(approval))
        assertEquals("tasks-approved", fixture.outcomeString(approval, "checkpointId"))
        val subject = approval.getValue("outcome").jsonObject.getValue("subject").jsonArray.map {
            it.jsonObject.getValue("path").jsonPrimitive.content
        }
        assertEquals(listOf("design.md", "specs.md", "tasks.md").map { "openspec/changes/add-cache/$it" }, subject)
        assertEquals(0, fixture.run("approve", "add-cache", "tasks-approved").exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "tasks-approved").exitCode)

        val terminal = fixture.run("--format", "json", "next", "add-cache")
        assertEquals(0, terminal.exitCode, terminal.error + terminal.output)
        val outcome = fixture.jsonResponse(terminal).getValue("outcome").jsonObject
        assertEquals("READY_FOR_DELIVERY", outcome.getValue("type").jsonPrimitive.content)
        assertEquals(listOf("proposal-approved", "planning-approved", "tasks-approved"),
            outcome.getValue("checkpoints").jsonArray.map { it.jsonObject.getValue("checkpointId").jsonPrimitive.content })
        val checkpointSubjects = outcome.getValue("checkpoints").jsonArray.map { checkpoint ->
            checkpoint.jsonObject.getValue("subject").jsonArray.map { binding -> binding.jsonObject.getValue("path").jsonPrimitive.content }
        }
        assertEquals(listOf(1, 2, 3), checkpointSubjects.map { it.size })
        outcome.getValue("checkpoints").jsonArray.forEach { checkpoint ->
            checkpoint.jsonObject.getValue("subject").jsonArray.forEach { binding ->
                assertTrue(binding.jsonObject.getValue("hash").jsonPrimitive.content.matches(Regex("[0-9a-f]{64}")))
            }
        }
        assertFalse(terminal.output.contains("implementationCommand"))
        assertFalse(terminal.output.contains("apply"))
        assertTrue(fixture.run("next", "add-cache").output.contains("Ready for delivery"))
        val status = fixture.jsonResponse(fixture.run("--format", "json", "status", "add-cache"))
        assertEquals("READY_FOR_DELIVERY", status.getValue("outcome").jsonObject.getValue("next").jsonObject.getValue("type").jsonPrimitive.content)
        assertTrue(Files.readString(fixture.root.resolve("openspec/changes/add-cache/tasks.md")).contains("- [ ] 1.1"))
    }

    @Test
    fun `rejected tasks require changed revision and feedback`() {
        val fixture = approvedPlanningFixture()
        publishTasks(fixture, fixture.nextJson("add-cache"), "First tasks\n")
        val feedback = Files.createTempFile("tasks-feedback-", ".txt")
        Files.writeString(feedback, "Add a contract test\n")
        assertEquals(0, fixture.run("reject", "add-cache", "tasks-approved", "--feedback-file", feedback.toString()).exitCode)
        val revision = fixture.nextJson("add-cache")
        assertEquals("openspec-tasks-author", fixture.outcomeString(revision, "roleId"))
        val id = fixture.outcomeString(revision, "executionId")
        val directory = fixture.root.resolve(".sdd/runtime/executions/$id")
        assertTrue(Files.readString(directory.resolve("task.md")).contains("Add a contract test"))
        val same = writeTasksResult(fixture, id, "First tasks\n")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(same).toString()).exitCode)
        writeTasksResult(fixture, id, "Revised tasks\n")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(same).toString()).exitCode)
        assertEquals("tasks-approved", fixture.outcomeString(fixture.nextJson("add-cache"), "checkpointId"))
    }

    @Test
    fun `stale tasks submission is rejected before publication`() {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val result = writeTasksResult(fixture, id, "Tasks\n")
        Files.writeString(fixture.root.resolve("tracked.txt"), "changed after task dispatch\n")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertFalse(Files.exists(fixture.root.resolve("openspec/changes/add-cache/tasks.md")))
    }

    @Test
    fun `changed task bytes cannot be approved as the published revision`() {
        val fixture = approvedPlanningFixture()
        publishTasks(fixture, fixture.nextJson("add-cache"), "Original tasks\n")
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/tasks.md"), "Changed outside harness\n")
        assertEquals(1, fixture.run("approve", "add-cache", "tasks-approved").exitCode)
    }

    @Test
    fun `terminal status refuses a stale repository snapshot`() {
        val fixture = approvedPlanningFixture()
        publishTasks(fixture, fixture.nextJson("add-cache"), "Tasks\n")
        assertEquals(0, fixture.run("approve", "add-cache", "tasks-approved").exitCode)
        Files.writeString(fixture.root.resolve("tracked.txt"), "changed after approval\n")
        val status = fixture.run("--format", "json", "status", "add-cache")
        assertEquals(1, status.exitCode)
        assertTrue(status.output.contains("APPROVAL_STALE"), status.output)
    }
}

internal fun approvedPlanningFixture(): AuthoringCliTestFixture = answeredQuestionsFixture().also { fixture ->
    completePlanningArtifact(fixture, "specs", "Requirements\n")
    completePlanningArtifact(fixture, "design", "Design\n")
    assertEquals(0, fixture.run("approve", "add-cache", "planning-approved").exitCode)
}

private fun publishTasks(fixture: AuthoringCliTestFixture, ready: kotlinx.serialization.json.JsonObject, content: String) {
    val id = fixture.outcomeString(ready, "executionId")
    val result = writeTasksResult(fixture, id, content)
    assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
}

private fun writeTasksResult(fixture: AuthoringCliTestFixture, id: String, content: String): java.nio.file.Path {
    val directory = fixture.root.resolve(".sdd/runtime/executions/$id")
    Files.createDirectories(directory.resolve("candidate"))
    Files.writeString(directory.resolve("candidate/tasks.md"), content)
    val result = directory.resolve("submitted.json")
    Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["tasks"],"operations":[{"type":"WRITE","path":"tasks.md","candidate":"candidate/tasks.md"}],"questions":[],"summary":"Tasks"}""")
    return result
}

package dev.sdd.harness.cli

import java.nio.file.Files
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.id.ChangeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ProposalAuthoringAcceptanceTest {
    @Test
    fun `started change waits for project exploration and unstarted change remains legacy`() {
        val started = startFixture()
        assertEquals(0, started.runWithInput("Need cache\n", "start", "add-cache", "--goal-stdin").exitCode)
        val first = started.nextJson("add-cache")
        assertEquals("project-explorer", started.outcomeString(first, "roleId"))

        val legacy = CliTestFixture.create()
        assertEquals(0, legacy.run("next", legacy.changeId.value).exitCode)
        val legacyResult = legacy.root.resolve(".sdd/runtime/executions/exec-0001/submitted.json")
        Files.writeString(legacyResult, """{"executionId":"exec-0001","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
        assertEquals(0, legacy.run("submit", "exec-0001", legacy.root.relativize(legacyResult).toString()).exitCode)
        assertTrue(legacy.run("next", legacy.changeId.value).output.contains("complete"))
    }

    @Test
    fun `approved project context creates proposal execution then exact approval checkpoint`() {
        val fixture = startedAndExplored()
        val proposal = fixture.nextJson("add-cache")
        assertEquals("READY", fixture.outcomeType(proposal))
        assertEquals("proposal-author", fixture.outcomeString(proposal, "roleId"))
        val executionId = fixture.outcomeString(proposal, "executionId")
        val result = writeProposal(fixture, executionId, "## Why\n\nNeed cache.\n")
        fixture.run("submit", executionId, fixture.root.relativize(result).toString()).also { assertEquals(0, it.exitCode, it.error + it.output) }
        val approval = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(approval))
        assertEquals("proposal-approved", fixture.outcomeString(approval, "checkpointId"))
        val subject = approval.getValue("outcome").jsonObject.getValue("subject").jsonArray
        assertEquals(listOf("openspec/changes/add-cache/proposal.md"), subject.map { it.jsonObject.getValue("path").jsonPrimitive.content })
        assertEquals("## Why\n\nNeed cache.\n", Files.readString(fixture.root.resolve("openspec/changes/add-cache/proposal.md")))
        assertTrue(Files.exists(fixture.root.resolve(".sdd/runtime/artifacts/proposal-$executionId.json")))
        assertTrue(Files.exists(fixture.root.resolve(".sdd/runtime/evidence/proposal-valid-$executionId.json")))
        assertEquals(0, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
    }

    @Test
    fun `active proposal execution is reused and stale submission is refused`() {
        val fixture = startedAndExplored()
        val first = fixture.nextJson("add-cache")
        val firstId = fixture.outcomeString(first, "executionId")
        val reused = fixture.nextJson("add-cache")
        assertEquals(firstId, fixture.outcomeString(reused, "executionId"))
        assertTrue(reused.getValue("outcome").jsonObject.getValue("reused").jsonPrimitive.content.toBoolean())
        Files.writeString(fixture.root.resolve("tracked.txt"), "changed\n")
        val replacement = fixture.nextJson("add-cache")
        assertEquals("READY", fixture.outcomeType(replacement))
        assertEquals("project-explorer", fixture.outcomeString(replacement, "roleId"))
        assertTrue(firstId != fixture.outcomeString(replacement, "executionId"))
        val staleResult = writeProposal(fixture, firstId, "Old proposal\n")
        assertEquals(1, fixture.run("submit", firstId, fixture.root.relativize(staleResult).toString()).exitCode)
        completeExploration(fixture, fixture.outcomeString(replacement, "executionId"))
        assertEquals("proposal-author", fixture.outcomeString(fixture.nextJson("add-cache"), "roleId"))
    }

    @Test
    fun `rejected proposal requires feedback and schedules revision two`() {
        val fixture = startedAndExplored()
        val firstId = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val result = writeProposal(fixture, firstId, "First proposal\n")
        fixture.run("submit", firstId, fixture.root.relativize(result).toString()).also { assertEquals(0, it.exitCode, it.error + it.output) }
        val empty = Files.createTempFile("sdd-empty-feedback-", ".txt")
        Files.writeString(empty, "")
        assertEquals(1, fixture.run("reject", "add-cache", "proposal-approved", "--feedback-file", empty.toString()).exitCode)
        val feedback = Files.createTempFile("sdd-feedback-", ".txt")
        Files.writeString(feedback, "Explain rollout risks\n")
        assertEquals(0, fixture.run("reject", "add-cache", "proposal-approved", "--feedback-file", feedback.toString()).exitCode)
        assertEquals(0, fixture.run("reject", "add-cache", "proposal-approved", "--feedback-file", feedback.toString()).exitCode)
        Files.writeString(feedback, "Different feedback\n")
        assertEquals(1, fixture.run("reject", "add-cache", "proposal-approved", "--feedback-file", feedback.toString()).exitCode)
        val second = fixture.nextJson("add-cache")
        assertEquals("READY", fixture.outcomeType(second))
        val secondId = fixture.outcomeString(second, "executionId")
        val manifest = Files.readString(fixture.root.resolve(".sdd/runtime/executions/$secondId/manifest.json"))
        assertTrue(manifest.contains("\"revision\": 2"), manifest)
        assertTrue(manifest.contains("CHECKPOINT_REVISION"), manifest)
        val task = Files.readString(fixture.root.resolve(".sdd/runtime/executions/$secondId/task.md"))
        assertTrue(task.contains("Explain rollout risks"), task)
        val repeated = writeProposal(fixture, secondId, "First proposal\n")
        assertEquals(1, fixture.run("submit", secondId, fixture.root.relativize(repeated).toString()).exitCode)
    }

    @Test
    fun `changed instructions replace active execution`() {
        val fixture = startedAndExplored()
        val firstId = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        fixture.openSpec.instructionSuffix = " with rollout plan"
        val secondId = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        assertTrue(firstId != secondId)
        val stale = writeProposal(fixture, firstId, "Old instructions\n")
        assertEquals(1, fixture.run("submit", firstId, fixture.root.relativize(stale).toString()).exitCode)
    }

    @Test
    fun `changed OpenSpec input replaces active execution`() {
        val fixture = startedAndExplored()
        val firstId = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/notes.md"), "More context\n")
        val refreshed = fixture.nextJson("add-cache")
        assertEquals("project-explorer", fixture.outcomeString(refreshed, "roleId"))
        val secondId = fixture.outcomeString(refreshed, "executionId")
        assertTrue(firstId != secondId)
        val stale = writeProposal(fixture, firstId, "Old context\n")
        assertEquals(1, fixture.run("submit", firstId, fixture.root.relativize(stale).toString()).exitCode)
    }

    @Test
    fun `invalid candidate and failed validation leave canonical proposal untouched`() {
        val fixture = startedAndExplored()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val result = writeProposal(fixture, id, "Draft\n")
        Files.writeString(result, Files.readString(result).replace("\"proposal.md\",\"candidate", "\"other.md\",\"candidate"))
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertTrue(!Files.exists(fixture.root.resolve("openspec/changes/add-cache/proposal.md")))
        writeProposal(fixture, id, "Draft\n")
        fixture.openSpec.validationValid = false
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertTrue(!Files.exists(fixture.root.resolve("openspec/changes/add-cache/proposal.md")))
    }

    @Test
    fun `approval rejects changed proposal bytes`() {
        val fixture = startedAndExplored()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val result = writeProposal(fixture, id, "Draft\n")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/proposal.md"), "Edited outside harness\n")
        val stale = fixture.run("approve", "add-cache", "proposal-approved")
        assertEquals(1, stale.exitCode)
        assertTrue(stale.error.contains("APPROVAL_STALE"), stale.error)
    }

    @Test
    fun `published proposal cannot be approved after source drift`() {
        val fixture = startedAndExplored()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val result = writeProposal(fixture, id, "Draft\n")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        Files.writeString(fixture.root.resolve("tracked.txt"), "changed after proposal\n")
        assertEquals(1, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
        val next = fixture.nextJson("add-cache")
        assertEquals("project-explorer", fixture.outcomeString(next, "roleId"))
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.revisions.all { it.disposition == RecordDisposition.SUPERSEDED })
        completeExploration(fixture, fixture.outcomeString(next, "executionId"))
        val revised = fixture.nextJson("add-cache")
        assertEquals("proposal-author", fixture.outcomeString(revised, "roleId"))
        val revisedManifest = Files.readString(fixture.root.resolve(".sdd/runtime/executions/${fixture.outcomeString(revised, "executionId")}/manifest.json"))
        assertTrue(revisedManifest.contains("\"revision\": 2"), revisedManifest)
    }

    private fun startedAndExplored(): AuthoringCliTestFixture {
        val fixture = startFixture()
        assertEquals(0, fixture.runWithInput("Need cache\n", "start", "add-cache", "--goal-stdin").exitCode)
        val exploration = fixture.nextJson("add-cache")
        assertEquals("READY", fixture.outcomeType(exploration))
        completeExploration(fixture, fixture.outcomeString(exploration, "executionId"))
        return fixture
    }

    private fun completeExploration(fixture: AuthoringCliTestFixture, id: String) {
        val file = fixture.root.resolve(".sdd/runtime/executions/$id/submitted.json")
        Files.writeString(file, """{"executionId":"$id","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(file).toString()).exitCode)
    }

    private fun writeProposal(fixture: AuthoringCliTestFixture, id: String, content: String): java.nio.file.Path {
        val directory = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(directory.resolve("candidate"))
        Files.writeString(directory.resolve("candidate/proposal.md"), content)
        val result = directory.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["proposal"],"operations":[{"type":"WRITE","path":"proposal.md","candidate":"candidate/proposal.md"}],"questions":[],"summary":"Draft proposal"}""")
        return result
    }
}

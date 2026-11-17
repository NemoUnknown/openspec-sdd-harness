package dev.sdd.harness.cli

import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PlanningBundleAcceptanceTest {
    @Test
    fun `planning approval retries identically and refuses source drift`() {
        val fixture = answeredQuestionsFixture()
        completePlanningArtifact(fixture, "specs", "Requirements\n")
        completePlanningArtifact(fixture, "design", "Design\n")
        assertEquals(0, fixture.run("approve", "add-cache", "planning-approved").exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "planning-approved").exitCode)

        val stale = answeredQuestionsFixture()
        completePlanningArtifact(stale, "specs", "Requirements\n")
        completePlanningArtifact(stale, "design", "Design\n")
        Files.writeString(stale.root.resolve("tracked.txt"), "Changed after planning\n")
        assertEquals(1, stale.run("approve", "add-cache", "planning-approved").exitCode)
    }

    @Test
    fun `planning revision question resumes the rejected bundle`() {
        val fixture = answeredQuestionsFixture()
        completePlanningArtifact(fixture, "specs", "Original requirements\n")
        completePlanningArtifact(fixture, "design", "Original design\n")
        val feedback = Files.createTempFile("planning-feedback-", ".txt")
        Files.writeString(feedback, "Clarify scope\n")
        assertEquals(0, fixture.run("reject", "add-cache", "planning-approved", "--feedback-file", feedback.toString()).exitCode)
        val first = fixture.nextJson("add-cache")
        val firstId = fixture.outcomeString(first, "executionId")
        val questionResult = fixture.root.resolve(".sdd/runtime/executions/$firstId/submitted.json")
        Files.writeString(questionResult, """{"formatVersion":1,"executionId":"$firstId","status":"NEEDS_USER_INPUT","artifactIds":["design","specs"],"operations":[],"questions":[{"id":"scope","text":"Which reads?","rationale":"Clarify scope","options":["Public","All"],"allowsFreeForm":false}],"summary":"Question"}""")
        assertEquals(0, fixture.run("submit", firstId, fixture.root.relativize(questionResult).toString()).exitCode)
        val pending = fixture.nextJson("add-cache")
        assertEquals("NEEDS_USER_INPUT", fixture.outcomeType(pending))
        val answer = Files.createTempFile("planning-answer-", ".json")
        Files.writeString(answer, """{"formatVersion":1,"roundId":"${fixture.outcomeString(pending, "roundId")}","roundHash":"${fixture.outcomeString(pending, "roundHash")}","answers":[{"questionId":"scope","value":"Public"}]}""")
        assertEquals(0, fixture.run("answer", "add-cache", "--file", answer.toString()).exitCode)
        val resumed = fixture.nextJson("add-cache")
        assertEquals("openspec-planning-reviser", fixture.outcomeString(resumed, "roleId"))
        val id = fixture.outcomeString(resumed, "executionId")
        val directory = fixture.root.resolve(".sdd/runtime/executions/$id")
        assertTrue(Files.readString(directory.resolve("task.md")).contains("scope: Public"))
        Files.createDirectories(directory.resolve("candidate"))
        Files.writeString(directory.resolve("candidate/design.md"), "Revised design\n")
        val result = directory.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["design","specs"],"operations":[{"type":"WRITE","path":"design.md","candidate":"candidate/design.md"}],"questions":[],"summary":"Revision"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
    }

    @Test
    fun `artifact question pauses and resumes the same revision`() {
        val fixture = answeredQuestionsFixture()
        val first = fixture.nextJson("add-cache")
        val firstId = fixture.outcomeString(first, "executionId")
        val result = fixture.root.resolve(".sdd/runtime/executions/$firstId/submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$firstId","status":"NEEDS_USER_INPUT","artifactIds":["specs"],"operations":[],"questions":[{"id":"scope","text":"Which reads?","rationale":"Shapes requirement","options":["Public GET","All GET"],"allowsFreeForm":false}],"summary":"Need decision"}""")
        assertEquals(0, fixture.run("submit", firstId, fixture.root.relativize(result).toString()).exitCode)
        val pending = fixture.nextJson("add-cache")
        assertEquals("NEEDS_USER_INPUT", fixture.outcomeType(pending))
        val roundId = fixture.outcomeString(pending, "roundId")
        val hash = fixture.outcomeString(pending, "roundHash")
        val answer = Files.createTempFile("planning-answer-", ".json")
        Files.writeString(answer, """{"formatVersion":1,"roundId":"$roundId","roundHash":"$hash","answers":[{"questionId":"scope","value":"Public GET"}]}""")
        assertEquals(0, fixture.run("answer", "add-cache", "--file", answer.toString()).exitCode)
        val resumed = fixture.nextJson("add-cache")
        assertEquals("openspec-artifact-author", fixture.outcomeString(resumed, "roleId"))
        val resumedId = fixture.outcomeString(resumed, "executionId")
        val manifest = Files.readString(fixture.root.resolve(".sdd/runtime/executions/$resumedId/manifest.json"))
        assertTrue(manifest.contains("\"revision\": 1"), manifest)
        val resumedDir = fixture.root.resolve(".sdd/runtime/executions/$resumedId")
        Files.createDirectories(resumedDir.resolve("candidate"))
        Files.writeString(resumedDir.resolve("candidate/specs.md"), "Requirement: public GET reads\n")
        val finalResult = resumedDir.resolve("submitted.json")
        Files.writeString(finalResult, """{"formatVersion":1,"executionId":"$resumedId","status":"COMPLETED","artifactIds":["specs"],"operations":[{"type":"WRITE","path":"specs.md","candidate":"candidate/specs.md"}],"questions":[],"summary":"Draft"}""")
        assertEquals(0, fixture.run("submit", resumedId, fixture.root.relativize(finalResult).toString()).exitCode)
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.questionRounds.last().disposition == RecordDisposition.SUPERSEDED)
    }

    @Test
    fun `rejected planning bundle revises only changed design and returns to approval`() {
        val fixture = answeredQuestionsFixture()
        completePlanningArtifact(fixture, "specs", "Requirement: cached reads\n")
        completePlanningArtifact(fixture, "design", "First design\n")
        val feedback = Files.createTempFile("planning-feedback-", ".txt")
        Files.writeString(feedback, "Clarify invalidation\n")
        assertEquals(0, fixture.run("reject", "add-cache", "planning-approved", "--feedback-file", feedback.toString()).exitCode)
        val revision = fixture.nextJson("add-cache")
        assertEquals("openspec-planning-reviser", fixture.outcomeString(revision, "roleId"))
        val id = fixture.outcomeString(revision, "executionId")
        val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
        val task = Files.readString(execution.resolve("task.md"))
        assertTrue(task.contains("Clarify invalidation"))
        Files.createDirectories(execution.resolve("candidate"))
        Files.writeString(execution.resolve("candidate/design.md"), "First design\n")
        val result = execution.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["design","specs"],"operations":[{"type":"WRITE","path":"design.md","candidate":"candidate/design.md"}],"questions":[],"summary":"Revision"}""")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        Files.writeString(execution.resolve("candidate/design.md"), "Revised design\n")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertEquals(1, state.revisions.single { it.artifactId.value == "specs" && it.disposition == RecordDisposition.CURRENT }.revision)
        assertEquals(2, state.revisions.single { it.artifactId.value == "design" && it.disposition == RecordDisposition.CURRENT }.revision)
        val approval = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(approval))
        assertEquals("planning-approved", fixture.outcomeString(approval, "checkpointId"))
    }

    @Test
    fun `requirements and design publish before one planning approval`() {
        val fixture = answeredQuestionsFixture()
        completePlanningArtifact(fixture, "specs", "Requirement: cached reads\n")
        completePlanningArtifact(fixture, "design", "## Context\n\nCache design.\n")
        val approval = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(approval))
        assertEquals("planning-approved", fixture.outcomeString(approval, "checkpointId"))
        val paths = approval.getValue("outcome").jsonObject.getValue("subject").jsonArray.map {
            it.jsonObject.getValue("path").jsonPrimitive.content
        }
        assertEquals(listOf("openspec/changes/add-cache/design.md", "openspec/changes/add-cache/specs.md"), paths)
        assertEquals(0, fixture.run("approve", "add-cache", "planning-approved").exitCode)
    }

    @Test
    fun `planning role cannot write outside the declared artifact target`() {
        val fixture = answeredQuestionsFixture()
        val next = fixture.nextJson("add-cache")
        assertEquals("openspec-artifact-author", fixture.outcomeString(next, "roleId"))
        val id = fixture.outcomeString(next, "executionId")
        val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(execution.resolve("candidate"))
        Files.writeString(execution.resolve("candidate/other.md"), "Unexpected\n")
        val result = execution.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["specs"],"operations":[{"type":"WRITE","path":"other.md","candidate":"candidate/other.md"}],"questions":[],"summary":"Draft"}""")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.revisions.none { it.artifactId.value == "specs" && it.disposition == RecordDisposition.CURRENT })
    }
}

internal fun answeredQuestionsFixture(): AuthoringCliTestFixture {
    val fixture = approvedProposalFixture()
    val review = fixture.nextJson("add-cache")
    val id = fixture.outcomeString(review, "executionId")
    val result = fixture.root.resolve(".sdd/runtime/executions/$id/submitted.json")
    Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["proposal"],"operations":[],"questions":[],"summary":"No questions"}""")
    assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
    return fixture
}

internal fun completePlanningArtifact(fixture: AuthoringCliTestFixture, artifact: String, content: String) {
    val next = fixture.nextJson("add-cache")
    assertEquals("READY", fixture.outcomeType(next))
    assertEquals("openspec-artifact-author", fixture.outcomeString(next, "roleId"))
    val id = fixture.outcomeString(next, "executionId")
    val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
    Files.createDirectories(execution.resolve("candidate"))
    Files.writeString(execution.resolve("candidate/$artifact.md"), content)
    val result = execution.resolve("submitted.json")
    Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["$artifact"],"operations":[{"type":"WRITE","path":"$artifact.md","candidate":"candidate/$artifact.md"}],"questions":[],"summary":"Draft"}""")
    assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
}

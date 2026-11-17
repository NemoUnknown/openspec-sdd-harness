package dev.sdd.harness.cli

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CustomSchemaAuthoringAcceptanceTest {
    @Test
    fun `unmapped task ancestor joins planning approval after mapped requirement and design`() {
        val fixture = startFixture()
        fixture.openSpec.schemaNames.add("architecture-led")
        fixture.openSpec.customGraph = linkedMapOf(
            "intent" to emptySet(),
            "behavior-contract" to setOf("intent"),
            "risk-assessment" to setOf("behavior-contract"),
            "architecture" to setOf("risk-assessment"),
            "implementation-plan" to setOf("architecture", "behavior-contract"),
        )
        Files.createDirectories(fixture.root.resolve(".sdd"))
        Files.writeString(fixture.root.resolve(".sdd/authoring.json"),
            """{"formatVersion":1,"schemas":{"architecture-led":{"proposal":"intent","requirements":["behavior-contract"],"design":["architecture"],"tasks":"implementation-plan"}}}""")
        assertEquals(0, fixture.runWithInput("Need cache\n", "start", "add-cache", "--goal-stdin", "--schema", "architecture-led").exitCode)
        val explorer = fixture.nextJson("add-cache")
        val explorerId = fixture.outcomeString(explorer, "executionId")
        val explorerResult = fixture.root.resolve(".sdd/runtime/executions/$explorerId/submitted.json")
        Files.writeString(explorerResult, """{"executionId":"$explorerId","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
        assertEquals(0, fixture.run("submit", explorerId, fixture.root.relativize(explorerResult).toString()).exitCode)
        val proposal = fixture.nextJson("add-cache")
        assertEquals("proposal-author", fixture.outcomeString(proposal, "roleId"))
        val proposalId = fixture.outcomeString(proposal, "executionId")
        val proposalDir = fixture.root.resolve(".sdd/runtime/executions/$proposalId")
        Files.createDirectories(proposalDir.resolve("candidate"))
        Files.writeString(proposalDir.resolve("candidate/intent.md"), "## Why\n\nNeed cache.\n")
        val proposalResult = proposalDir.resolve("submitted.json")
        Files.writeString(proposalResult, """{"formatVersion":1,"executionId":"$proposalId","status":"COMPLETED","artifactIds":["intent"],"operations":[{"type":"WRITE","path":"intent.md","candidate":"candidate/intent.md"}],"questions":[],"summary":"Proposal"}""")
        assertEquals(0, fixture.run("submit", proposalId, fixture.root.relativize(proposalResult).toString()).exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
        val reviewer = fixture.nextJson("add-cache")
        val reviewId = fixture.outcomeString(reviewer, "executionId")
        val reviewResult = fixture.root.resolve(".sdd/runtime/executions/$reviewId/submitted.json")
        Files.writeString(reviewResult, """{"formatVersion":1,"executionId":"$reviewId","status":"COMPLETED","artifactIds":["intent"],"operations":[],"questions":[],"summary":"No questions"}""")
        assertEquals(0, fixture.run("submit", reviewId, fixture.root.relativize(reviewResult).toString()).exitCode)

        completePlanningArtifact(fixture, "behavior-contract", "## Requirement\n\nCache.\n")
        completePlanningArtifact(fixture, "risk-assessment", "## Risks\n\nInvalidation.\n")
        completePlanningArtifact(fixture, "architecture", "## Design\n\nCache.\n")
        val approval = fixture.nextJson("add-cache")
        assertEquals("planning-approved", fixture.outcomeString(approval, "checkpointId"))
        val paths = approval.getValue("outcome").jsonObject.getValue("subject").jsonArray.map { it.jsonObject.getValue("path").jsonPrimitive.content }
        assertEquals(listOf("architecture.md", "behavior-contract.md", "risk-assessment.md").map { "openspec/changes/add-cache/$it" }, paths)
    }
}

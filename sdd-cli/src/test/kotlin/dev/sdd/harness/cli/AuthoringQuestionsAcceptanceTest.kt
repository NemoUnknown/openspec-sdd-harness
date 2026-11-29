package dev.sdd.harness.cli

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import dev.sdd.harness.cli.application.AuthoringContext
import dev.sdd.harness.cli.application.questionRoundHash
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.AuthoringDecider
import dev.sdd.harness.core.authoring.AuthoringNext
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AuthoringQuestionsAcceptanceTest {
    @Test
    fun `approved proposal creates question review execution`() {
        val fixture = approvedProposalFixture()

        val ready = fixture.nextJson("add-cache")

        assertEquals("READY", fixture.outcomeType(ready))
        assertEquals("question-reviewer", fixture.outcomeString(ready, "roleId"))
    }

    @Test
    fun `question submission waits for exact file based answers`() {
        val fixture = approvedProposalFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val result = questionResult(fixture, id, """[{"id":"cache-scope","text":"Which endpoints?","rationale":"Changes cache policy","options":["Public GET","All GET"],"allowsFreeForm":false}]""", "NEEDS_USER_INPUT")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)

        val pending = fixture.nextJson("add-cache")
        assertEquals("NEEDS_USER_INPUT", fixture.outcomeType(pending))
        val roundId = fixture.outcomeString(pending, "roundId")
        val roundHash = fixture.outcomeString(pending, "roundHash")
        assertEquals(64, roundHash.length)
        assertTrue(fixture.run("next", "add-cache").output.contains("sdd answer add-cache --file <answers-file>"))
        assertEquals("cache-scope", pending.getValue("outcome").jsonObject.getValue("questions").jsonArray.single().jsonObject.getValue("id").jsonPrimitive.content)
        val answers = Files.createTempFile("sdd-answers-", ".json")
        Files.writeString(answers, """{"formatVersion":1,"roundId":"$roundId","roundHash":"$roundHash","answers":[{"questionId":"cache-scope","value":"Public GET"}]}""")
        val accepted = fixture.run("answer", "add-cache", "--file", answers.toString())
        assertEquals(0, accepted.exitCode, accepted.error + accepted.output)
        assertEquals("specs", nextArtifact(fixture).artifactId.value)
    }

    @Test
    fun `confirmed empty question round advances without an answer file`() {
        val fixture = approvedProposalFixture()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val result = questionResult(fixture, id, "[]", "COMPLETED")
        Files.writeString(result, Files.readString(result).replace("Review complete", "Which endpoints should be cached?"))
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertEquals("specs", nextArtifact(fixture).artifactId.value)
    }

    @Test
    fun `free form answer accepts bounded text`() {
        val fixture = approvedProposalFixture()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val questions = """[{"id":"rationale","text":"Why cache?","rationale":"Shapes design","options":[],"allowsFreeForm":true}]"""
        val result = questionResult(fixture, id, questions, "NEEDS_USER_INPUT")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        val pending = fixture.nextJson("add-cache")
        val answer = answerFile(answerJson(fixture.outcomeString(pending, "roundId"), fixture.outcomeString(pending, "roundHash"),
            """[{"questionId":"rationale","value":"Reduce repeated reads"}]"""))
        assertEquals(0, fixture.run("answer", "add-cache", "--file", answer.toString()).exitCode)
        assertEquals("specs", nextArtifact(fixture).artifactId.value)
    }

    @Test
    fun `answer rejects stale partial duplicate unknown and out of option sets`() {
        val (fixture, pending) = pendingQuestions(two = true)
        val id = fixture.outcomeString(pending, "roundId")
        val hash = fixture.outcomeString(pending, "roundHash")
        val cases = listOf(
            answerJson(id, "0".repeat(64), """[{"questionId":"cache-scope","value":"Public GET"},{"questionId":"ttl","value":"60"}]"""),
            answerJson(id, hash, """[{"questionId":"cache-scope","value":"Public GET"}]"""),
            answerJson(id, hash, """[{"questionId":"cache-scope","value":"Public GET"},{"questionId":"cache-scope","value":"All GET"}]"""),
            answerJson(id, hash, """[{"questionId":"cache-scope","value":"Public GET"},{"questionId":"other","value":"60"}]"""),
            answerJson(id, hash, """[{"questionId":"cache-scope","value":"Invalid"},{"questionId":"ttl","value":"60"}]"""),
        )
        cases.forEach { content ->
            val file = answerFile(content)
            assertEquals(1, fixture.run("answer", "add-cache", "--file", file.toString()).exitCode)
        }
        assertEquals("NEEDS_USER_INPUT", fixture.outcomeType(fixture.nextJson("add-cache")))
    }

    @Test
    fun `identical answers retry but changed answers conflict`() {
        val (fixture, pending) = pendingQuestions()
        val id = fixture.outcomeString(pending, "roundId")
        val hash = fixture.outcomeString(pending, "roundHash")
        val accepted = answerFile(answerJson(id, hash, """[{"questionId":"cache-scope","value":"Public GET"}]"""))
        assertEquals(0, fixture.run("answer", "add-cache", "--file", accepted.toString()).exitCode)
        assertEquals(0, fixture.run("answer", "add-cache", "--file", accepted.toString()).exitCode)
        val changed = answerFile(answerJson(id, hash, """[{"questionId":"cache-scope","value":"All GET"}]"""))
        assertEquals(1, fixture.run("answer", "add-cache", "--file", changed.toString()).exitCode)
        assertEquals("specs", nextArtifact(fixture).artifactId.value)
    }

    @Test
    fun `follow up round answers resume the interrupted artifact`() {
        val (fixture, _) = pendingQuestions()
        val changeId = ChangeId("add-cache")
        val store = FileAuthoringStore()
        val loaded = (store.load(fixture.root, changeId) as SddResult.Success).value!!
        val existing = loaded.state.questionRounds.single()
        val followUp = existing.copy(
            resumeArtifacts = listOf(AuthoringArtifactId("design")),
            requestedRevision = 2,
        ).let { it.copy(roundHash = questionRoundHash(it)) }
        assertTrue(store.save(fixture.root, loaded.state.copy(questionRounds = listOf(followUp))) is SddResult.Success)

        val answer = answerFile(answerJson(followUp.id.value, followUp.roundHash.value,
            """[{"questionId":"cache-scope","value":"Public GET"}]"""))
        assertEquals(0, fixture.run("answer", "add-cache", "--file", answer.toString()).exitCode)
        val state = (store.load(fixture.root, changeId) as SddResult.Success).value!!.state
        val plan = (AuthoringContext(fixture.openSpec).resolve(fixture.root, changeId, state) as SddResult.Success).value.plan
        assertEquals(
            AuthoringNext.ResumeAfterQuestions(followUp.id, listOf(AuthoringArtifactId("design")), 2),
            AuthoringDecider().decide(plan, state, true),
        )
    }

    @Test
    fun `answer file is bounded and cannot be inferred from summary`() {
        val (fixture, pending) = pendingQuestions()
        val id = fixture.outcomeString(pending, "roundId")
        val hash = fixture.outcomeString(pending, "roundHash")
        val oversized = answerFile("x".repeat(65_537))
        assertEquals(1, fixture.run("answer", "add-cache", "--file", oversized.toString()).exitCode)
        val malformed = answerFile("""{"formatVersion":"1","roundId":"$id","roundHash":"$hash","answers":[]}""")
        assertEquals(1, fixture.run("answer", "add-cache", "--file", malformed.toString()).exitCode)
        assertEquals(2, fixture.run("answer", "add-cache", "--inline", "Public GET").exitCode)
        assertEquals("NEEDS_USER_INPUT", fixture.outcomeType(fixture.nextJson("add-cache")))
    }

    @Test
    fun `invalid question envelopes cannot create a round`() {
        val fixture = approvedProposalFixture()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val question = """{"id":"same","text":"What?","rationale":"Needed","options":["A","B"],"allowsFreeForm":false}"""
        val duplicate = questionResult(fixture, id, "[$question,$question]", "NEEDS_USER_INPUT")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(duplicate).toString()).exitCode)
        val tooMany = questionResult(fixture, id, "[" + (1..33).joinToString(",") { n -> question.replace("same", "q-$n") } + "]", "NEEDS_USER_INPUT")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(tooMany).toString()).exitCode)
        val noTypedQuestions = questionResult(fixture, id, "[]", "NEEDS_USER_INPUT")
        assertEquals(1, fixture.run("submit", id, fixture.root.relativize(noTypedQuestions).toString()).exitCode)
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.questionRounds.isEmpty())
    }

    @Test
    fun `changed proposal invalidates pending answer`() {
        val (fixture, pending) = pendingQuestions()
        val id = fixture.outcomeString(pending, "roundId")
        val hash = fixture.outcomeString(pending, "roundHash")
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/proposal.md"), "Changed proposal\n")
        val file = answerFile(answerJson(id, hash, """[{"questionId":"cache-scope","value":"Public GET"}]"""))
        assertEquals(1, fixture.run("answer", "add-cache", "--file", file.toString()).exitCode)
        val next = fixture.nextJson("add-cache")
        assertEquals("APPROVAL_REQUIRED", fixture.outcomeType(next))
        assertEquals("proposal-approved", fixture.outcomeString(next, "checkpointId"))
        val state = (FileAuthoringStore().load(fixture.root, ChangeId("add-cache")) as SddResult.Success).value!!.state
        assertTrue(state.questionRounds.all { it.disposition == dev.sdd.harness.core.authoring.RecordDisposition.SUPERSEDED })
    }

    private fun pendingQuestions(two: Boolean = false): Pair<AuthoringCliTestFixture, kotlinx.serialization.json.JsonObject> {
        val fixture = approvedProposalFixture()
        val id = fixture.outcomeString(fixture.nextJson("add-cache"), "executionId")
        val second = if (two) """,{"id":"ttl","text":"TTL?","rationale":"Changes expiry","options":["60","120"],"allowsFreeForm":false}""" else ""
        val questions = """[{"id":"cache-scope","text":"Which endpoints?","rationale":"Changes cache policy","options":["Public GET","All GET"],"allowsFreeForm":false}$second]"""
        val result = questionResult(fixture, id, questions, "NEEDS_USER_INPUT")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        return fixture to fixture.nextJson("add-cache")
    }

    private fun answerJson(roundId: String, hash: String, answers: String): String =
        """{"formatVersion":1,"roundId":"$roundId","roundHash":"$hash","answers":$answers}"""

    private fun answerFile(content: String): java.nio.file.Path = Files.createTempFile("sdd-answers-", ".json")
        .also { Files.writeString(it, content) }

    private fun questionResult(fixture: AuthoringCliTestFixture, id: String, questions: String, status: String): java.nio.file.Path {
        val file = fixture.root.resolve(".sdd/runtime/executions/$id/submitted.json")
        Files.writeString(file, """{"formatVersion":1,"executionId":"$id","status":"$status","artifactIds":["proposal"],"operations":[],"questions":$questions,"summary":"Review complete"}""")
        return file
    }

    private fun nextArtifact(fixture: AuthoringCliTestFixture): AuthoringNext.ExecuteArtifact {
        val changeId = ChangeId("add-cache")
        val state = (FileAuthoringStore().load(fixture.root, changeId) as SddResult.Success).value!!.state
        val plan = (AuthoringContext(fixture.openSpec).resolve(fixture.root, changeId, state) as SddResult.Success).value.plan
        return AuthoringDecider().decide(plan, state, true) as AuthoringNext.ExecuteArtifact
    }
}

internal fun approvedProposalFixture(): AuthoringCliTestFixture {
    val fixture = startFixture()
    assertEquals(0, fixture.runWithInput("Need cache\n", "start", "add-cache", "--goal-stdin").exitCode)
    val exploration = fixture.nextJson("add-cache")
    val explorationId = fixture.outcomeString(exploration, "executionId")
    val explorationFile = fixture.root.resolve(".sdd/runtime/executions/$explorationId/submitted.json")
    Files.writeString(explorationFile, """{"executionId":"$explorationId","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":[]}""")
    assertEquals(0, fixture.run("submit", explorationId, fixture.root.relativize(explorationFile).toString()).exitCode)
    val proposal = fixture.nextJson("add-cache")
    val proposalId = fixture.outcomeString(proposal, "executionId")
    val execution = fixture.root.resolve(".sdd/runtime/executions/$proposalId")
    Files.createDirectories(execution.resolve("candidate"))
    Files.writeString(execution.resolve("candidate/proposal.md"), "## Why\n\nNeed cache.\n")
    val proposalFile = execution.resolve("submitted.json")
    Files.writeString(proposalFile, """{"formatVersion":1,"executionId":"$proposalId","status":"COMPLETED","artifactIds":["proposal"],"operations":[{"type":"WRITE","path":"proposal.md","candidate":"candidate/proposal.md"}],"questions":[],"summary":"Draft"}""")
    assertEquals(0, fixture.run("submit", proposalId, fixture.root.relativize(proposalFile).toString()).exitCode)
    assertEquals(0, fixture.run("approve", "add-cache", "proposal-approved").exitCode)
    return fixture
}

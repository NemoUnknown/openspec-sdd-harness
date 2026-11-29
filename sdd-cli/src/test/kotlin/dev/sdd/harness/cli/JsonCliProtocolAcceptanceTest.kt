package dev.sdd.harness.cli

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.local.SddFeatureContract
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class JsonCliProtocolAcceptanceTest {
    @Test
    fun `JSON next reports a portable ready execution without creating its result candidate`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"READY","changeId":"sample-change","executionId":"exec-0001","roleId":"project-explorer","executionDirectory":".sdd/runtime/executions/exec-0001","resultCandidate":".sdd/runtime/outbox/exec-0001.json","reused":false}}
                """,
            ),
            response,
        )
        assertFalse(fixture.root.resolve(".sdd/runtime/outbox/exec-0001.json").exists())
    }

    @Test
    fun `JSON status is a complete read-only workflow snapshot`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "status", fixture.changeId.value).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"status","ok":true,"outcome":{"type":"STATUS","changeId":"sample-change","workflowId":"feature","workflowVersion":"1","stageId":"project-exploration","activeExecutionId":null,"lastExecutionId":null,"gate":null,"next":{"type":"READY","roleId":"project-explorer"}}}
                """,
            ),
            response,
        )
        assertEquals(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON submit reports a satisfied gate with a complete accepted outcome`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val resultFile = writeResult(fixture, RoleResultStatus.COMPLETED)

        val response = fixture.run(
            "--format",
            "json",
            "submit",
            "exec-0001",
            fixture.root.relativize(resultFile).toString(),
        ).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":true,"outcome":{"type":"ACCEPTED","executionId":"exec-0001","resultHash":"${sha256(Files.readAllBytes(resultFile))}","gate":{"id":"project-context-valid","decision":"SATISFIED","reasons":[]}}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON submit reports blocked reasons in their stable enum order`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("before\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve("tracked.txt").writeText("after\n")
        val resultFile = writeResult(fixture, RoleResultStatus.BLOCKED, listOf("Need a decision"))

        val response = fixture.run(
            "--format",
            "json",
            "submit",
            "exec-0001",
            fixture.root.relativize(resultFile).toString(),
        ).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":true,"outcome":{"type":"ACCEPTED","executionId":"exec-0001","resultHash":"${sha256(Files.readAllBytes(resultFile))}","gate":{"id":"project-context-valid","decision":"BLOCKED","reasons":["ROLE_NOT_COMPLETED","STALE_REPOSITORY","UNRESOLVED_USER_INTENT"]}}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON doctor reports only portable stable integration diagnostics without mutation`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "doctor").jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"doctor","ok":true,"outcome":{"type":"DOCTOR","integrationFormatVersion":1,"generatorVersion":"1","harnessCommandStatus":"MISSING_FROM_PATH","providers":[{"id":"claude-code","configured":true,"detectionStatus":"AVAILABLE","version":"1.2.3"},{"id":"qwen-code","configured":true,"detectionStatus":"AVAILABLE","version":"1.2.3"}],"openspec":{"status":"AVAILABLE","capabilities":["instructions-json","new-change-json","schemas-json","status-json","validate-json"]},"drift":[],"correctiveCommand":"sdd init --check"}}
                """,
            ),
            response,
        )
        assertFalse(response.toString().contains(fixture.root.toString()))
        assertEquals(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON doctor excludes raw successful probe output from provider diagnostics`() {
        val executablePathMarker = "/private/agent-bin/fixture"
        val secretMarker = "token=not-for-diagnostics"
        val rawProbeOutput = """
            fixture 1.2.3
            $executablePathMarker
            provider startup noise
            $secretMarker
        """.trimIndent() + "\n"
        val fixture = CliTestFixture.create(detectedAgentVersionOutput = rawProbeOutput)
        assertEquals(0, fixture.run("init").exitCode)

        val response = fixture.run("--format", "json", "doctor").jsonResponse()
        val providers = response.getValue("outcome") as JsonObject
        val version = ((providers.getValue("providers") as kotlinx.serialization.json.JsonArray)[0] as JsonObject)
            .getValue("version")
            .toString()

        assertEquals("\"1.2.3\"", version)
        assertFalse(response.toString().contains("fixture"), response.toString())
        assertFalse(response.toString().contains(executablePathMarker), response.toString())
        assertFalse(response.toString().contains(secretMarker), response.toString())
    }

    @Test
    fun `JSON doctor reports a blank manifest provider id as one portable data failure without mutation`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val manifest = fixture.root.resolve(".sdd/agent-integration.json")
        Files.writeString(
            manifest,
            Files.readString(manifest).replace("\"id\": \"claude-code\"", "\"id\": \"   \""),
        )
        val beforeDoctor = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "doctor").jsonResponse(expectedExitCode = 1)

        assertEquals(1, response.getValue("formatVersion").toString().toInt())
        assertEquals("\"doctor\"", response.getValue("command").toString())
        assertEquals("false", response.getValue("ok").toString())
        val failure = response.getValue("failure") as JsonObject
        assertEquals("\"INTEGRATION_DATA_INVALID\"", failure.getValue("code").toString())
        assertFalse(response.toString().contains("   "))
        assertFalse(response.toString().contains("Exception"))
        assertEquals(beforeDoctor, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON doctor redacts raw invalid manifest paths from data failures`() {
        val marker = "credential-marker-should-not-escape"
        listOf(
            "./$marker/skill.md",
            ".sdd/skills/../../$marker/skill.md",
        ).forEach { rawPath ->
            val fixture = CliTestFixture.create()
            assertEquals(0, fixture.run("init").exitCode)
            val manifest = fixture.root.resolve(".sdd/agent-integration.json")
            Files.writeString(
                manifest,
                Files.readString(manifest).replaceFirst(".sdd/skills/sdd-feature.md", rawPath),
            )
            val beforeDoctor = snapshotRepository(fixture.root)

            val response = fixture.run("--format", "json", "doctor").jsonResponse(expectedExitCode = 1)

            val failure = response.getValue("failure") as JsonObject
            assertEquals("\"INTEGRATION_DATA_INVALID\"", failure.getValue("code").toString())
            assertFalse(response.toString().contains(rawPath), response.toString())
            assertFalse(response.toString().contains(marker), response.toString())
            assertFalse(response.toString().contains(fixture.root.toString()), response.toString())
            assertFalse(response.toString().contains("Exception"), response.toString())
            assertFalse(Regex("""\bat\s+\S+\(""").containsMatchIn(response.toString()), response.toString())
            assertEquals(beforeDoctor, snapshotRepository(fixture.root))
        }
    }

    @Test
    fun `JSON next serializes a missing OpenSpec change as a domain failure`() {
        val fixture = CliTestFixture.create()
        fixture.proposal.deleteExisting()
        fixture.proposal.parent.deleteExisting()

        val response = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse(expectedExitCode = 1)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"next","ok":false,"failure":{"code":"CHANGE_NOT_FOUND","message":"OpenSpec change 'sample-change' was not found"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON submit serializes an invalid execution identifier as a domain failure`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "submit", "../../outside", "result.json")
            .jsonResponse(expectedExitCode = 1)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":false,"failure":{"code":"INVALID_IDENTIFIER","message":"Invalid runtime identifier: ../../outside"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON status usage is a machine-readable usage failure`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "status").jsonResponse(expectedExitCode = 2)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"status","ok":false,"failure":{"code":"USAGE_ERROR","message":"Usage: sdd status <change-id>"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON init variants are rejected as non-protocol usage without mutation`() {
        listOf(
            listOf("init"),
            listOf("init", "--check"),
            listOf("init", "--force"),
        ).forEach { initArguments ->
            val fixture = CliTestFixture.create()
            val before = snapshotRepository(fixture.root)

            val response = fixture.run("--format", "json", *initArguments.toTypedArray())
                .jsonResponse(expectedExitCode = 2)

            assertEquals("1", response.getValue("formatVersion").toString())
            assertEquals("\"init\"", response.getValue("command").toString())
            assertEquals("false", response.getValue("ok").toString())
            val failure = response.getValue("failure") as JsonObject
            assertEquals("\"USAGE_ERROR\"", failure.getValue("code").toString())
            assertTrue(failure.getValue("message").toString().contains("--format json"))
            assertEquals(before, snapshotRepository(fixture.root))
        }
    }

    @Test
    fun `unsupported output formats retain the existing human usage route`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("--format", "yaml", "status", fixture.changeId.value)

        assertEquals(2, result.exitCode)
        assertEquals("", result.output)
        assertEquals(
            "Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>\n",
            result.error,
        )
    }

    @Test
    fun `generated native skill requires rejection of unknown JSON response versions`() {
        val contract = SddFeatureContract.render().content.decodeToString()

        assertTrue(contract.contains("- An unsupported response format version."), contract)
    }

    @Test
    fun `JSON proposal approval names exact bindings and user commands`() {
        val fixture = approvedProposalFixture()
        val store = FileAuthoringStore()
        val changeId = ChangeId("add-cache")
        val state = (store.load(fixture.root, changeId) as SddResult.Success).value!!.state
        assertEquals(SddResult.Success(Unit), store.save(fixture.root, state.copy(decisions = emptyList())))

        val approval = fixture.run("--format", "json", "next", "add-cache").jsonResponse()

        assertEquals(jsonObject("""
            {"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"APPROVAL_REQUIRED","changeId":"add-cache","checkpointId":"proposal-approved","bindings":[{"path":"proposal.md","hash":"a931792dd51c8f5e5f370fcdc988b78afd037679ffff8285a1e5b880dfd93c26"}],"approveCommand":"sdd approve add-cache proposal-approved","rejectCommand":"sdd reject add-cache proposal-approved --feedback-file feedback.md"}}
        """), approval)
    }

    @Test
    fun `JSON status projects current authoring approval without mutation`() {
        val fixture = approvedProposalFixture()
        val store = FileAuthoringStore()
        val changeId = ChangeId("add-cache")
        val state = (store.load(fixture.root, changeId) as SddResult.Success).value!!.state
        assertEquals(SddResult.Success(Unit), store.save(fixture.root, state.copy(decisions = emptyList())))
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "status", "add-cache").jsonResponse()

        val next = response.getValue("outcome").jsonObject.getValue("next").jsonObject
        assertEquals("APPROVAL_REQUIRED", next.getValue("type").toString().trim('"'))
        assertEquals("proposal-approved", next.getValue("checkpointId").toString().trim('"'))
        assertSnapshotUnchanged(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON status does not present approval after unrelated source drift`() {
        val fixture = approvedProposalFixture()
        val store = FileAuthoringStore()
        val changeId = ChangeId("add-cache")
        val state = (store.load(fixture.root, changeId) as SddResult.Success).value!!.state
        assertEquals(SddResult.Success(Unit), store.save(fixture.root, state.copy(decisions = emptyList())))
        Files.writeString(fixture.root.resolve("tracked.txt"), "Changed after proposal\n")
        val before = snapshotRepository(fixture.root)

        val result = fixture.run("--format", "json", "status", "add-cache")

        assertEquals(1, result.exitCode, result.output)
        val failure = Json.parseToJsonElement(result.output).jsonObject.getValue("failure").jsonObject
        assertEquals("APPROVAL_STALE", failure.getValue("code").jsonPrimitive.content)
        assertSnapshotUnchanged(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON doctor reports missing OpenSpec capabilities without probing changes`() {
        val fixture = startFixture()
        fixture.openSpec.available = false
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "doctor").jsonResponse()

        assertEquals(jsonObject("""{"status":"MISSING","capabilities":[]}"""),
            response.getValue("outcome").jsonObject.getValue("openspec"))
        assertEquals(0, fixture.openSpec.createCalls)
        assertEquals(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON start and approval decisions have stable envelopes`() {
        val fresh = startFixture()
        val started = fresh.runWithInput("Need cache\n", "--format", "json", "start", "add-cache", "--goal-stdin").jsonResponse()
        assertEquals(jsonObject("""{"formatVersion":1,"command":"start","ok":true,"outcome":{"type":"STARTED","changeId":"add-cache","schemaName":"spec-driven","recovered":false}}"""), started)

        val approved = approvedProposalFixture()
        val approvedResponse = approved.run("--format", "json", "approve", "add-cache", "proposal-approved").jsonResponse()
        assertEquals(jsonObject("""{"formatVersion":1,"command":"approve","ok":true,"outcome":{"type":"APPROVED","changeId":"add-cache","checkpointId":"proposal-approved"}}"""), approvedResponse)

        val rejected = approvedProposalFixture()
        val store = FileAuthoringStore()
        val changeId = ChangeId("add-cache")
        val state = (store.load(rejected.root, changeId) as SddResult.Success).value!!.state
        assertEquals(SddResult.Success(Unit), store.save(rejected.root, state.copy(decisions = emptyList())))
        val feedback = Files.createTempFile("sdd-protocol-feedback-", ".md")
        Files.writeString(feedback, "Clarify the cache scope\n")
        val rejectedResponse = rejected.run("--format", "json", "reject", "add-cache", "proposal-approved", "--feedback-file", feedback.toString()).jsonResponse()
        assertEquals(jsonObject("""{"formatVersion":1,"command":"reject","ok":true,"outcome":{"type":"REJECTED","changeId":"add-cache","checkpointId":"proposal-approved"}}"""), rejectedResponse)
    }

    @Test
    fun `JSON question pause answer and status agree on round identity`() {
        val fixture = approvedProposalFixture()
        val review = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(review, "executionId")
        val result = fixture.root.resolve(".sdd/runtime/executions/$id/submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"NEEDS_USER_INPUT","artifactIds":["proposal"],"operations":[],"questions":[{"id":"scope","text":"Which reads?","rationale":"Scope matters","options":["Public","All"],"allowsFreeForm":false}],"summary":"Question"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        val pending = fixture.run("--format", "json", "next", "add-cache").jsonResponse()
        val outcome = pending.getValue("outcome").jsonObject
        val hash = outcome.getValue("roundHash").jsonPrimitive.content
        assertEquals(jsonObject("""{"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"NEEDS_USER_INPUT","changeId":"add-cache","roundId":"questions-0001","roundHash":"$hash","answerSchemaVersion":1,"answerCommand":"sdd answer add-cache --file <answers-file>","questions":[{"id":"scope","text":"Which reads?","rationale":"Scope matters","options":["Public","All"],"allowsFreeForm":false}]}}"""), pending)
        val status = fixture.run("--format", "json", "status", "add-cache").jsonResponse()
        assertEquals(outcome, status.getValue("outcome").jsonObject.getValue("next"))
        val answers = Files.createTempFile("sdd-protocol-answers-", ".json")
        Files.writeString(answers, """{"formatVersion":1,"roundId":"questions-0001","roundHash":"$hash","answers":[{"questionId":"scope","value":"Public"}]}""")
        val recorded = fixture.run("--format", "json", "answer", "add-cache", "--file", answers.toString()).jsonResponse()
        assertEquals(jsonObject("""{"formatVersion":1,"command":"answer","ok":true,"outcome":{"type":"ANSWERS_RECORDED","changeId":"add-cache","roundId":"questions-0001","roundHash":"$hash"}}"""), recorded)
    }

    @Test
    fun `JSON delivery has exact approved bindings and no implementation action`() {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val directory = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(directory.resolve("candidate"))
        Files.writeString(directory.resolve("candidate/tasks.md"), "Tasks\n")
        val result = directory.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["tasks"],"operations":[{"type":"WRITE","path":"tasks.md","candidate":"candidate/tasks.md"}],"questions":[],"summary":"Tasks"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "tasks-approved").exitCode)
        val change = fixture.root.resolve("openspec/changes/add-cache")
        fun binding(name: String): String = """{"path":"openspec/changes/add-cache/$name.md","hash":"${sha256(Files.readAllBytes(change.resolve("$name.md")))}"}"""
        val proposal = binding("proposal")
        val design = binding("design")
        val specs = binding("specs")
        val tasks = binding("tasks")

        val response = fixture.run("--format", "json", "next", "add-cache").jsonResponse()

        assertEquals(jsonObject("""{"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"READY_FOR_DELIVERY","changeId":"add-cache","checkpoints":[{"checkpointId":"proposal-approved","subject":[$proposal]},{"checkpointId":"planning-approved","subject":[$design,$specs]},{"checkpointId":"tasks-approved","subject":[$design,$specs,$tasks]}]}}"""), response)
        assertFalse(response.toString().contains("implementationCommand"))
    }

    private fun CliRun.jsonResponse(expectedExitCode: Int = 0): JsonObject {
        assertEquals(expectedExitCode, exitCode)
        assertEquals("", error)
        assertTrue(output.endsWith("\n"), "JSON response must terminate with one newline: $output")
        assertFalse(output.endsWith("\n\n"), "JSON response must have exactly one trailing newline: $output")
        assertFalse(output.endsWith("\r\n"), "JSON response must use a normalized newline: $output")
        return assertNotNull(
            runCatching { Json.parseToJsonElement(output.dropLast(1)) as? JsonObject }.getOrNull(),
            "stdout must contain one JSON object: $output",
        )
    }

    private fun jsonObject(source: String): JsonObject =
        Json.parseToJsonElement(source.trim()) as JsonObject

    private fun assertSnapshotUnchanged(before: List<RepositoryEntry>, after: List<RepositoryEntry>) {
        val left = before.associateBy { it.relativePath }
        val right = after.associateBy { it.relativePath }
        val changed = (left.keys + right.keys).filter { left[it] != right[it] }.sorted()
        assertEquals(emptyList(), changed, "Changed paths")
    }

    private fun writeResult(
        fixture: CliTestFixture,
        status: RoleResultStatus,
        userIntentGaps: List<String> = emptyList(),
    ): Path {
        val gaps = userIntentGaps.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val result = fixture.root.resolve(".sdd/runtime/executions/exec-0001/submitted.json")
        result.parent.createDirectories()
        result.writeText(
            """{"executionId":"exec-0001","status":"${status.name}","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":$gaps}""",
        )
        return result
    }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun snapshotRepository(root: Path): List<RepositoryEntry> {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        return Files.walk(root).use { entries ->
            entries
                .filter { it != root }
                .map { path ->
                    val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    RepositoryEntry(
                        relativePath = root.relativize(path).toString(),
                        kind = when {
                            attributes.isSymbolicLink -> "SYMLINK"
                            attributes.isDirectory -> "DIRECTORY"
                            attributes.isRegularFile -> "REGULAR"
                            else -> "OTHER"
                        },
                        bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                        symlinkTarget = if (attributes.isSymbolicLink) Files.readSymbolicLink(path).toString() else null,
                        modifiedMillis = attributes.lastModifiedTime().toMillis(),
                    )
                }
                .toList()
                .sortedBy(RepositoryEntry::relativePath)
        }
    }

    private data class RepositoryEntry(
        val relativePath: String,
        val kind: String,
        val bytes: List<Byte>?,
        val symlinkTarget: String?,
        val modifiedMillis: Long,
    )
}

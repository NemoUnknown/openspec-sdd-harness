package dev.sdd.harness.cli

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.cli.application.FeatureWorkflow
import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateBlockReason
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.CompletedAction
import dev.sdd.harness.openspec.ChangeBundle
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SubmissionWorkflowAcceptanceTest {
    @Test
    fun `mutable manifest cannot rebind the authoritative persisted attempt fingerprint`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
        val stateBefore = stateFile.readBytes()
        val fingerprintBefore = fixture.state().attempts.single().fingerprint

        fixture.root.resolve("tracked.txt").writeText("mutated repository bytes\n")
        fixture.proposal.writeText("# Proposal\n\nMutated OpenSpec bytes.\n")
        val currentRevision = assertSuccess(ProcessGitRevisionSource().capture(fixture.root))
        val currentInputs = assertSuccess(FileOpenSpecChangeSource().load(fixture.root, fixture.changeId))
            .artifacts
            .map { EvidenceInput(it.path.joinToString("/"), it.hash) }
            .sortedBy(EvidenceInput::path)
        rewriteManifestBinding(fixture, currentRevision.commitId, currentRevision.changedPaths, currentRevision.snapshotHash, currentInputs)
        val submitted = writeResult(fixture)

        val result = submit(fixture, submitted)

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.RUNTIME_CONFLICT}:"), result.error)
        assertEquals("", result.output)
        assertContentEquals(stateBefore, stateFile.readBytes())
        assertEquals(fingerprintBefore, fixture.state().attempts.single().fingerprint)
        assertEquals(AttemptDisposition.ACTIVE, fixture.state().attempts.single().disposition)
        assertTrue(fixture.state().decisionState.completedActions.isEmpty())
        assertTrue(fixture.state().decisionState.satisfiedGates.isEmpty())
        assertEquals(0, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0001/submission.json").exists())
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0001/result.json").exists())
    }

    @Test
    fun `fresh completed submission persists artifact evidence and completed workflow state`() {
        val fixture = CliTestFixture.create()
        fixture.proposal.parent.resolve("design.md").writeText("# Design\n\nReuse existing code.\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val submitted = writeResult(fixture)
        val expectedResultHash = sha256(submitted.readBytes())
        val manifest = manifest(fixture)

        val result = submit(fixture, submitted)

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertEquals(
            "Accepted exec-0001: $expectedResultHash\nGate project-context-valid: SATISFIED\n",
            result.output,
        )
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(1, recordCount(fixture, "evidence"))

        val state = fixture.state()
        assertEquals(
            setOf(CompletedAction(FeatureWorkflow.stageId, 0)),
            state.decisionState.completedActions,
        )
        assertEquals(setOf(FeatureWorkflow.gateId), state.decisionState.satisfiedGates)
        assertEquals(AttemptDisposition.SATISFIED, state.attempts.single().disposition)

        val artifact = runtimeJson(fixture, "artifacts/project-context-exec-0001.json")
        assertEquals("project-context-exec-0001", artifact.getValue("id").jsonPrimitive.content)
        assertEquals("project-context", artifact.getValue("type").jsonPrimitive.content)
        assertEquals(expectedResultHash, artifact.getValue("hash").jsonPrimitive.content)
        assertEquals("exec-0001", artifact.getValue("producedBy").jsonPrimitive.content)

        val evidence = runtimeJson(fixture, "evidence/project-context-valid-exec-0001.json")
        assertEquals("project-context-valid-exec-0001", evidence.getValue("id").jsonPrimitive.content)
        assertEquals("project-context-valid", evidence.getValue("gateId").jsonPrimitive.content)
        assertEquals("project-context-exec-0001", evidence.getValue("artifactId").jsonPrimitive.content)
        assertEquals(expectedResultHash, evidence.getValue("artifactHash").jsonPrimitive.content)
        assertEquals("exec-0001", evidence.getValue("executionId").jsonPrimitive.content)
        val receipt = runtimeJson(fixture, "executions/exec-0001/submission.json")
        assertEquals(receipt.getValue("acceptedAt").jsonPrimitive.content, artifact.getValue("createdAt").jsonPrimitive.content)
        assertEquals(receipt.getValue("acceptedAt").jsonPrimitive.content, evidence.getValue("createdAt").jsonPrimitive.content)
        val binding = evidence.getValue("binding").jsonObject
        assertEquals("feature", binding.getValue("workflowId").jsonPrimitive.content)
        assertEquals(manifest.getValue("workflowVersion").jsonPrimitive.content, binding.getValue("workflowVersion").jsonPrimitive.content)
        val output = manifest.getValue("output").jsonObject
        assertEquals(output.getValue("schemaId").jsonPrimitive.content, binding.getValue("outputSchemaId").jsonPrimitive.content)
        assertEquals(output.getValue("schemaHash").jsonPrimitive.content, binding.getValue("outputSchemaHash").jsonPrimitive.content)
        val revision = manifest.getValue("revision").jsonObject
        assertEquals(fixture.project.headCommit, binding.getValue("repositoryCommitId").jsonPrimitive.content)
        assertEquals(revision.getValue("snapshotHash").jsonPrimitive.content, binding.getValue("repositorySnapshotHash").jsonPrimitive.content)
        assertEquals(
            listOf(
                "design.md" to sha256("# Design\n\nReuse existing code.\n".encodeToByteArray()),
                "proposal.md" to sha256("# Proposal\n\nExplore the project.\n".encodeToByteArray()),
            ),
            binding.getValue("openSpecInputs").jsonArray.map {
                it.jsonObject.getValue("path").jsonPrimitive.content to
                    it.jsonObject.getValue("hash").jsonPrimitive.content
            },
        )

        val completed = fixture.run("next", fixture.changeId.value)
        assertEquals(0, completed.exitCode)
        assertEquals("Workflow feature: complete\n", completed.output)
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0002").exists())
    }

    @Test
    fun `every non completed role status is accepted as artifact but blocks completion`() {
        RoleResultStatus.entries.filterNot { it == RoleResultStatus.COMPLETED }.forEach { status ->
            val fixture = CliTestFixture.create()
            assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
            val result = submit(fixture, writeResult(fixture, status))

            assertEquals(0, result.exitCode, "status=$status error=${result.error}")
            assertTrue(result.output.contains("Gate project-context-valid: BLOCKED (ROLE_NOT_COMPLETED)"), "status=$status output=${result.output}")
            assertEquals(1, recordCount(fixture, "artifacts"), "status=$status")
            assertEquals(0, recordCount(fixture, "evidence"), "status=$status")
            val state = fixture.state()
            assertTrue(state.decisionState.completedActions.isEmpty(), "status=$status")
            assertEquals(setOf(GateBlockReason.ROLE_NOT_COMPLETED), state.latestGateEvaluation?.reasons, "status=$status")
            assertEquals(AttemptDisposition.BLOCKED, state.attempts.single().disposition, "status=$status")
        }
    }

    @Test
    fun `completed result with unresolved user intent blocks without evidence`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)

        val result = submit(fixture, writeResult(fixture, gaps = listOf("Need a decision")))

        assertBlocked(fixture, result, GateBlockReason.UNRESOLVED_USER_INTENT)
    }

    @Test
    fun `manifest workflow version mismatch blocks without evidence`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        mutateManifest(fixture) { it.replace("\"workflowVersion\": \"1\"", "\"workflowVersion\": \"2\"") }

        val result = submit(fixture, writeResult(fixture))

        assertBlocked(fixture, result, GateBlockReason.WORKFLOW_VERSION_MISMATCH)
    }

    @Test
    fun `manifest output schema id mismatch blocks without evidence`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        mutateManifest(fixture) { it.replace("\"schemaId\": \"project-context-v1\"", "\"schemaId\": \"another-schema\"") }

        val result = submit(fixture, writeResult(fixture))

        assertBlocked(fixture, result, GateBlockReason.OUTPUT_SCHEMA_MISMATCH)
    }

    @Test
    fun `manifest output schema hash mismatch blocks without evidence`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        mutateManifest(fixture) { content ->
            content.replace(Regex("\"schemaHash\": \"[0-9a-f]{64}\""), "\"schemaHash\": \"${"0".repeat(64)}\"")
        }

        val result = submit(fixture, writeResult(fixture))

        assertBlocked(fixture, result, GateBlockReason.OUTPUT_SCHEMA_MISMATCH)
    }

    @Test
    fun `content change at same already dirty repository path blocks as stale repository`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("dirty version one\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve("tracked.txt").writeText("dirty version two\n")

        val result = submit(fixture, writeResult(fixture))

        assertBlocked(fixture, result, GateBlockReason.STALE_REPOSITORY)
    }

    @Test
    fun `changed OpenSpec artifact blocks as stale OpenSpec`() {
        assertStaleOpenSpec { fixture -> fixture.proposal.writeText("# Changed proposal\n") }
    }

    @Test
    fun `added OpenSpec artifact blocks as stale OpenSpec`() {
        assertStaleOpenSpec { fixture -> fixture.proposal.parent.resolve("design.md").writeText("# New design\n") }
    }

    @Test
    fun `renamed OpenSpec artifact blocks as stale OpenSpec`() {
        assertStaleOpenSpec { fixture ->
            Files.move(fixture.proposal, fixture.proposal.resolveSibling("renamed.md"), StandardCopyOption.ATOMIC_MOVE)
        }
    }

    @Test
    fun `deleted OpenSpec artifact blocks as stale OpenSpec`() {
        assertStaleOpenSpec { fixture -> fixture.proposal.deleteExisting() }
    }

    @Test
    fun `deleted complete OpenSpec change is accepted as artifact and blocks as stale OpenSpec`() {
        assertStaleOpenSpec { fixture -> deleteTree(fixture.proposal.parent) }
    }

    @Test
    fun `identical resubmission reconstructs deleted state without rewriting immutable records`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val submitted = writeResult(fixture)
        assertEquals(0, submit(fixture, submitted).exitCode)
        val receipt = fixture.root.resolve(".sdd/runtime/executions/exec-0001/submission.json")
        val artifact = fixture.root.resolve(".sdd/runtime/artifacts/project-context-exec-0001.json")
        val evidence = fixture.root.resolve(".sdd/runtime/evidence/project-context-valid-exec-0001.json")
        val snapshots = listOf(receipt, artifact, evidence).associateWith { it.readBytes() to it.getLastModifiedTime() }
        fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json").deleteExisting()

        val recovered = submit(fixture, submitted)

        assertEquals(0, recovered.exitCode)
        assertTrue(recovered.output.contains("Gate project-context-valid: SATISFIED"))
        snapshots.forEach { (path, snapshot) ->
            assertContentEquals(snapshot.first, path.readBytes(), path.toString())
            assertEquals(snapshot.second, path.getLastModifiedTime(), path.toString())
        }
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(1, recordCount(fixture, "evidence"))
        assertEquals(AttemptDisposition.SATISFIED, fixture.state().attempts.single().disposition)
    }

    @Test
    fun `superseded execution is rejected before publishing records or mutating current state`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.proposal.writeText("# Proposal\n\nChanged input.\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.proposal.writeText("# Proposal\n\nExplore the project.\n")
        val submitted = writeResult(fixture, executionId = ExecutionId("exec-0001"))
        val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
        val stateBefore = stateFile.readBytes()
        val modifiedBefore = stateFile.getLastModifiedTime()

        val result = submit(fixture, submitted, ExecutionId("exec-0001"))

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.RUNTIME_CONFLICT}:"), result.error)
        assertEquals("", result.output)
        assertContentEquals(stateBefore, stateFile.readBytes())
        assertEquals(modifiedBefore, stateFile.getLastModifiedTime())
        assertEquals(0, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0001/submission.json").exists())
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0001/result.json").exists())
        val state = fixture.state()
        assertEquals(ExecutionId("exec-0002"), state.activeExecutionId)
        assertEquals(
            listOf(AttemptDisposition.SUPERSEDED, AttemptDisposition.ACTIVE),
            state.attempts.map { it.disposition },
        )
    }

    @Test
    fun `older terminal retry cannot replace the completed latest gate evaluation`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val firstSubmitted = writeResult(fixture, RoleResultStatus.BLOCKED, executionId = ExecutionId("exec-0001"))
        assertEquals(0, submit(fixture, firstSubmitted, ExecutionId("exec-0001")).exitCode)
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val secondSubmitted = writeResult(fixture, executionId = ExecutionId("exec-0002"))
        assertEquals(0, submit(fixture, secondSubmitted, ExecutionId("exec-0002")).exitCode)
        val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
        val immutablePaths = listOf(
            fixture.root.resolve(".sdd/runtime/executions/exec-0001/submission.json"),
            fixture.root.resolve(".sdd/runtime/executions/exec-0001/result.json"),
            fixture.root.resolve(".sdd/runtime/artifacts/project-context-exec-0001.json"),
            fixture.root.resolve(".sdd/runtime/artifacts/project-context-exec-0002.json"),
            fixture.root.resolve(".sdd/runtime/evidence/project-context-valid-exec-0002.json"),
        )
        val snapshots = (listOf(stateFile) + immutablePaths).associateWith {
            it.readBytes() to it.getLastModifiedTime()
        }

        val result = submit(fixture, firstSubmitted, ExecutionId("exec-0001"))

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.RUNTIME_CONFLICT}:"), result.error)
        assertEquals("", result.output)
        snapshots.forEach { (path, snapshot) ->
            assertContentEquals(snapshot.first, path.readBytes(), path.toString())
            assertEquals(snapshot.second, path.getLastModifiedTime(), path.toString())
        }
        assertEquals(2, recordCount(fixture, "artifacts"))
        assertEquals(1, recordCount(fixture, "evidence"))
        assertFalse(fixture.root.resolve(".sdd/runtime/evidence/project-context-valid-exec-0001.json").exists())
        val state = fixture.state()
        assertEquals(GateDecision.SATISFIED, state.latestGateEvaluation?.decision)
        assertEquals(ExecutionId("exec-0002"), state.attempts.last().executionId)
        assertEquals(AttemptDisposition.SATISFIED, state.attempts.last().disposition)
        assertEquals(setOf(CompletedAction(FeatureWorkflow.stageId, 0)), state.decisionState.completedActions)
    }

    @Test
    fun `identical retry of the latest terminal attempt remains accepted`() {
        listOf(RoleResultStatus.BLOCKED, RoleResultStatus.COMPLETED).forEach { status ->
            val fixture = CliTestFixture.create()
            assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
            val submitted = writeResult(fixture, status)
            assertEquals(0, submit(fixture, submitted).exitCode)
            val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
            val artifactFile = fixture.root.resolve(".sdd/runtime/artifacts/project-context-exec-0001.json")
            val stateBefore = stateFile.readBytes()
            val artifactBefore = artifactFile.readBytes() to artifactFile.getLastModifiedTime()

            val retried = submit(fixture, submitted)

            assertEquals(0, retried.exitCode, "status=$status error=${retried.error}")
            assertContentEquals(stateBefore, stateFile.readBytes(), "status=$status state")
            assertContentEquals(artifactBefore.first, artifactFile.readBytes(), "status=$status artifact")
            assertEquals(artifactBefore.second, artifactFile.getLastModifiedTime(), "status=$status artifact")
            assertEquals(
                if (status == RoleResultStatus.COMPLETED) GateDecision.SATISFIED else GateDecision.BLOCKED,
                fixture.state().latestGateEvaluation?.decision,
            )
        }
    }

    @Test
    fun `derived artifact and evidence identifiers are rejected instead of truncated`() {
        val executionId = ExecutionId("e".repeat(128))
        val fixture = CliTestFixture.create(executionId)
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)

        val result = submit(
            fixture,
            writeResult(fixture, executionId = executionId),
            executionId,
        )

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.INVALID_IDENTIFIER}:"))
        assertEquals(0, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
    }

    @Test
    fun `blocked reasons render in enum order`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("dirty one\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve("tracked.txt").writeText("dirty two\n")

        val result = submit(fixture, writeResult(fixture, gaps = listOf("Need a decision")))

        assertEquals(0, result.exitCode)
        assertTrue(result.output.contains("Gate project-context-valid: BLOCKED (STALE_REPOSITORY, UNRESOLVED_USER_INTENT)"))
    }

    @Test
    fun `corrupt execution manifest is a command failure rather than a blocked gate`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        manifestPath(fixture).writeText("{not-json}\n")

        val result = submit(fixture, writeResult(fixture))

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.RUNTIME_DATA_INVALID}:"))
        assertFalse(result.output.contains("Gate "))
        assertEquals(0, recordCount(fixture, "artifacts"))
    }

    @Test
    fun `Git capture failure is a command failure rather than a blocked gate`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        Files.move(fixture.root.resolve(".git"), fixture.root.resolve(".git-disabled"))

        val result = submit(fixture, writeResult(fixture))

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.IO_FAILURE}:"))
        assertFalse(result.output.contains("Gate "))
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
    }

    @Test
    fun `non missing OpenSpec failure propagates without gate evidence or state advancement`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val submitted = writeResult(fixture)
        val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
        val stateBefore = stateFile.readBytes()
        val expected = SddResult.Failure(
            SddFailure(FailureCode.IO_FAILURE, "Injected OpenSpec read failure"),
        )
        val failingChangeSource = object : ChangeSource {
            override fun load(root: Path, changeId: ChangeId): SddResult<ChangeBundle> = expected
        }
        val workflow = SubmissionWorkflow(
            GenericExecutionReader(),
            GenericSubmissionService(),
            failingChangeSource,
            ProcessGitRevisionSource(),
            fixture.store,
            ChangeLock(),
        )

        val result = workflow.submit(fixture.root, ExecutionId("exec-0001"), submitted)

        assertEquals(expected, result)
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
        assertContentEquals(stateBefore, stateFile.readBytes())
        assertEquals(AttemptDisposition.ACTIVE, fixture.state().attempts.single().disposition)
    }

    private fun assertStaleOpenSpec(mutation: (CliTestFixture) -> Unit) {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        mutation(fixture)

        val result = submit(fixture, writeResult(fixture))

        assertEquals(0, result.exitCode)
        assertTrue(result.output.contains(GateBlockReason.STALE_OPENSPEC.name), result.output)
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
        assertTrue(GateBlockReason.STALE_OPENSPEC in requireNotNull(fixture.state().latestGateEvaluation).reasons)
        assertTrue(fixture.state().decisionState.completedActions.isEmpty())
    }

    private fun assertBlocked(fixture: CliTestFixture, result: CliRun, reason: GateBlockReason) {
        assertEquals(0, result.exitCode)
        assertTrue(result.output.contains("Gate project-context-valid: BLOCKED"), result.output)
        assertTrue(result.output.contains(reason.name), result.output)
        assertEquals(1, recordCount(fixture, "artifacts"))
        assertEquals(0, recordCount(fixture, "evidence"))
        val state = fixture.state()
        assertEquals(GateDecision.BLOCKED, state.latestGateEvaluation?.decision)
        assertTrue(reason in requireNotNull(state.latestGateEvaluation).reasons)
        assertNull(state.activeExecutionId)
        assertTrue(state.decisionState.completedActions.isEmpty())
    }

    private fun submit(fixture: CliTestFixture, submitted: Path, executionId: ExecutionId = ExecutionId("exec-0001")): CliRun =
        fixture.run("submit", executionId.value, fixture.root.relativize(submitted).toString())

    private fun writeResult(
        fixture: CliTestFixture,
        status: RoleResultStatus = RoleResultStatus.COMPLETED,
        gaps: List<String> = emptyList(),
        executionId: ExecutionId = ExecutionId("exec-0001"),
    ): Path {
        val gapJson = gaps.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val content = """{"executionId":"${executionId.value}","status":"${status.name}","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":$gapJson}"""
        return fixture.root.resolve(".sdd/runtime/executions/${executionId.value}/submitted.json")
            .also { it.parent.createDirectories(); it.writeText(content) }
    }

    private fun mutateManifest(fixture: CliTestFixture, mutation: (String) -> String) {
        val path = manifestPath(fixture)
        val original = path.readText()
        val changed = mutation(original)
        assertFalse(original == changed, "Manifest mutation must change the fixture")
        path.writeText(changed)
    }

    private fun rewriteManifestBinding(
        fixture: CliTestFixture,
        commitId: String,
        changedPaths: List<String>,
        snapshotHash: String,
        inputs: List<EvidenceInput>,
    ) {
        val original = manifest(fixture)
        val reasonsByPath = original.getValue("context").jsonArray.associate { entry ->
            val value = entry.jsonObject
            value.getValue("path").jsonPrimitive.content to value.getValue("reason").jsonPrimitive.content
        }
        val revision = buildJsonObject {
            put("commitId", JsonPrimitive(commitId))
            put("changedPaths", JsonArray(changedPaths.sorted().map { JsonPrimitive(it) }))
            put("snapshotHash", JsonPrimitive(snapshotHash))
        }
        val context = JsonArray(inputs.map { input ->
            buildJsonObject {
                put("path", JsonPrimitive(input.path))
                put("hash", JsonPrimitive(input.hash.value))
                put("reason", JsonPrimitive(reasonsByPath.getValue(input.path)))
            }
        })
        val rewritten = JsonObject(original + mapOf("revision" to revision, "context" to context))
        manifestPath(fixture).writeText(rewritten.toString() + "\n")
    }

    private fun manifest(fixture: CliTestFixture) =
        Json.parseToJsonElement(manifestPath(fixture).readText()).jsonObject

    private fun manifestPath(fixture: CliTestFixture) =
        fixture.root.resolve(".sdd/runtime/executions/exec-0001/manifest.json")

    private fun runtimeJson(fixture: CliTestFixture, relative: String) =
        Json.parseToJsonElement(fixture.root.resolve(".sdd/runtime/$relative").readText()).jsonObject

    private fun recordCount(fixture: CliTestFixture, directory: String): Long {
        val path = fixture.root.resolve(".sdd/runtime/$directory")
        if (!path.exists()) return 0
        return Files.list(path).use { entries -> entries.filter { Files.isRegularFile(it) }.count() }
    }

    private fun deleteTree(root: Path) {
        Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun <T> assertSuccess(result: SddResult<T>): T = (result as SddResult.Success).value
}

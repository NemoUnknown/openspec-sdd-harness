package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.artifact.Artifact
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.evidence.Evidence
import dev.sdd.harness.core.evidence.EvidenceBinding
import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateBlockReason
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.ArtifactType
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.CompletedAction
import dev.sdd.harness.core.workflow.ExecutionAttempt
import dev.sdd.harness.core.workflow.ExecutionFingerprint
import dev.sdd.harness.core.workflow.WorkflowState
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class FileRuntimeStoreTest {
    private val store = FileRuntimeStore()

    @Test
    fun `round trips active and blocked attempts with version one`() {
        val root = createTempDirectory("sdd-runtime-state")
        val state = state(root)

        assertSuccess(store.saveState(root, state))
        val loaded = assertSuccess(store.loadState(root, state.changeId))

        assertEquals(state, loaded)
        assertTrue(root.resolve(".sdd/runtime/state/change-0001.json").readText().contains("\"formatVersion\": 1"))
    }

    @Test
    fun `rejects unknown state version without changing bytes`() {
        val root = createTempDirectory("sdd-runtime-version")
        val stateFile = root.resolve(".sdd/runtime/state/change-0001.json").also { it.parent.createDirectories() }
        val original = "{\"formatVersion\":2,\"state\":{}}\n"
        stateFile.writeText(original)

        val result = store.loadState(root, ChangeId("change-0001"))

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, result)
        assertEquals(original, stateFile.readText())
    }

    @Test
    fun `rejects malformed state without changing bytes`() {
        val root = createTempDirectory("sdd-runtime-malformed")
        val stateFile = root.resolve(".sdd/runtime/state/change-0001.json").also { it.parent.createDirectories() }
        val original = "{not-json}\n"
        stateFile.writeText(original)

        val result = store.loadState(root, ChangeId("change-0001"))

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, result)
        assertEquals(original, stateFile.readText())
    }

    @Test
    fun `rejects persisted gate evaluation with an invalid decision evidence reason combination`() {
        val root = createTempDirectory("sdd-runtime-invalid-gate")
        val validState = state(root)
        assertSuccess(store.saveState(root, validState))
        val stateFile = root.resolve(".sdd/runtime/state/change-0001.json")
        val original = stateFile.readText()
        val invalid = original.replaceFirst(
            "\"decision\": \"BLOCKED\"",
            "\"decision\": \"SATISFIED\"",
        )
        assertFalse(original == invalid, "The persisted fixture must contain a blocked evaluation")
        stateFile.writeText(invalid)

        val result = store.loadState(root, ChangeId("change-0001"))

        assertEquals(
            FailureCode.RUNTIME_DATA_INVALID,
            (result as? SddResult.Failure)?.failure?.code,
            "Invalid persisted gate evaluation must be rejected instead of decoded as $result",
        )
        assertEquals(invalid, stateFile.readText())
    }

    @Test
    fun `saves identical artifact and evidence idempotently but rejects conflicts`() {
        val root = createTempDirectory("sdd-runtime-immutable")
        val artifact = artifact(root)
        val evidence = evidence()

        assertSuccess(store.saveArtifact(root, artifact))
        assertSuccess(store.saveArtifact(root, artifact))
        assertFailure(FailureCode.RUNTIME_CONFLICT, store.saveArtifact(root, artifact.copy(hash = ArtifactHash("other"))))
        assertSuccess(store.saveEvidence(root, evidence))
        assertSuccess(store.saveEvidence(root, evidence))
        assertFailure(FailureCode.RUNTIME_CONFLICT, store.saveEvidence(root, evidence.copy(artifactHash = ArtifactHash("other"))))
    }

    @Test
    fun `rejects artifact location outside repository without writing`() {
        val root = createTempDirectory("sdd-runtime-artifact-location")
        val outside = createTempDirectory("sdd-runtime-outside").resolve("result.json")

        val result = store.saveArtifact(root, artifact(outside))

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, result)
        assertFalse(Files.exists(root.resolve(".sdd/runtime/artifacts/artifact-0001.json")))
    }

    @Test
    fun `rejects unsafe identifiers before resolving runtime paths`() {
        val root = createTempDirectory("sdd-runtime-unsafe-id")

        assertFailure(FailureCode.INVALID_IDENTIFIER, store.loadState(root, ChangeId("../outside")))
        assertFailure(FailureCode.INVALID_IDENTIFIER, store.saveArtifact(root, artifact(root).copy(id = ArtifactId("../outside"))))
        assertFailure(FailureCode.INVALID_IDENTIFIER, store.saveEvidence(root, evidence().copy(id = EvidenceId("../outside"))))
        assertFalse(Files.exists(root.resolve(".sdd")))
    }

    @Test
    fun `rejects symlinked runtime directories without escaping`() {
        val root = createTempDirectory("sdd-runtime-symlink")
        val outside = createTempDirectory("sdd-runtime-symlink-outside")
        val runtime = root.resolve(".sdd/runtime").also { it.createDirectories() }
        Files.createSymbolicLink(runtime.resolve("artifacts"), outside)
        Files.createSymbolicLink(runtime.resolve("evidence"), outside)
        Files.createSymbolicLink(runtime.resolve("state"), outside)

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.saveArtifact(root, artifact(root)))
        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.saveEvidence(root, evidence()))
        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.saveState(root, state(root)))
        assertTrue(Files.list(outside).use { !it.findAny().isPresent })
    }

    @Test
    fun `loading absent state does not create runtime directories`() {
        val root = createTempDirectory("sdd-runtime-absent")

        assertEquals(null, assertSuccess(store.loadState(root, ChangeId("change-0001"))))
        assertFalse(Files.exists(root.resolve(".sdd/runtime")))
    }

    @Test
    fun `publishes one immutable artifact winner during concurrent conflict`() {
        val root = createTempDirectory("sdd-runtime-immutable-race")
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val first = artifact(root).copy(hash = ArtifactHash("first-hash"))
        val second = artifact(root).copy(hash = ArtifactHash("second-hash"))

        try {
            val futures = listOf(first, second).map { candidate -> executor.submit<SddResult<Unit>> {
                assertTrue(start.await(5, TimeUnit.SECONDS))
                store.saveArtifact(root, candidate)
            } }
            start.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }
            assertEquals(1, results.count { it is SddResult.Success })
            assertEquals(1, results.count { it is SddResult.Failure && it.failure.code == FailureCode.RUNTIME_CONFLICT })
            val winner = if (results[0] is SddResult.Success) first else second
            val persisted = root.resolve(".sdd/runtime/artifacts/artifact-0001.json").readText()
            assertTrue(persisted.contains("\"hash\": \"${winner.hash.value}\""))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `rejects artifact and evidence leaf symlinks without reading outside`() {
        val root = createTempDirectory("sdd-runtime-leaf-symlink")
        val outside = createTempDirectory("sdd-runtime-leaf-outside")
        val artifactTarget = outside.resolve("artifact.json").also { it.writeText("outside-artifact") }
        val evidenceTarget = outside.resolve("evidence.json").also { it.writeText("outside-evidence") }
        root.resolve(".sdd/runtime/artifacts").createDirectories()
        root.resolve(".sdd/runtime/evidence").createDirectories()
        Files.createSymbolicLink(root.resolve(".sdd/runtime/artifacts/artifact-0001.json"), artifactTarget)
        Files.createSymbolicLink(root.resolve(".sdd/runtime/evidence/evidence-0001.json"), evidenceTarget)

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.saveArtifact(root, artifact(root)))
        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.saveEvidence(root, evidence()))
        assertEquals("outside-artifact", artifactTarget.readText())
        assertEquals("outside-evidence", evidenceTarget.readText())
    }

    @Test
    fun `rejects an artifact decode location beneath an escaping symlink`() {
        val root = createTempDirectory("sdd-runtime-artifact-decode")
        val outside = createTempDirectory("sdd-runtime-artifact-decode-outside")
        root.resolve("results").createDirectories()
        Files.createSymbolicLink(root.resolve("results/external"), outside)
        val json = artifact(root).toJson("results/external/result.json")

        assertFailsWith<IllegalArgumentException> { json.toArtifact(root) }
    }

    @Test
    fun `rejects missing artifact decode targets including missing ancestors`() {
        val root = createTempDirectory("sdd-runtime-artifact-missing")

        assertFailsWith<IllegalArgumentException> { artifact(root).toJson("results/missing.json").toArtifact(root) }
        assertFailsWith<IllegalArgumentException> { artifact(root).toJson("missing/ancestor/result.json").toArtifact(root) }
    }

    @Test
    fun `rejects directory and symlink artifact decode leaves`() {
        val root = createTempDirectory("sdd-runtime-artifact-leaf")
        val results = root.resolve("results").also { it.createDirectories() }
        val regular = results.resolve("regular.json").also { it.writeText("contained") }
        val directory = results.resolve("directory.json").also { it.createDirectories() }
        val symlink = results.resolve("symlink.json")
        Files.createSymbolicLink(symlink, regular)

        assertFailsWith<IllegalArgumentException> { artifact(root).toJson(root.relativize(directory).toString()).toArtifact(root) }
        assertFailsWith<IllegalArgumentException> { artifact(root).toJson(root.relativize(symlink).toString()).toArtifact(root) }
    }

    @Test
    fun `decodes an existing contained regular artifact file exactly`() {
        val root = createTempDirectory("sdd-runtime-artifact-contained")
        val location = root.resolve("results/contained.json").also { it.parent.createDirectories(); it.writeText("contained") }
        val expected = artifact(root).copy(location = location)

        assertEquals(expected, expected.toJson(root.relativize(location).toString()).toArtifact(root))
    }

    @Test
    fun `returns io failure when a state file leaf is a directory`() {
        val root = createTempDirectory("sdd-runtime-state-read-io")
        root.resolve(".sdd/runtime/state/change-0001.json").createDirectories()

        assertFailure(FailureCode.IO_FAILURE, store.loadState(root, ChangeId("change-0001")))
    }

    @Test
    fun `round trips unsorted duplicate OpenSpec inputs without changing list semantics`() {
        val root = createTempDirectory("sdd-runtime-input-list")
        val original = state(root)
        val inputs = listOf(
            EvidenceInput("z.md", ArtifactHash("z")),
            EvidenceInput("a.md", ArtifactHash("a")),
            EvidenceInput("z.md", ArtifactHash("z")),
        )
        val state = original.copy(attempts = original.attempts.map { attempt ->
            attempt.copy(fingerprint = attempt.fingerprint.copy(openSpecInputs = inputs))
        })

        assertSuccess(store.saveState(root, state))
        assertEquals(state, assertSuccess(store.loadState(root, state.changeId)))
    }

    private fun state(root: Path): ChangeWorkflowState {
        val blocked = GateEvaluation(
            GateId("project-context-valid"), GateDecision.BLOCKED, ArtifactId("artifact-0001"), null,
            setOf(GateBlockReason.STALE_REPOSITORY, GateBlockReason.UNRESOLVED_USER_INTENT),
        )
        val fingerprint = ExecutionFingerprint(
            WorkflowId("workflow-0001"), "1", RoleId("project-explorer"), "1", "schema-0001", "schema-hash",
            "commit", "snapshot", listOf(EvidenceInput("proposal.md", ArtifactHash("proposal-hash"))),
        )
        return ChangeWorkflowState(
            ChangeId("change-0001"), WorkflowId("workflow-0001"), "1",
            WorkflowState(setOf(StageId("stage-0001")), setOf(GateId("gate-0001")), setOf(CompletedAction(StageId("stage-0001"), 0))),
            ExecutionId("exec-active"),
            listOf(
                ExecutionAttempt(ExecutionId("exec-blocked"), fingerprint, AttemptDisposition.BLOCKED, ArtifactId("artifact-0001"), blocked),
                ExecutionAttempt(ExecutionId("exec-active"), fingerprint, AttemptDisposition.ACTIVE),
            ),
            blocked,
        )
    }

    private fun artifact(root: Path) = Artifact(
        ArtifactId("artifact-0001"), ArtifactType("project-context"), root.resolve(".sdd/runtime/executions/exec-0001/result.json"),
        ArtifactHash("artifact-hash"), ExecutionId("exec-0001"), Instant.parse("2026-08-28T12:00:00Z"),
    )

    private fun evidence() = Evidence(
        EvidenceId("evidence-0001"), GateId("project-context-valid"), ArtifactId("artifact-0001"), ArtifactHash("artifact-hash"),
        ExecutionId("exec-0001"), EvidenceBinding(
            WorkflowId("workflow-0001"), "1", "schema-0001", "schema-hash", "commit", "snapshot",
            listOf(EvidenceInput("proposal.md", ArtifactHash("proposal-hash"))),
        ), Instant.parse("2026-08-28T12:00:00Z"),
    )

    private fun <T> assertSuccess(result: SddResult<T>): T = (result as SddResult.Success).value

    private fun assertFailure(expected: FailureCode, result: SddResult<*>) {
        assertEquals(expected, (result as SddResult.Failure).failure.code)
    }
}

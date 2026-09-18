package dev.sdd.harness.cli.runtime

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ArtifactRevision
import dev.sdd.harness.core.authoring.AuthoringAnswer
import dev.sdd.harness.core.authoring.AuthoringQuestion
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.QuestionRound
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.authoring.RevisionProducer
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.QuestionRoundId
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileAuthoringStoreTest {
    private val store = FileAuthoringStore()
    private val goal = "goal\n".encodeToByteArray()

    @Test
    fun `round trip preserves complete revision question and decision history`() {
        val root = createTempDirectory("authoring-store")
        val expected = completeAuthoringState()

        success(store.create(root, expected.changeId, goal, expected))

        val loaded = success(store.load(root, expected.changeId))!!
        assertEquals(expected, loaded.state)
        assertContentEquals(goal, loaded.intakeBytes)
        assertEquals("goal\n", root.resolve(".sdd/changes/change-1/intake.md").readText())
        assertTrue(
            root.resolve(".sdd/changes/change-1/authoring-state.json")
                .readText().contains("\"formatVersion\": 1"),
        )
    }

    @Test
    fun `absent read performs no writes`() {
        val root = createTempDirectory("authoring-absent")
        assertEquals(null, success(store.load(root, ChangeId("change-1"))))
        assertFalse(Files.exists(root.resolve(".sdd")))
    }

    @Test
    fun `identical create is idempotent`() {
        val root = createTempDirectory("authoring-identical")
        val state = completeAuthoringState()
        success(store.create(root, state.changeId, goal, state))
        val before = root.resolve(".sdd/changes/change-1/authoring-state.json").readBytes()

        success(store.create(root, state.changeId, goal, state))

        assertContentEquals(before, root.resolve(".sdd/changes/change-1/authoring-state.json").readBytes())
    }

    @Test
    fun `conflicting intake is rejected without changing either file`() {
        val root = createTempDirectory("authoring-conflict")
        val state = completeAuthoringState()
        success(store.create(root, state.changeId, goal, state))
        val stateBefore = root.resolve(".sdd/changes/change-1/authoring-state.json").readBytes()

        assertFailure(
            FailureCode.AUTHORING_START_CONFLICT,
            store.create(root, state.changeId, "different\n".encodeToByteArray(), state),
        )

        assertContentEquals(goal, root.resolve(".sdd/changes/change-1/intake.md").readBytes())
        assertContentEquals(stateBefore, root.resolve(".sdd/changes/change-1/authoring-state.json").readBytes())
    }

    @Test
    fun `conflicting existing state does not create a missing intake`() {
        val root = createTempDirectory("authoring-state-conflict")
        val directory = root.resolve(".sdd/changes/change-1").createDirectories()
        val stateFile = directory.resolve("authoring-state.json")
        stateFile.writeText("unowned-state\n")

        assertFailure(
            FailureCode.AUTHORING_START_CONFLICT,
            store.create(root, ChangeId("change-1"), goal, completeAuthoringState()),
        )

        assertFalse(Files.exists(directory.resolve("intake.md")))
        assertEquals("unowned-state\n", stateFile.readText())
    }

    @Test
    fun `save atomically replaces a complete state document`() {
        val root = createTempDirectory("authoring-replace")
        val original = completeAuthoringState()
        success(store.create(root, original.changeId, goal, original))
        val updated = original.copy(graphHash = ArtifactHash("9".repeat(64)))

        success(store.save(root, updated))

        assertEquals(updated, success(store.load(root, original.changeId))!!.state)
        assertTrue(Files.list(root.resolve(".sdd/changes/change-1")).use { files ->
            files.noneMatch { it.fileName.toString().contains(".tmp-") }
        })
    }

    @Test
    fun `unknown version and malformed state are rejected without mutation`() {
        for ((name, transform) in listOf<Pair<String, (String) -> String>>(
            "version" to { it.replace("\"formatVersion\": 1", "\"formatVersion\": 2") },
            "malformed" to { "{not-json}\n" },
        )) {
            val root = createTempDirectory("authoring-$name")
            val state = completeAuthoringState()
            success(store.create(root, state.changeId, goal, state))
            val file = root.resolve(".sdd/changes/change-1/authoring-state.json")
            val invalid = transform(file.readText())
            file.writeText(invalid)

            assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.load(root, state.changeId))
            assertEquals(invalid, file.readText())
        }
    }

    @Test
    fun `load rejects invalid identifiers hashes and decision subject ordering`() {
        val transforms = listOf<Pair<String, (String) -> String>>(
            "id" to { it.replaceFirst("\"artifactId\": \"proposal\"", "\"artifactId\": \"../proposal\"") },
            "hash" to { it.replaceFirst("\"mappingHash\": \"${"1".repeat(64)}\"", "\"mappingHash\": \"short\"") },
            "ordering" to {
                it.replaceFirst("\"path\": \"a.md\"", "\"path\": \"temporary.md\"")
                    .replaceFirst("\"path\": \"z.md\"", "\"path\": \"a.md\"")
                    .replaceFirst("\"path\": \"temporary.md\"", "\"path\": \"z.md\"")
            },
        )
        for ((name, transform) in transforms) {
            val root = createTempDirectory("authoring-invalid-$name")
            val state = completeAuthoringState()
            success(store.create(root, state.changeId, goal, state))
            val file = root.resolve(".sdd/changes/change-1/authoring-state.json")
            val invalid = transform(file.readText())
            assertFalse(invalid == file.readText(), "fixture transform $name must change bytes")
            file.writeText(invalid)
            assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.load(root, state.changeId))
        }
    }

    @Test
    fun `leaf symlinks are rejected without reading or overwriting outside`() {
        val root = createTempDirectory("authoring-leaf-link")
        val outside = createTempDirectory("authoring-leaf-outside")
        val outsideIntake = outside.resolve("intake.md").also { it.writeText("outside-intake") }
        val outsideState = outside.resolve("state.json").also { it.writeText("outside-state") }
        val directory = root.resolve(".sdd/changes/change-1").createDirectories()
        Files.createSymbolicLink(directory.resolve("intake.md"), outsideIntake)
        Files.createSymbolicLink(directory.resolve("authoring-state.json"), outsideState)

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.load(root, ChangeId("change-1")))
        assertFailure(
            FailureCode.RUNTIME_DATA_INVALID,
            store.create(root, ChangeId("change-1"), goal, completeAuthoringState()),
        )
        assertEquals("outside-intake", outsideIntake.readText())
        assertEquals("outside-state", outsideState.readText())
    }

    @Test
    fun `ancestor symlink is rejected without writing outside`() {
        val root = createTempDirectory("authoring-ancestor-link")
        val outside = createTempDirectory("authoring-ancestor-outside")
        root.resolve(".sdd").createDirectories()
        Files.createSymbolicLink(root.resolve(".sdd/changes"), outside)

        assertFailure(
            FailureCode.RUNTIME_DATA_INVALID,
            store.create(root, ChangeId("change-1"), goal, completeAuthoringState()),
        )
        assertTrue(Files.list(outside).use { !it.findAny().isPresent })
    }

    @Test
    fun `outside identifiers and binding paths are rejected before writes`() {
        val root = createTempDirectory("authoring-outside")
        assertFailure(FailureCode.INVALID_IDENTIFIER, store.load(root, ChangeId("../outside")))
        val state = completeAuthoringState().copy(
            intake = ContentBinding("../intake.md", completeAuthoringState().intake.hash),
        )
        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.create(root, state.changeId, goal, state))
        assertFalse(Files.exists(root.resolve(".sdd")))
    }

    @Test
    fun `directory leaves are rejected without replacement`() {
        val root = createTempDirectory("authoring-directory-leaf")
        root.resolve(".sdd/changes/change-1/intake.md").createDirectories()
        root.resolve(".sdd/changes/change-1/authoring-state.json").createDirectories()

        assertFailure(FailureCode.RUNTIME_DATA_INVALID, store.load(root, ChangeId("change-1")))
        assertFailure(
            FailureCode.RUNTIME_DATA_INVALID,
            store.create(root, ChangeId("change-1"), goal, completeAuthoringState()),
        )
    }

    @Test
    fun `concurrent replacements leave one complete valid state`() {
        val root = createTempDirectory("authoring-concurrent")
        val original = completeAuthoringState()
        success(store.create(root, original.changeId, goal, original))
        val candidates = listOf(
            original.copy(graphHash = ArtifactHash("8".repeat(64))),
            original.copy(graphHash = ArtifactHash("9".repeat(64))),
        )
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = candidates.map { candidate -> executor.submit<SddResult<Unit>> {
                assertTrue(start.await(5, TimeUnit.SECONDS))
                store.save(root, candidate)
            } }
            start.countDown()
            futures.forEach { success(it.get(5, TimeUnit.SECONDS)) }
        } finally {
            executor.shutdownNow()
        }

        assertTrue(success(store.load(root, original.changeId))!!.state in candidates)
    }

    @Test
    fun `state rewrite retains every historical record`() {
        val root = createTempDirectory("authoring-history")
        val original = completeAuthoringState()
        success(store.create(root, original.changeId, goal, original))
        val appended = original.copy(
            revisions = original.revisions.map { revision ->
                if (
                    revision.artifactId == AuthoringArtifactId("proposal") &&
                    revision.disposition == RecordDisposition.CURRENT
                ) {
                    revision.copy(disposition = RecordDisposition.SUPERSEDED)
                } else {
                    revision
                }
            } + revision(
                    artifact = "proposal",
                    number = 3,
                    path = "openspec/changes/change-1/proposal.md",
                    hash = "f",
                ),
            decisions = original.decisions + ApprovalDecision(
                checkpoint = ApprovalId("proposal-approved"),
                subject = listOf(binding("z.md", "f")),
                value = DecisionValue.REJECTED,
                feedback = "Revise",
                decidedAt = Instant.parse("2026-09-18T13:00:00Z"),
            ),
        )

        success(store.save(root, appended))
        val loaded = success(store.load(root, original.changeId))!!.state

        assertEquals(appended.revisions, loaded.revisions)
        assertEquals(appended.questionRounds, loaded.questionRounds)
        assertEquals(appended.decisions, loaded.decisions)
    }

    private fun completeAuthoringState(): AuthoringState {
        val oldProposal = revision(
            "proposal",
            1,
            "openspec/changes/change-1/proposal.md",
            "a",
            RecordDisposition.SUPERSEDED,
        )
        val proposal = revision("proposal", 2, "openspec/changes/change-1/proposal.md", "b")
        val specs = revision("specs", 1, "openspec/changes/change-1/specs/api/spec.md", "c")
        val oldRound = round("round-1", RecordDisposition.SUPERSEDED)
        val currentRound = round("round-2", RecordDisposition.CURRENT)
        return AuthoringState(
            changeId = ChangeId("change-1"),
            schemaName = "spec-driven",
            mappingHash = ArtifactHash("1".repeat(64)),
            graphHash = ArtifactHash("2".repeat(64)),
            intake = ContentBinding(".sdd/changes/change-1/intake.md", ArtifactHash(sha256(goal))),
            revisions = listOf(oldProposal, proposal, specs),
            questionRounds = listOf(oldRound, currentRound),
            decisions = listOf(
                ApprovalDecision(
                    checkpoint = ApprovalId("planning-approved"),
                    subject = listOf(binding("a.md", "3"), binding("z.md", "4")),
                    value = DecisionValue.APPROVED,
                    feedback = null,
                    decidedAt = Instant.parse("2026-09-18T12:00:00Z"),
                ),
            ),
        )
    }

    private fun revision(
        artifact: String,
        number: Int,
        path: String,
        hash: String,
        disposition: RecordDisposition = RecordDisposition.CURRENT,
    ): ArtifactRevision = ArtifactRevision(
        artifactId = AuthoringArtifactId(artifact),
        revision = number,
        files = listOf(binding(path, hash)),
        producer = RevisionProducer.AGENT,
        executionId = ExecutionId("exec-$artifact-$number"),
        disposition = disposition,
    )

    private fun round(id: String, disposition: RecordDisposition): QuestionRound = QuestionRound(
        id = QuestionRoundId(id),
        roundHash = ArtifactHash(id.last().toString().repeat(64)),
        boundInputs = listOf(binding("openspec/changes/change-1/proposal.md", "b")),
        questions = listOf(
            AuthoringQuestion("api", "Which API?", "Affects requirements", listOf("REST", "GraphQL"), false),
        ),
        answers = listOf(AuthoringAnswer("api", "REST")),
        resumeArtifacts = listOf(AuthoringArtifactId("specs")),
        requestedRevision = 2,
        disposition = disposition,
    )

    private fun binding(path: String, hash: String): ContentBinding =
        ContentBinding(path, ArtifactHash(hash.repeat(64)))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun <T> success(result: SddResult<T>): T = (result as SddResult.Success).value

    private fun assertFailure(code: FailureCode, result: SddResult<*>) {
        assertEquals(code, (result as SddResult.Failure).failure.code)
    }
}

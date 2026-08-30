package dev.sdd.harness.core.workflow

import dev.sdd.harness.core.evidence.EvidenceInput
import dev.sdd.harness.core.gate.GateBlockReason
import dev.sdd.harness.core.gate.GateDecision
import dev.sdd.harness.core.gate.GateEvaluation
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.GateId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class WorkflowStateUpdaterTest {
    private val updater = WorkflowStateUpdater()
    private val fingerprint = ExecutionFingerprint(
        workflowId = WorkflowId("feature"),
        workflowVersion = "1",
        roleId = RoleId("project-explorer"),
        roleVersion = "1",
        outputSchemaId = "project-context-v1",
        outputSchemaHash = "schema-hash",
        repositoryCommitId = "commit-123",
        repositorySnapshotHash = "snapshot-123",
        openSpecInputs = listOf(EvidenceInput("proposal.md", ArtifactHash("proposal-hash"))),
    )
    private val satisfiedEvaluation = GateEvaluation(
        gateId = GateId("project-context-valid"),
        decision = GateDecision.SATISFIED,
        artifactId = ArtifactId("artifact-0001"),
        evidenceId = EvidenceId("evidence-0001"),
        reasons = emptySet(),
    )
    private val blockedEvaluation = GateEvaluation(
        gateId = GateId("project-context-valid"),
        decision = GateDecision.BLOCKED,
        artifactId = ArtifactId("artifact-0001"),
        evidenceId = null,
        reasons = setOf(GateBlockReason.STALE_REPOSITORY),
    )

    @Test
    fun `starting an execution appends an active attempt`() {
        val updated = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        assertEquals(ExecutionId("exec-0001"), updated.activeExecutionId)
        assertEquals(
            listOf(
                ExecutionAttempt(
                    executionId = ExecutionId("exec-0001"),
                    fingerprint = fingerprint,
                    disposition = AttemptDisposition.ACTIVE,
                ),
            ),
            updated.attempts,
        )
        assertEquals(emptyList(), initialState.attempts)
    }

    @Test
    fun `starting a newer execution supersedes the previous active attempt`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        val updated = updater.executionStarted(activeState, ExecutionId("exec-0002"), fingerprint)

        assertEquals(ExecutionId("exec-0002"), updated.activeExecutionId)
        assertEquals(
            listOf(AttemptDisposition.SUPERSEDED, AttemptDisposition.ACTIVE),
            updated.attempts.map { it.disposition },
        )
        assertEquals(
            listOf(ExecutionId("exec-0001"), ExecutionId("exec-0002")),
            updated.attempts.map { it.executionId },
        )
    }

    @Test
    fun `starting the same execution with the same fingerprint is idempotent`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        val updated = updater.executionStarted(activeState, ExecutionId("exec-0001"), fingerprint)

        assertSame(activeState, updated)
    }

    @Test
    fun `starting the same execution with a changed fingerprint is rejected`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        assertFailsWith<IllegalArgumentException> {
            updater.executionStarted(
                activeState,
                ExecutionId("exec-0001"),
                fingerprint.copy(repositorySnapshotHash = "snapshot-456"),
            )
        }
    }

    @Test
    fun `satisfied gate closes attempt completes action and satisfies gate`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        val updated = updater.gateEvaluated(
            activeState,
            executionId = ExecutionId("exec-0001"),
            fingerprint = fingerprint,
            stage = StageId("project-exploration"),
            actionIndex = 0,
            evaluation = satisfiedEvaluation,
        )

        assertEquals(null, updated.activeExecutionId)
        assertEquals(
            setOf(CompletedAction(StageId("project-exploration"), 0)),
            updated.decisionState.completedActions,
        )
        assertEquals(setOf(GateId("project-context-valid")), updated.decisionState.satisfiedGates)
        assertEquals(AttemptDisposition.SATISFIED, updated.attempts.single().disposition)
        assertEquals(satisfiedEvaluation, updated.latestGateEvaluation)
    }

    @Test
    fun `blocked gate closes attempt without completing action or satisfying gate`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        val updated = updater.gateEvaluated(
            activeState,
            executionId = ExecutionId("exec-0001"),
            fingerprint = fingerprint,
            stage = StageId("project-exploration"),
            actionIndex = 0,
            evaluation = blockedEvaluation,
        )

        assertEquals(null, updated.activeExecutionId)
        assertEquals(emptySet(), updated.decisionState.completedActions)
        assertEquals(emptySet(), updated.decisionState.satisfiedGates)
        assertEquals(AttemptDisposition.BLOCKED, updated.attempts.single().disposition)
        assertEquals(blockedEvaluation, updated.attempts.single().gateEvaluation)
    }

    @Test
    fun `gate evaluation recovers by appending a missing execution attempt`() {
        val updated = updater.gateEvaluated(
            initialState,
            executionId = ExecutionId("exec-0001"),
            fingerprint = fingerprint,
            stage = StageId("project-exploration"),
            actionIndex = 0,
            evaluation = blockedEvaluation,
        )

        assertEquals(null, updated.activeExecutionId)
        assertEquals(1, updated.attempts.size)
        assertEquals(ExecutionId("exec-0001"), updated.attempts.single().executionId)
        assertEquals(AttemptDisposition.BLOCKED, updated.attempts.single().disposition)
    }

    @Test
    fun `gate evaluation rejects a changed fingerprint for the same execution`() {
        val activeState = updater.executionStarted(initialState, ExecutionId("exec-0001"), fingerprint)

        assertFailsWith<IllegalArgumentException> {
            updater.gateEvaluated(
                activeState,
                executionId = ExecutionId("exec-0001"),
                fingerprint = fingerprint.copy(repositorySnapshotHash = "snapshot-456"),
                stage = StageId("project-exploration"),
                actionIndex = 0,
                evaluation = blockedEvaluation,
            )
        }
    }

    @Test
    fun `gate transition rejects a satisfied evaluation mutated to contain blocking reasons`() {
        val mutableReasons = linkedSetOf<GateBlockReason>()
        val evaluation = satisfiedEvaluation.copy(reasons = mutableReasons)
        mutableReasons += GateBlockReason.STALE_REPOSITORY

        assertFailsWith<IllegalArgumentException> {
            updater.gateEvaluated(
                initialState,
                executionId = ExecutionId("exec-0001"),
                fingerprint = fingerprint,
                stage = StageId("project-exploration"),
                actionIndex = 0,
                evaluation = evaluation,
            )
        }
    }

    @Test
    fun `gate transition rejects a blocked evaluation mutated to remove blocking reasons`() {
        val mutableReasons = linkedSetOf(GateBlockReason.STALE_REPOSITORY)
        val evaluation = blockedEvaluation.copy(reasons = mutableReasons)
        mutableReasons.clear()

        assertFailsWith<IllegalArgumentException> {
            updater.gateEvaluated(
                initialState,
                executionId = ExecutionId("exec-0001"),
                fingerprint = fingerprint,
                stage = StageId("project-exploration"),
                actionIndex = 0,
                evaluation = evaluation,
            )
        }
    }

    private val initialState = ChangeWorkflowState.initial(
        changeId = ChangeId("sample-change"),
        workflowId = WorkflowId("feature"),
        workflowVersion = "1",
    )
}

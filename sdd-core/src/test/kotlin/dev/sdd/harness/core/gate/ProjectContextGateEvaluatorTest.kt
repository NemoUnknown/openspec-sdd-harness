package dev.sdd.harness.core.gate

import dev.sdd.harness.core.id.ArtifactId
import dev.sdd.harness.core.id.EvidenceId
import dev.sdd.harness.core.id.GateId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProjectContextGateEvaluatorTest {
    private val evaluator = ProjectContextGateEvaluator()

    @Test
    fun `satisfies a completed project context with matching inputs`() {
        val result = evaluator.evaluate(validInput())

        assertEquals(
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.SATISFIED,
                artifactId = ArtifactId("artifact-0001"),
                evidenceId = EvidenceId("evidence-0001"),
                reasons = emptySet(),
            ),
            result,
        )
    }

    @Test
    fun `blocks an incomplete role`() {
        assertBlockedFor(
            validInput().copy(roleCompleted = false),
            GateBlockReason.ROLE_NOT_COMPLETED,
        )
    }

    @Test
    fun `blocks a stale repository`() {
        assertBlockedFor(
            validInput().copy(repositoryMatches = false),
            GateBlockReason.STALE_REPOSITORY,
        )
    }

    @Test
    fun `blocks stale OpenSpec inputs`() {
        assertBlockedFor(
            validInput().copy(openSpecMatches = false),
            GateBlockReason.STALE_OPENSPEC,
        )
    }

    @Test
    fun `blocks a workflow version mismatch`() {
        assertBlockedFor(
            validInput().copy(workflowMatches = false),
            GateBlockReason.WORKFLOW_VERSION_MISMATCH,
        )
    }

    @Test
    fun `blocks an output schema mismatch`() {
        assertBlockedFor(
            validInput().copy(outputSchemaMatches = false),
            GateBlockReason.OUTPUT_SCHEMA_MISMATCH,
        )
    }

    @Test
    fun `blocks unresolved user intent`() {
        assertBlockedFor(
            validInput().copy(unresolvedUserIntent = true),
            GateBlockReason.UNRESOLVED_USER_INTENT,
        )
    }

    @Test
    fun `reports every blocking reason in enum order`() {
        val result = evaluator.evaluate(
            validInput().copy(
                roleCompleted = false,
                repositoryMatches = false,
                openSpecMatches = false,
                workflowMatches = false,
                outputSchemaMatches = false,
                unresolvedUserIntent = true,
            ),
        )

        assertEquals(GateDecision.BLOCKED, result.decision)
        assertEquals(null, result.evidenceId)
        assertEquals(
            linkedSetOf(
                GateBlockReason.ROLE_NOT_COMPLETED,
                GateBlockReason.STALE_REPOSITORY,
                GateBlockReason.STALE_OPENSPEC,
                GateBlockReason.WORKFLOW_VERSION_MISMATCH,
                GateBlockReason.OUTPUT_SCHEMA_MISMATCH,
                GateBlockReason.UNRESOLVED_USER_INTENT,
            ),
            result.reasons,
        )
        assertEquals(
            listOf(
                GateBlockReason.ROLE_NOT_COMPLETED,
                GateBlockReason.STALE_REPOSITORY,
                GateBlockReason.STALE_OPENSPEC,
                GateBlockReason.WORKFLOW_VERSION_MISMATCH,
                GateBlockReason.OUTPUT_SCHEMA_MISMATCH,
                GateBlockReason.UNRESOLVED_USER_INTENT,
            ),
            result.reasons.toList(),
        )
    }

    @Test
    fun `satisfied evaluation requires evidence and forbids blocking reasons`() {
        assertFailsWith<IllegalArgumentException> {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.SATISFIED,
                artifactId = ArtifactId("artifact-0001"),
                evidenceId = null,
                reasons = emptySet(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.SATISFIED,
                artifactId = ArtifactId("artifact-0001"),
                evidenceId = EvidenceId("evidence-0001"),
                reasons = setOf(GateBlockReason.STALE_REPOSITORY),
            )
        }
    }

    @Test
    fun `blocked evaluation forbids evidence and requires a blocking reason`() {
        assertFailsWith<IllegalArgumentException> {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.BLOCKED,
                artifactId = ArtifactId("artifact-0001"),
                evidenceId = EvidenceId("evidence-0001"),
                reasons = setOf(GateBlockReason.STALE_REPOSITORY),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            GateEvaluation(
                gateId = GateId("project-context-valid"),
                decision = GateDecision.BLOCKED,
                artifactId = ArtifactId("artifact-0001"),
                evidenceId = null,
                reasons = emptySet(),
            )
        }
    }

    private fun assertBlockedFor(
        input: ProjectContextGateInput,
        reason: GateBlockReason,
    ) {
        val result = evaluator.evaluate(input)

        assertEquals(GateDecision.BLOCKED, result.decision)
        assertEquals(null, result.evidenceId)
        assertEquals(setOf(reason), result.reasons)
    }

    private fun validInput(): ProjectContextGateInput = ProjectContextGateInput(
        artifactId = ArtifactId("artifact-0001"),
        evidenceId = EvidenceId("evidence-0001"),
        roleCompleted = true,
        workflowMatches = true,
        outputSchemaMatches = true,
        repositoryMatches = true,
        openSpecMatches = true,
        unresolvedUserIntent = false,
    )
}

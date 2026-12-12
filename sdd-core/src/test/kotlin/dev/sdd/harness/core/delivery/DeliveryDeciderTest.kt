package dev.sdd.harness.core.delivery

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.PLANNING_APPROVED
import dev.sdd.harness.core.authoring.PROPOSAL_APPROVED
import dev.sdd.harness.core.authoring.TASKS_APPROVED
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class DeliveryDeciderTest {
    private val decider = DeliveryDecider()

    @Test
    fun `selects the first pending task and skips completed tasks`() {
        val input = input(
            tasks = listOf(task("1", "Write tests", done = true), task("2", "Implement")),
        )

        assertEquals(DeliveryDecision.ExecuteTask(task("2", "Implement")), decider.decide(input))
    }

    @Test
    fun `all checked tasks require final gates instead of implementation success`() {
        val input = input(
            state = DeliveryApplyState.ALL_DONE,
            tasks = listOf(task("1", "Write tests", done = true), task("2", "Implement", done = true)),
        )

        assertEquals(DeliveryDecision.FinalGatesRequired, decider.decide(input))
    }

    @Test
    fun `stale or unapproved checkpoint chain blocks selection`() {
        val input = input().copy(
            approvals = input().approvals.dropLast(1) + input().approvals.last().copy(value = DecisionValue.REJECTED),
        )

        assertEquals(
            DeliveryDecision.Blocked(listOf("Delivery approvals are incomplete, stale, or not approved")),
            decider.decide(input),
        )
    }

    @Test
    fun `changed task identity blocks selection`() {
        val input = input(tasks = listOf(task("1", "Changed description"), task("2", "Implement")))

        assertEquals(
            DeliveryDecision.Blocked(listOf("Approved task identities or order have changed")),
            decider.decide(input),
        )
    }

    @Test
    fun `changed task order blocks selection`() {
        val input = input(tasks = listOf(task("2", "Implement"), task("1", "Write tests")))

        assertEquals(
            DeliveryDecision.Blocked(listOf("Approved task identities or order have changed")),
            decider.decide(input),
        )
    }

    @Test
    fun `missing task tracking blocks selection`() {
        val input = input().copy(taskTrackingConfigured = false)

        assertEquals(
            DeliveryDecision.Blocked(listOf("Task tracking is not configured")),
            decider.decide(input),
        )
    }

    @Test
    fun `blocked apply state names missing artifacts and prerequisites`() {
        val input = input().copy(
            state = DeliveryApplyState.BLOCKED,
            missingArtifacts = listOf(AuthoringArtifactId("tasks")),
            missingPrerequisites = listOf(AuthoringArtifactId("proposal"), AuthoringArtifactId("specs")),
        )

        assertEquals(
            DeliveryDecision.Blocked(
                listOf("Missing artifact: tasks", "Missing prerequisite: proposal", "Missing prerequisite: specs"),
            ),
            decider.decide(input),
        )
    }

    @Test
    fun `contradictory ready state cannot turn checked boxes into final gates`() {
        val input = input(
            tasks = listOf(task("1", "Write tests", done = true), task("2", "Implement", done = true)),
        )

        assertEquals(
            DeliveryDecision.Blocked(listOf("Apply state is inconsistent with task progress")),
            decider.decide(input),
        )
    }

    private fun input(
        state: DeliveryApplyState = DeliveryApplyState.READY,
        tasks: List<DeliveryTask> = listOf(task("1", "Write tests"), task("2", "Implement")),
    ) = DeliveryInput(
        changeId = ChangeId("add-cache"),
        approvals = listOf(
            approval(PROPOSAL_APPROVED, "proposal.md", 'a'),
            approval(PLANNING_APPROVED, "specs/feature.md", 'b'),
            approval(TASKS_APPROVED, "tasks.md", 'c'),
        ),
        approvedTasks = listOf(task("1", "Write tests"), task("2", "Implement")),
        tasks = tasks,
        schemaGraphHash = ArtifactHash("f".repeat(64)),
        repository = RepositoryRevision("commit-1", listOf("openspec/changes/add-cache/tasks.md"), "snapshot-1"),
        state = state,
        taskTrackingConfigured = true,
    )

    private fun approval(checkpoint: dev.sdd.harness.core.id.ApprovalId, path: String, hash: Char) = ApprovalDecision(
        checkpoint = checkpoint,
        subject = listOf(ContentBinding(path, ArtifactHash(hash.toString().repeat(64)))),
        value = DecisionValue.APPROVED,
        feedback = null,
        decidedAt = Instant.parse("2026-12-12T00:00:00Z"),
    )

    private fun task(id: String, description: String, done: Boolean = false) = DeliveryTask(id, description, done)
}

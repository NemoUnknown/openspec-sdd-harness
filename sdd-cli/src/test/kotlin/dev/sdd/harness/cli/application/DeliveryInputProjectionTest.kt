package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.ApprovalDecision
import dev.sdd.harness.core.authoring.ArtifactRevision
import dev.sdd.harness.core.authoring.AuthoringArtifactNode
import dev.sdd.harness.core.authoring.AuthoringPlan
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.authoring.ContentBinding
import dev.sdd.harness.core.authoring.DecisionValue
import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.authoring.PLANNING_APPROVED
import dev.sdd.harness.core.authoring.PROPOSAL_APPROVED
import dev.sdd.harness.core.authoring.RecordDisposition
import dev.sdd.harness.core.authoring.RevisionProducer
import dev.sdd.harness.core.authoring.SchemaIdentity
import dev.sdd.harness.core.authoring.SemanticArtifactMapping
import dev.sdd.harness.core.authoring.TASKS_APPROVED
import dev.sdd.harness.core.delivery.DeliveryApplyState
import dev.sdd.harness.core.delivery.DeliveryInput
import dev.sdd.harness.core.delivery.DeliveryTask
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.vcs.RepositoryRevision
import dev.sdd.harness.openspec.OpenSpecApplyInstructions
import dev.sdd.harness.openspec.OpenSpecApplyProgress
import dev.sdd.harness.openspec.OpenSpecApplyState
import dev.sdd.harness.openspec.OpenSpecApplyTask
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DeliveryInputProjectionTest {
    private val proposalId = AuthoringArtifactId("proposal")
    private val specsId = AuthoringArtifactId("specs")
    private val designId = AuthoringArtifactId("design")
    private val tasksId = AuthoringArtifactId("tasks")
    private val repository = RepositoryRevision("commit-1", listOf("openspec/changes/add-cache/tasks.md"), "snapshot-1")

    @Test
    fun `projects current approvals ordered normalized tasks graph and repository snapshot`() {
        val result = projectDeliveryInput(state(), plan(), apply(), repository, approvedTasks())

        val input = assertIs<SddResult.Success<DeliveryInput>>(result).value
        assertEquals(ChangeId("add-cache"), input.changeId)
        assertEquals(listOf(PROPOSAL_APPROVED, PLANNING_APPROVED, TASKS_APPROVED), input.approvals.map { it.checkpoint })
        assertEquals(listOf("1", "2"), input.tasks.map { it.id })
        assertEquals(listOf("Write tests", "Implement"), input.tasks.map { it.description })
        assertEquals(listOf(true, false), input.tasks.map { it.done })
        assertEquals(approvedTasks(), input.approvedTasks)
        assertEquals(plan().schema.graphHash, input.schemaGraphHash)
        assertEquals(repository, input.repository)
        assertEquals(DeliveryApplyState.READY, input.state)
        assertEquals(emptyList(), input.missingArtifacts)
        assertEquals(emptyList(), input.missingPrerequisites)
    }

    @Test
    fun `blocked projection preserves named missing inputs`() {
        val blocked = apply().copy(
            state = OpenSpecApplyState.BLOCKED,
            missingArtifacts = listOf(tasksId),
            missingPrerequisites = listOf(proposalId),
        )

        val result = projectDeliveryInput(state(), plan(), blocked, repository, approvedTasks())

        val input = assertIs<SddResult.Success<DeliveryInput>>(result).value
        assertEquals(DeliveryApplyState.BLOCKED, input.state)
        assertEquals(listOf(tasksId), input.missingArtifacts)
        assertEquals(listOf(proposalId), input.missingPrerequisites)
    }

    @Test
    fun `stale approval subject is rejected instead of projected as current`() {
        val stale = state().copy(
            revisions = state().revisions.map { revision ->
                if (revision.artifactId == proposalId) revision.copy(files = listOf(binding("proposal.md", '9'))) else revision
            },
        )

        val result = projectDeliveryInput(stale, plan(), apply(), repository, approvedTasks())

        val failure = assertIs<SddResult.Failure>(result).failure
        assertEquals(FailureCode.RUNTIME_DATA_INVALID, failure.code)
        assertEquals("Delivery checkpoint is missing", failure.message)
    }

    @Test
    fun `semantic mapping drift is rejected before projection`() {
        val stale = state().copy(mappingHash = ArtifactHash("9".repeat(64)))

        val result = projectDeliveryInput(stale, plan(), apply(), repository, approvedTasks())

        val failure = assertIs<SddResult.Failure>(result).failure
        assertEquals(FailureCode.STALE_CONFIGURATION, failure.code)
        assertEquals("Delivery semantic mapping has changed", failure.message)
    }

    @Test
    fun `schema graph drift is rejected before projection`() {
        val stale = state().copy(graphHash = ArtifactHash("9".repeat(64)))

        val result = projectDeliveryInput(stale, plan(), apply(), repository, approvedTasks())

        val failure = assertIs<SddResult.Failure>(result).failure
        assertEquals(FailureCode.STALE_CONFIGURATION, failure.code)
        assertEquals("Delivery schema graph has changed", failure.message)
    }

    private fun projectDeliveryInput(
        state: AuthoringState,
        plan: AuthoringPlan,
        apply: OpenSpecApplyInstructions,
        repository: RepositoryRevision,
        approvedTasks: List<DeliveryTask>,
    ) = dev.sdd.harness.cli.application.projectDeliveryInput(state, plan, apply, repository, approvedTasks)

    private fun apply() = OpenSpecApplyInstructions(
        changeId = ChangeId("add-cache"),
        schemaName = "spec-driven",
        state = OpenSpecApplyState.READY,
        progress = OpenSpecApplyProgress(total = 2, complete = 1, remaining = 1),
        tasks = listOf(
            OpenSpecApplyTask("1", "Write tests", done = true),
            OpenSpecApplyTask("2", "Implement", done = false),
        ),
        contextFiles = emptyMap(),
        missingArtifacts = emptyList(),
        missingPrerequisites = emptyList(),
        taskTrackingConfigured = true,
        instruction = "Work through pending tasks",
    )

    private fun approvedTasks() = listOf(
        DeliveryTask("1", "Write tests", done = false),
        DeliveryTask("2", "Implement", done = false),
    )

    private fun plan() = AuthoringPlan(
        schema = SchemaIdentity("spec-driven", ArtifactHash("f".repeat(64))),
        artifacts = listOf(
            AuthoringArtifactNode(proposalId, emptySet(), listOf(GeneratedTarget("proposal.md", false))),
            AuthoringArtifactNode(specsId, setOf(proposalId), listOf(GeneratedTarget("specs/*.md", true))),
            AuthoringArtifactNode(designId, setOf(specsId), listOf(GeneratedTarget("design.md", false))),
            AuthoringArtifactNode(tasksId, setOf(specsId, designId), listOf(GeneratedTarget("tasks.md", false))),
        ),
        mapping = SemanticArtifactMapping(proposalId, setOf(specsId), setOf(designId), tasksId),
        planningApprovalArtifacts = setOf(designId, specsId),
    )

    private fun state(): AuthoringState {
        val proposal = revision(proposalId, binding("proposal.md", 'a'))
        val specs = revision(specsId, binding("specs/feature.md", 'b'))
        val design = revision(designId, binding("design.md", 'c'))
        val tasks = revision(tasksId, binding("tasks.md", 'd'))
        val planningSubject = sorted(specs.files + design.files)
        return AuthoringState(
            changeId = ChangeId("add-cache"),
            schemaName = "spec-driven",
            mappingHash = plan().semanticMappingHash(),
            graphHash = ArtifactHash("f".repeat(64)),
            intake = binding(".sdd/changes/add-cache/intake.md", '0'),
            revisions = listOf(proposal, specs, design, tasks),
            questionRounds = emptyList(),
            decisions = listOf(
                approval(PROPOSAL_APPROVED, sorted(proposal.files)),
                approval(PLANNING_APPROVED, planningSubject),
                approval(TASKS_APPROVED, sorted(planningSubject + tasks.files)),
            ),
        )
    }

    private fun revision(id: AuthoringArtifactId, file: ContentBinding) = ArtifactRevision(
        artifactId = id,
        revision = 1,
        files = listOf(file),
        producer = RevisionProducer.AGENT,
        executionId = null,
        disposition = RecordDisposition.CURRENT,
    )

    private fun approval(checkpoint: ApprovalId, subject: List<ContentBinding>) = ApprovalDecision(
        checkpoint = checkpoint,
        subject = subject,
        value = DecisionValue.APPROVED,
        feedback = null,
        decidedAt = Instant.parse("2026-12-12T00:00:00Z"),
    )

    private fun binding(path: String, hash: Char) = ContentBinding(path, ArtifactHash(hash.toString().repeat(64)))

    private fun sorted(bindings: List<ContentBinding>) = bindings.sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
}

package dev.sdd.harness.core.authoring

import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.QuestionRoundId
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class AuthoringDeciderTest {
    private val proposalId = AuthoringArtifactId("proposal")
    private val specsId = AuthoringArtifactId("specs")
    private val designId = AuthoringArtifactId("design")
    private val tasksId = AuthoringArtifactId("tasks")
    private val decider = AuthoringDecider()

    @Test
    fun `missing project context requires project exploration`() {
        assertEquals(
            AuthoringNext.ProjectExplorationRequired,
            decider.decide(plan(), initialState(), projectContextSatisfied = false),
        )
    }

    @Test
    fun `missing proposal selects proposal execution`() {
        assertEquals(
            AuthoringNext.ExecuteArtifact(proposalId),
            decider.decide(plan(), initialState(), projectContextSatisfied = true),
        )
    }

    @Test
    fun `current proposal requires approval of sorted proposal bindings`() {
        val proposal = revision(
            "proposal",
            1,
            ContentBinding("openspec/changes/sample/proposal-z.md", ArtifactHash("b".repeat(64))),
            ContentBinding("openspec/changes/sample/proposal-a.md", ArtifactHash("a".repeat(64))),
        )
        val state = initialState().copy(revisions = listOf(proposal))

        assertEquals(
            AuthoringNext.ApprovalRequired(
                PROPOSAL_APPROVED,
                proposal.files.sortedBindings(),
            ),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `approved proposal without question review selects question review`() {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val state = initialState().copy(
            revisions = listOf(proposal),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )

        assertEquals(
            AuthoringNext.ExecuteQuestionReview,
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `approved proposal with unanswered questions needs user input`() {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val round = questionRound(
            boundInputs = proposal.files,
            questions = listOf(
                AuthoringQuestion(
                    id = "api-shape",
                    text = "Which API shape is required?",
                    rationale = "The answer changes the requirements.",
                    options = listOf("sync", "async"),
                    allowsFreeForm = false,
                ),
            ),
        )
        val state = initialState().copy(
            revisions = listOf(proposal),
            questionRounds = listOf(round),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )

        assertEquals(
            AuthoringNext.NeedsUserInput(round.id),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `approved proposal with resolved questions selects specs before design`() {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val state = initialState().copy(
            revisions = listOf(proposal),
            questionRounds = listOf(resolvedEmptyRound(proposal.files)),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )

        assertEquals(
            AuthoringNext.ExecuteArtifact(specsId),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `answered follow-up questions resume requested artifacts in stable order`() {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val round = questionRound(
            boundInputs = proposal.files,
            questions = listOf(
                AuthoringQuestion(
                    id = "storage",
                    text = "Which storage boundary is required?",
                    rationale = "The answer changes planning artifacts.",
                    options = emptyList(),
                    allowsFreeForm = true,
                ),
            ),
            answers = listOf(AuthoringAnswer("storage", "filesystem")),
            resumeArtifacts = listOf(designId, specsId),
            requestedRevision = 2,
        )
        val state = initialState().copy(
            revisions = listOf(proposal),
            questionRounds = listOf(round),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )

        assertEquals(
            AuthoringNext.ResumeAfterQuestions(
                roundId = round.id,
                artifactIds = listOf(designId, specsId),
                revision = 2,
            ),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `successful resumed submission advances to the next planning artifact`() {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val specs = revision("specs", 2, binding("specs/feature.md", 'b'))
        val resumedRound = questionRound(
            boundInputs = proposal.files,
            questions = listOf(
                AuthoringQuestion(
                    id = "scope",
                    text = "What is in scope?",
                    rationale = "The answer changes the specification.",
                    options = emptyList(),
                    allowsFreeForm = true,
                ),
            ),
            answers = listOf(AuthoringAnswer("scope", "authoring only")),
            resumeArtifacts = listOf(specsId),
            requestedRevision = 2,
            disposition = RecordDisposition.SUPERSEDED,
        )
        val state = initialState().copy(
            revisions = listOf(proposal, specs),
            questionRounds = listOf(resumedRound),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )

        assertEquals(
            AuthoringNext.ExecuteArtifact(designId),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `complete planning artifacts require planning approval with sorted subject`() {
        val fixture = planningFixture()

        assertEquals(
            AuthoringNext.ApprovalRequired(
                PLANNING_APPROVED,
                (fixture.specs.files + fixture.design.files).sortedBindings(),
            ),
            decider.decide(plan(), fixture.state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `approved planning bundle selects tasks`() {
        val fixture = planningFixture()
        val planningSubject = (fixture.specs.files + fixture.design.files).sortedBindings()
        val state = fixture.state.copy(
            decisions = fixture.state.decisions + approved(PLANNING_APPROVED, planningSubject),
        )

        assertEquals(
            AuthoringNext.ExecuteArtifact(tasksId),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `current tasks require tasks approval bound to planning and tasks`() {
        val fixture = planningFixture()
        val tasks = revision("tasks", 1, binding("tasks.md", 'd'))
        val planningSubject = (fixture.specs.files + fixture.design.files).sortedBindings()
        val state = fixture.state.copy(
            revisions = fixture.state.revisions + tasks,
            decisions = fixture.state.decisions + approved(PLANNING_APPROVED, planningSubject),
        )

        assertEquals(
            AuthoringNext.ApprovalRequired(
                TASKS_APPROVED,
                (planningSubject + tasks.files).sortedBindings(),
            ),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `current planning rejection schedules planning artifacts for revision`() {
        val fixture = planningFixture()
        val planningSubject = (fixture.specs.files + fixture.design.files).sortedBindings()
        val state = fixture.state.copy(
            decisions = fixture.state.decisions + rejected(PLANNING_APPROVED, planningSubject),
        )

        assertEquals(
            AuthoringNext.ReviseCheckpoint(
                checkpoint = PLANNING_APPROVED,
                artifactIds = listOf(designId, specsId),
            ),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `stale rejection does not affect the current proposal subject`() {
        val oldProposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val currentProposal = revision("proposal", 2, binding("proposal.md", 'b'))
        val state = initialState().copy(
            revisions = listOf(
                oldProposal.copy(disposition = RecordDisposition.SUPERSEDED),
                currentProposal,
            ),
            decisions = listOf(rejected(PROPOSAL_APPROVED, oldProposal.files)),
        )

        assertEquals(
            AuthoringNext.ApprovalRequired(PROPOSAL_APPROVED, currentProposal.files.sortedBindings()),
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    @Test
    fun `approved proposal planning and tasks are ready for delivery`() {
        val fixture = planningFixture()
        val tasks = revision("tasks", 1, binding("tasks.md", 'd'))
        val planningSubject = (fixture.specs.files + fixture.design.files).sortedBindings()
        val tasksSubject = (planningSubject + tasks.files).sortedBindings()
        val state = fixture.state.copy(
            revisions = fixture.state.revisions + tasks,
            decisions = fixture.state.decisions + listOf(
                approved(PLANNING_APPROVED, planningSubject),
                approved(TASKS_APPROVED, tasksSubject),
            ),
        )

        assertEquals(
            AuthoringNext.ReadyForDelivery,
            decider.decide(plan(), state, projectContextSatisfied = true),
        )
    }

    private fun plan(): AuthoringPlan = AuthoringPlan(
        schema = SchemaIdentity("spec-driven", ArtifactHash("f".repeat(64))),
        artifacts = listOf(
            AuthoringArtifactNode(proposalId, emptySet(), listOf(GeneratedTarget("proposal.md", false))),
            AuthoringArtifactNode(specsId, setOf(proposalId), listOf(GeneratedTarget("specs/*.md", true))),
            AuthoringArtifactNode(designId, setOf(specsId), listOf(GeneratedTarget("design.md", false))),
            AuthoringArtifactNode(tasksId, setOf(specsId, designId), listOf(GeneratedTarget("tasks.md", false))),
        ),
        mapping = SemanticArtifactMapping(
            proposal = proposalId,
            requirements = setOf(specsId),
            design = setOf(designId),
            tasks = tasksId,
        ),
        planningApprovalArtifacts = setOf(designId, specsId),
    )

    private fun initialState(): AuthoringState = AuthoringState(
        changeId = ChangeId("sample"),
        schemaName = "spec-driven",
        mappingHash = ArtifactHash("1".repeat(64)),
        graphHash = ArtifactHash("2".repeat(64)),
        intake = binding(".sdd/changes/sample/intake.md", '0'),
        revisions = emptyList(),
        questionRounds = emptyList(),
        decisions = emptyList(),
    )

    private fun planningFixture(): PlanningFixture {
        val proposal = revision("proposal", 1, binding("proposal.md", 'a'))
        val specs = revision("specs", 1, binding("specs/feature.md", 'b'))
        val design = revision("design", 1, binding("design.md", 'c'))
        val state = initialState().copy(
            revisions = listOf(proposal, design, specs),
            questionRounds = listOf(resolvedEmptyRound(proposal.files)),
            decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
        )
        return PlanningFixture(state, specs, design)
    }

    private fun revision(
        artifactId: String,
        revision: Int,
        vararg files: ContentBinding,
    ): ArtifactRevision = ArtifactRevision(
        artifactId = AuthoringArtifactId(artifactId),
        revision = revision,
        files = files.toList(),
        producer = RevisionProducer.AGENT,
        executionId = ExecutionId("exec-$artifactId-$revision"),
    )

    private fun resolvedEmptyRound(boundInputs: List<ContentBinding>): QuestionRound = questionRound(
        boundInputs = boundInputs,
        questions = emptyList(),
    )

    private fun questionRound(
        boundInputs: List<ContentBinding>,
        questions: List<AuthoringQuestion>,
        answers: List<AuthoringAnswer> = emptyList(),
        resumeArtifacts: List<AuthoringArtifactId> = emptyList(),
        requestedRevision: Int? = null,
        disposition: RecordDisposition = RecordDisposition.CURRENT,
    ): QuestionRound = QuestionRound(
        id = QuestionRoundId("round-1"),
        roundHash = ArtifactHash("e".repeat(64)),
        boundInputs = boundInputs,
        questions = questions,
        answers = answers,
        resumeArtifacts = resumeArtifacts,
        requestedRevision = requestedRevision,
        disposition = disposition,
    )

    private fun approved(checkpoint: ApprovalId, subject: List<ContentBinding>): ApprovalDecision = decision(
        checkpoint,
        subject,
        DecisionValue.APPROVED,
        feedback = null,
    )

    private fun rejected(checkpoint: ApprovalId, subject: List<ContentBinding>): ApprovalDecision = decision(
        checkpoint,
        subject,
        DecisionValue.REJECTED,
        feedback = "Revise this checkpoint.",
    )

    private fun decision(
        checkpoint: ApprovalId,
        subject: List<ContentBinding>,
        value: DecisionValue,
        feedback: String?,
    ): ApprovalDecision = ApprovalDecision(
        checkpoint = checkpoint,
        subject = subject,
        value = value,
        feedback = feedback,
        decidedAt = Instant.parse("2026-09-18T00:00:00Z"),
    )

    private fun binding(path: String, hashCharacter: Char): ContentBinding = ContentBinding(
        path = path,
        hash = ArtifactHash(hashCharacter.toString().repeat(64)),
    )

    private fun List<ContentBinding>.sortedBindings(): List<ContentBinding> =
        sortedWith(compareBy(ContentBinding::path, { it.hash.value }))

    private data class PlanningFixture(
        val state: AuthoringState,
        val specs: ArtifactRevision,
        val design: ArtifactRevision,
    )
}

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
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AuthoringInvalidatorTest {
    private val invalidator = AuthoringInvalidator()

    @Test
    fun `source drift supersedes current authoring work but preserves audit history`() {
        val original = completeState()

        val updated = invalidator.sourceDrift(original)

        assertTrue(updated.revisions.all { it.disposition == RecordDisposition.SUPERSEDED })
        assertTrue(updated.questionRounds.all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(original.decisions, updated.decisions)
        assertEquals(original.revisions.size, updated.revisions.size)
    }

    @Test
    fun `proposal revision supersedes questions planning tasks and every approval`() {
        val original = completeState()

        val updated = invalidator.revise(
            plan(),
            original,
            revision("proposal", 2, "proposal.md", 'f'),
        )

        assertEquals(
            listOf(2),
            updated.revisions
                .filter { it.artifactId.value == "proposal" && it.disposition == RecordDisposition.CURRENT }
                .map { it.revision },
        )
        assertTrue(updated.questionRounds.all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(emptyList(), currentApprovedCheckpoints(updated))
        assertTrue(
            updated.revisions
                .filter { it.artifactId.value in setOf("specs", "design", "tasks") }
                .all { it.disposition == RecordDisposition.SUPERSEDED },
        )
        assertEquals(original.decisions, updated.decisions)
        assertEquals(original.revisions.size + 1, updated.revisions.size)
    }

    @Test
    fun `requirements revision supersedes dependent design and tasks`() {
        val original = completeState()

        val updated = invalidator.revise(
            plan(),
            original,
            revision("specs", 2, "specs/feature.md", 'f'),
        )

        assertCurrentRevisions(updated, "proposal" to 1, "specs" to 2)
        assertTrue(updated.revisionsFor("design").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertTrue(updated.revisionsFor("tasks").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(RecordDisposition.CURRENT, updated.questionRounds.single().disposition)
        assertEquals(listOf(PROPOSAL_APPROVED), currentApprovedCheckpoints(updated))
        assertEquals(original.revisions.size + 1, updated.revisions.size)
        assertEquals(original.decisions, updated.decisions)
    }

    @Test
    fun `design revision supersedes tasks but preserves requirements`() {
        val original = completeState()

        val updated = invalidator.revise(
            plan(),
            original,
            revision("design", 2, "design.md", 'f'),
        )

        assertCurrentRevisions(updated, "proposal" to 1, "specs" to 1, "design" to 2)
        assertTrue(updated.revisionsFor("tasks").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(listOf(PROPOSAL_APPROVED), currentApprovedCheckpoints(updated))
        assertEquals(original.revisions.size + 1, updated.revisions.size)
    }

    @Test
    fun `tasks revision invalidates only tasks approval`() {
        val original = completeState()

        val updated = invalidator.revise(
            plan(),
            original,
            revision("tasks", 2, "tasks.md", 'f'),
        )

        assertCurrentRevisions(
            updated,
            "proposal" to 1,
            "specs" to 1,
            "design" to 1,
            "tasks" to 2,
        )
        assertEquals(
            listOf(PROPOSAL_APPROVED, PLANNING_APPROVED),
            currentApprovedCheckpoints(updated),
        )
        assertEquals(original.questionRounds, updated.questionRounds)
        assertEquals(original.decisions, updated.decisions)
    }

    @Test
    fun `new answer round supersedes prior rounds and artifacts that consume its answers`() {
        val original = completeState().copy(
            questionRounds = listOf(
                questionRound(
                    id = "round-1",
                    resumeArtifacts = listOf(artifactId("specs")),
                ),
            ),
        )
        val replacement = questionRound(
            id = "round-2",
            resumeArtifacts = listOf(artifactId("specs")),
        )

        val updated = invalidator.replaceQuestionRound(plan(), original, replacement)

        assertEquals(2, updated.questionRounds.size)
        assertEquals(RecordDisposition.SUPERSEDED, updated.questionRounds.first().disposition)
        assertSame(replacement, updated.questionRounds.last())
        assertCurrentRevisions(updated, "proposal" to 1)
        assertTrue(updated.revisionsFor("specs").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertTrue(updated.revisionsFor("design").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertTrue(updated.revisionsFor("tasks").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(listOf(PROPOSAL_APPROVED), currentApprovedCheckpoints(updated))
        assertEquals(
            original.revisions.map { it.historicalIdentity() },
            updated.revisions.take(original.revisions.size).map { it.historicalIdentity() },
        )
        assertEquals(original.decisions, updated.decisions)
    }

    @Test
    fun `requested artifact revision supersedes the answered round that resumed it`() {
        val answeredRound = QuestionRound(
            id = QuestionRoundId("round-2"),
            roundHash = ArtifactHash("2".repeat(64)),
            boundInputs = listOf(ContentBinding("proposal.md", ArtifactHash("a".repeat(64)))),
            questions = listOf(
                AuthoringQuestion(
                    id = "api-style",
                    text = "Choose the API style",
                    rationale = "The answer changes requirements",
                    options = listOf("REST", "GraphQL"),
                    allowsFreeForm = false,
                ),
            ),
            answers = listOf(AuthoringAnswer("api-style", "REST")),
            resumeArtifacts = listOf(artifactId("specs")),
            requestedRevision = 2,
        )
        val waiting = invalidator.replaceQuestionRound(plan(), completeState(), answeredRound)

        val updated = invalidator.revise(
            plan(),
            waiting,
            revision("specs", 2, "specs/feature.md", 'f'),
        )

        assertTrue(updated.questionRounds.all { it.disposition == RecordDisposition.SUPERSEDED })
        assertCurrentRevisions(updated, "proposal" to 1, "specs" to 2)
    }

    @Test
    fun `requested artifact revision does not consume an unanswered round`() {
        val unansweredRound = QuestionRound(
            id = QuestionRoundId("round-2"),
            roundHash = ArtifactHash("2".repeat(64)),
            boundInputs = listOf(ContentBinding("proposal.md", ArtifactHash("a".repeat(64)))),
            questions = listOf(
                AuthoringQuestion(
                    id = "api-style",
                    text = "Choose the API style",
                    rationale = "The answer changes requirements",
                    options = listOf("REST", "GraphQL"),
                    allowsFreeForm = false,
                ),
            ),
            answers = emptyList(),
            resumeArtifacts = listOf(artifactId("specs")),
            requestedRevision = 2,
        )
        val waiting = invalidator.replaceQuestionRound(plan(), completeState(), unansweredRound)

        val updated = invalidator.revise(
            plan(),
            waiting,
            revision("specs", 2, "specs/feature.md", 'f'),
        )

        assertEquals(RecordDisposition.CURRENT, updated.questionRounds.last().disposition)
        assertEquals(
            AuthoringNext.NeedsUserInput(QuestionRoundId("round-2")),
            AuthoringDecider().decide(plan(), updated, projectContextSatisfied = true),
        )
    }

    @Test
    fun `planning rejection appends decision preserves planning inputs and supersedes only tasks`() {
        val original = completeState()
        val planningSubject = currentPlanningSubject(original)
        val rejection = ApprovalDecision(
            checkpoint = PLANNING_APPROVED,
            subject = planningSubject,
            value = DecisionValue.REJECTED,
            feedback = "Clarify the recovery boundary.",
            decidedAt = Instant.parse("2026-09-18T01:00:00Z"),
        )

        val updated = invalidator.reject(plan(), original, rejection)

        assertEquals(original.decisions + rejection, updated.decisions)
        assertCurrentRevisions(updated, "proposal" to 1, "specs" to 1, "design" to 1)
        assertTrue(updated.revisionsFor("tasks").all { it.disposition == RecordDisposition.SUPERSEDED })
        assertEquals(
            original.revisions.map { it.historicalIdentity() },
            updated.revisions.map { it.historicalIdentity() },
        )
        assertEquals("Clarify the recovery boundary.", updated.decisions.last().feedback)
        assertEquals(
            AuthoringNext.ReviseCheckpoint(
                checkpoint = PLANNING_APPROVED,
                artifactIds = listOf(artifactId("design"), artifactId("specs")),
            ),
            AuthoringDecider().decide(plan(), updated, projectContextSatisfied = true),
        )
    }

    @Test
    fun `proposal rejection works before planning artifacts exist`() {
        val proposal = revision("proposal", 1, "proposal.md", 'a')
        val original = completeState().copy(
            revisions = listOf(proposal),
            questionRounds = listOf(questionRound("round-1")),
            decisions = emptyList(),
        )
        val rejection = ApprovalDecision(
            checkpoint = PROPOSAL_APPROVED,
            subject = proposal.files,
            value = DecisionValue.REJECTED,
            feedback = "Clarify the proposal.",
            decidedAt = Instant.parse("2026-09-18T01:00:00Z"),
        )

        val updated = invalidator.reject(plan(), original, rejection)

        assertCurrentRevisions(updated, "proposal" to 1)
        assertEquals(RecordDisposition.SUPERSEDED, updated.questionRounds.single().disposition)
        assertEquals(
            AuthoringNext.ReviseCheckpoint(PROPOSAL_APPROVED, listOf(artifactId("proposal"))),
            AuthoringDecider().decide(plan(), updated, projectContextSatisfied = true),
        )
    }

    @Test
    fun `tasks rejection preserves every current artifact`() {
        val original = completeState()
        val tasksSubject = (
            currentPlanningSubject(original) +
                requireNotNull(original.currentRevision("tasks")).files
            ).sortedBindings()
        val rejection = ApprovalDecision(
            checkpoint = TASKS_APPROVED,
            subject = tasksSubject,
            value = DecisionValue.REJECTED,
            feedback = "Split the delivery tasks.",
            decidedAt = Instant.parse("2026-09-18T01:00:00Z"),
        )

        val updated = invalidator.reject(plan(), original, rejection)

        assertCurrentRevisions(
            updated,
            "proposal" to 1,
            "specs" to 1,
            "design" to 1,
            "tasks" to 1,
        )
        assertEquals(
            AuthoringNext.ReviseCheckpoint(TASKS_APPROVED, listOf(artifactId("tasks"))),
            AuthoringDecider().decide(plan(), updated, projectContextSatisfied = true),
        )
    }

    private fun plan(): AuthoringPlan = AuthoringPlan(
        schema = SchemaIdentity("spec-driven", ArtifactHash("9".repeat(64))),
        artifacts = listOf(
            AuthoringArtifactNode(artifactId("proposal"), emptySet(), emptyList()),
            AuthoringArtifactNode(artifactId("specs"), setOf(artifactId("proposal")), emptyList()),
            AuthoringArtifactNode(artifactId("design"), setOf(artifactId("specs")), emptyList()),
            AuthoringArtifactNode(
                artifactId("tasks"),
                setOf(artifactId("specs"), artifactId("design")),
                emptyList(),
            ),
        ),
        mapping = SemanticArtifactMapping(
            proposal = artifactId("proposal"),
            requirements = setOf(artifactId("specs")),
            design = setOf(artifactId("design")),
            tasks = artifactId("tasks"),
        ),
        planningApprovalArtifacts = setOf(artifactId("specs"), artifactId("design")),
    )

    private fun completeState(): AuthoringState {
        val proposal = revision("proposal", 1, "proposal.md", 'a')
        val specs = revision("specs", 1, "specs/feature.md", 'b')
        val design = revision("design", 1, "design.md", 'c')
        val tasks = revision("tasks", 1, "tasks.md", 'd')
        val planningSubject = (specs.files + design.files).sortedBindings()
        val tasksSubject = (planningSubject + tasks.files).sortedBindings()
        return AuthoringState(
            changeId = ChangeId("sample"),
            schemaName = "spec-driven",
            mappingHash = ArtifactHash("1".repeat(64)),
            graphHash = ArtifactHash("2".repeat(64)),
            intake = ContentBinding(".sdd/changes/sample/intake.md", ArtifactHash("0".repeat(64))),
            revisions = listOf(proposal, specs, design, tasks),
            questionRounds = listOf(questionRound("round-1")),
            decisions = listOf(
                approved(PROPOSAL_APPROVED, proposal.files),
                approved(PLANNING_APPROVED, planningSubject),
                approved(TASKS_APPROVED, tasksSubject),
            ),
        )
    }

    private fun revision(
        artifact: String,
        revision: Int,
        path: String,
        hashCharacter: Char,
    ): ArtifactRevision = ArtifactRevision(
        artifactId = artifactId(artifact),
        revision = revision,
        files = listOf(ContentBinding(path, ArtifactHash(hashCharacter.toString().repeat(64)))),
        producer = RevisionProducer.AGENT,
        executionId = ExecutionId("exec-$artifact-$revision"),
    )

    private fun questionRound(
        id: String,
        resumeArtifacts: List<AuthoringArtifactId> = emptyList(),
    ): QuestionRound = QuestionRound(
        id = QuestionRoundId(id),
        roundHash = ArtifactHash(id.last().toString().repeat(64)),
        boundInputs = listOf(ContentBinding("proposal.md", ArtifactHash("a".repeat(64)))),
        questions = emptyList(),
        answers = emptyList(),
        resumeArtifacts = resumeArtifacts,
        requestedRevision = if (resumeArtifacts.isEmpty()) null else 2,
    )

    private fun approved(
        checkpoint: ApprovalId,
        subject: List<ContentBinding>,
    ): ApprovalDecision = ApprovalDecision(
        checkpoint = checkpoint,
        subject = subject,
        value = DecisionValue.APPROVED,
        feedback = null,
        decidedAt = Instant.parse("2026-09-18T00:00:00Z"),
    )

    private fun currentApprovedCheckpoints(state: AuthoringState): List<ApprovalId> {
        val subjects = buildMap {
            state.currentRevision("proposal")?.let { put(PROPOSAL_APPROVED, it.files.sortedBindings()) }
            val planning = currentPlanningSubject(state)
            if (planning.size == 2) put(PLANNING_APPROVED, planning)
            state.currentRevision("tasks")?.let { tasks ->
                if (planning.size == 2) put(TASKS_APPROVED, (planning + tasks.files).sortedBindings())
            }
        }
        return state.decisions
            .filter { it.value == DecisionValue.APPROVED }
            .filter { decision -> subjects[decision.checkpoint] == decision.subject.sortedBindings() }
            .map(ApprovalDecision::checkpoint)
    }

    private fun currentPlanningSubject(state: AuthoringState): List<ContentBinding> =
        listOfNotNull(state.currentRevision("specs"), state.currentRevision("design"))
            .flatMap(ArtifactRevision::files)
            .sortedBindings()

    private fun assertCurrentRevisions(
        state: AuthoringState,
        vararg expected: Pair<String, Int>,
    ) {
        assertEquals(
            expected.toMap(),
            state.revisions
                .filter { it.disposition == RecordDisposition.CURRENT }
                .associate { it.artifactId.value to it.revision },
        )
    }

    private fun AuthoringState.currentRevision(artifact: String): ArtifactRevision? =
        revisions.lastOrNull {
            it.artifactId == artifactId(artifact) && it.disposition == RecordDisposition.CURRENT
        }

    private fun AuthoringState.revisionsFor(artifact: String): List<ArtifactRevision> =
        revisions.filter { it.artifactId == artifactId(artifact) }

    private fun ArtifactRevision.historicalIdentity(): ArtifactRevision =
        copy(disposition = RecordDisposition.CURRENT)

    private fun artifactId(value: String): AuthoringArtifactId = AuthoringArtifactId(value)

    private fun List<ContentBinding>.sortedBindings(): List<ContentBinding> =
        sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
}

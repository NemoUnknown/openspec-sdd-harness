package dev.sdd.harness.core.authoring

import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.AuthoringArtifactId

public class AuthoringInvalidator {
    public fun sourceDrift(state: AuthoringState): AuthoringState = state.copy(
        revisions = state.revisions.map { revision ->
            if (revision.disposition == RecordDisposition.CURRENT) revision.copy(disposition = RecordDisposition.SUPERSEDED)
            else revision
        },
        questionRounds = supersedeCurrentRounds(state.questionRounds),
    )

    public fun revise(
        plan: AuthoringPlan,
        state: AuthoringState,
        revision: ArtifactRevision,
    ): AuthoringState {
        require(revision.disposition == RecordDisposition.CURRENT) {
            "A new revision must be current"
        }
        require(plan.artifacts.any { it.id == revision.artifactId }) {
            "Revision artifact is not present in the authoring plan"
        }

        val affectedArtifacts = descendantsIncluding(plan, setOf(revision.artifactId))
        val revisedState = state.copy(
            revisions = supersedeCurrentRevisions(state.revisions, affectedArtifacts) + revision,
            questionRounds = if (revision.artifactId == plan.mapping.proposal) {
                supersedeCurrentRounds(state.questionRounds)
            } else {
                state.questionRounds.supersedeRequestedBy(revision)
            },
        )
        return revisedState
    }

    public fun replaceQuestionRound(
        plan: AuthoringPlan,
        state: AuthoringState,
        round: QuestionRound,
    ): AuthoringState {
        require(round.disposition == RecordDisposition.CURRENT) {
            "A replacement question round must be current"
        }

        val resumedArtifacts = buildSet {
            state.questionRounds
                .filter { it.disposition == RecordDisposition.CURRENT }
                .flatMapTo(this) { it.resumeArtifacts }
            addAll(round.resumeArtifacts)
        }
        val affectedArtifacts = descendantsIncluding(plan, resumedArtifacts)
        return state.copy(
            revisions = supersedeCurrentRevisions(state.revisions, affectedArtifacts),
            questionRounds = supersedeCurrentRounds(state.questionRounds) + round,
        )
    }

    public fun reject(
        plan: AuthoringPlan,
        state: AuthoringState,
        decision: ApprovalDecision,
    ): AuthoringState {
        require(decision.value == DecisionValue.REJECTED) {
            "Invalidation rejection requires a rejected decision"
        }

        val checkpointArtifacts = checkpointArtifacts(plan, decision.checkpoint)
        val expectedSubject = checkpointSubject(plan, state, decision.checkpoint)
        require(decision.subject.sortedBindings() == expectedSubject) {
            "Rejection subject does not match the current checkpoint"
        }

        val downstreamArtifacts = descendantsIncluding(plan, checkpointArtifacts) - checkpointArtifacts
        return state.copy(
            revisions = supersedeCurrentRevisions(state.revisions, downstreamArtifacts),
            questionRounds = if (decision.checkpoint == PROPOSAL_APPROVED) {
                supersedeCurrentRounds(state.questionRounds)
            } else {
                state.questionRounds
            },
            decisions = state.decisions + decision,
        )
    }

    private fun checkpointArtifacts(
        plan: AuthoringPlan,
        checkpoint: ApprovalId,
    ): Set<AuthoringArtifactId> = when (checkpoint) {
        PROPOSAL_APPROVED -> setOf(plan.mapping.proposal)
        PLANNING_APPROVED -> plan.planningApprovalArtifacts
        TASKS_APPROVED -> setOf(plan.mapping.tasks)
        else -> throw IllegalArgumentException("Unknown authoring checkpoint")
    }

    private fun checkpointSubject(
        plan: AuthoringPlan,
        state: AuthoringState,
        checkpoint: ApprovalId,
    ): List<ContentBinding> {
        val currentRevisions = state.revisions
            .filter { it.disposition == RecordDisposition.CURRENT }
            .groupBy(ArtifactRevision::artifactId)
            .mapValues { (_, revisions) -> revisions.maxBy(ArtifactRevision::revision) }

        return when (checkpoint) {
            PROPOSAL_APPROVED -> requireNotNull(currentRevisions[plan.mapping.proposal]) {
                "Proposal has no current revision"
            }.files.sortedBindings()

            PLANNING_APPROVED -> planningSubject(plan, currentRevisions)
            TASKS_APPROVED -> {
                val tasks = requireNotNull(currentRevisions[plan.mapping.tasks]) {
                    "Tasks have no current revision"
                }
                (planningSubject(plan, currentRevisions) + tasks.files).sortedBindings()
            }

            else -> throw IllegalArgumentException("Unknown authoring checkpoint")
        }
    }

    private fun planningSubject(
        plan: AuthoringPlan,
        currentRevisions: Map<AuthoringArtifactId, ArtifactRevision>,
    ): List<ContentBinding> = plan.planningApprovalArtifacts
        .sortedBy { it.value }
        .flatMap { artifactId ->
            requireNotNull(currentRevisions[artifactId]) {
                "Checkpoint artifact ${artifactId.value} has no current revision"
            }.files
        }
        .sortedBindings()

    private fun descendantsIncluding(
        plan: AuthoringPlan,
        roots: Set<AuthoringArtifactId>,
    ): Set<AuthoringArtifactId> {
        if (roots.isEmpty()) return emptySet()

        val knownArtifacts = plan.artifacts.mapTo(mutableSetOf(), AuthoringArtifactNode::id)
        require(knownArtifacts.containsAll(roots)) {
            "Invalidation root is not present in the authoring plan"
        }
        val dependents = buildMap<AuthoringArtifactId, MutableSet<AuthoringArtifactId>> {
            plan.artifacts.forEach { node ->
                node.requires.forEach { required ->
                    getOrPut(required) { linkedSetOf() }.add(node.id)
                }
            }
        }
        val affected = linkedSetOf<AuthoringArtifactId>()
        val pending = ArrayDeque(roots.sortedBy { it.value })
        while (pending.isNotEmpty()) {
            val artifactId = pending.removeFirst()
            if (!affected.add(artifactId)) continue
            dependents[artifactId]
                .orEmpty()
                .sortedBy { it.value }
                .forEach(pending::addLast)
        }
        return affected
    }

    private fun supersedeCurrentRevisions(
        revisions: List<ArtifactRevision>,
        affectedArtifacts: Set<AuthoringArtifactId>,
    ): List<ArtifactRevision> = revisions.map { revision ->
        if (
            revision.disposition == RecordDisposition.CURRENT &&
            revision.artifactId in affectedArtifacts
        ) {
            revision.copy(disposition = RecordDisposition.SUPERSEDED)
        } else {
            revision
        }
    }

    private fun supersedeCurrentRounds(rounds: List<QuestionRound>): List<QuestionRound> =
        rounds.map { round ->
            if (round.disposition == RecordDisposition.CURRENT) {
                round.copy(disposition = RecordDisposition.SUPERSEDED)
            } else {
                round
            }
        }

    private fun List<QuestionRound>.supersedeRequestedBy(
        revision: ArtifactRevision,
    ): List<QuestionRound> = map { round ->
        if (
            round.disposition == RecordDisposition.CURRENT &&
            round.isResolved() &&
            revision.artifactId in round.resumeArtifacts &&
            revision.revision == round.requestedRevision
        ) {
            round.copy(disposition = RecordDisposition.SUPERSEDED)
        } else {
            round
        }
    }

    private fun QuestionRound.isResolved(): Boolean {
        if (questions.isEmpty()) return true
        val answerCounts = answers.groupingBy { it.questionId }.eachCount()
        return questions.all { answerCounts[it.id] == 1 }
    }

    private fun List<ContentBinding>.sortedBindings(): List<ContentBinding> =
        sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
}

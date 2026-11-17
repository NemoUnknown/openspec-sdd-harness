package dev.sdd.harness.core.authoring

import dev.sdd.harness.core.id.ApprovalId
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.QuestionRoundId

public val PROPOSAL_APPROVED: ApprovalId = ApprovalId("proposal-approved")
public val PLANNING_APPROVED: ApprovalId = ApprovalId("planning-approved")
public val TASKS_APPROVED: ApprovalId = ApprovalId("tasks-approved")

public sealed interface AuthoringNext {
    public data object ProjectExplorationRequired : AuthoringNext

    public data class ExecuteArtifact(
        val artifactId: AuthoringArtifactId,
    ) : AuthoringNext

    public data object ExecuteQuestionReview : AuthoringNext

    public data class NeedsUserInput(
        val roundId: QuestionRoundId,
    ) : AuthoringNext

    public data class ResumeAfterQuestions(
        val roundId: QuestionRoundId,
        val artifactIds: List<AuthoringArtifactId>,
        val revision: Int,
    ) : AuthoringNext

    public data class ApprovalRequired(
        val checkpoint: ApprovalId,
        val subject: List<ContentBinding>,
    ) : AuthoringNext

    public data class ReviseCheckpoint(
        val checkpoint: ApprovalId,
        val artifactIds: List<AuthoringArtifactId>,
    ) : AuthoringNext

    public data class Blocked(
        val reasons: List<String>,
    ) : AuthoringNext

    public data object ReadyForDelivery : AuthoringNext
}

public class AuthoringDecider {
    public fun decide(
        plan: AuthoringPlan,
        state: AuthoringState,
        projectContextSatisfied: Boolean,
    ): AuthoringNext {
        if (!projectContextSatisfied) return AuthoringNext.ProjectExplorationRequired

        val currentRevisions = currentRevisions(state)
        val proposalId = plan.mapping.proposal
        val proposal = currentRevisions[proposalId]
            ?: return AuthoringNext.ExecuteArtifact(proposalId)
        val proposalSubject = proposal.files.sortedBindings()

        when (latestDecision(state, PROPOSAL_APPROVED, proposalSubject)?.value) {
            DecisionValue.REJECTED -> return AuthoringNext.ReviseCheckpoint(
                checkpoint = PROPOSAL_APPROVED,
                artifactIds = listOf(proposalId),
            )

            DecisionValue.APPROVED -> Unit
            null -> return AuthoringNext.ApprovalRequired(PROPOSAL_APPROVED, proposalSubject)
        }

        val questionOutcome = questionOutcome(state, proposalSubject)
        if (questionOutcome != null) return questionOutcome

        val planningArtifactIds = plan.planningApprovalArtifacts.sortedWith(
            compareBy<AuthoringArtifactId> { id ->
                when (id) {
                    in plan.mapping.requirements -> 0
                    in plan.mapping.design -> 1
                    else -> 2
                }
            }.thenBy { it.value },
        )
        val missingPlanningArtifactIds = planningArtifactIds.filterNot(currentRevisions::containsKey)
        if (missingPlanningArtifactIds.isNotEmpty()) {
            val readyArtifact = nextReadyArtifact(plan, missingPlanningArtifactIds, currentRevisions)
            return if (readyArtifact != null) {
                AuthoringNext.ExecuteArtifact(readyArtifact)
            } else {
                AuthoringNext.Blocked(
                    missingPlanningArtifactIds.map { "Artifact ${it.value} has unmet dependencies" },
                )
            }
        }

        val planningSubject = planningArtifactIds
            .flatMap { currentRevisions.getValue(it).files }
            .sortedBindings()
        when (latestDecision(state, PLANNING_APPROVED, planningSubject)?.value) {
            DecisionValue.REJECTED -> return AuthoringNext.ReviseCheckpoint(
                checkpoint = PLANNING_APPROVED,
                artifactIds = planningArtifactIds.sortedBy { it.value },
            )

            DecisionValue.APPROVED -> Unit
            null -> return AuthoringNext.ApprovalRequired(PLANNING_APPROVED, planningSubject)
        }

        val tasksId = plan.mapping.tasks
        val tasks = currentRevisions[tasksId]
        if (tasks == null) {
            return if (nextReadyArtifact(plan, listOf(tasksId), currentRevisions) == tasksId) {
                AuthoringNext.ExecuteArtifact(tasksId)
            } else {
                AuthoringNext.Blocked(listOf("Artifact ${tasksId.value} has unmet dependencies"))
            }
        }

        val tasksSubject = (planningSubject + tasks.files).sortedBindings()
        return when (latestDecision(state, TASKS_APPROVED, tasksSubject)?.value) {
            DecisionValue.REJECTED -> AuthoringNext.ReviseCheckpoint(
                checkpoint = TASKS_APPROVED,
                artifactIds = listOf(tasksId),
            )

            DecisionValue.APPROVED -> AuthoringNext.ReadyForDelivery
            null -> AuthoringNext.ApprovalRequired(TASKS_APPROVED, tasksSubject)
        }
    }

    private fun currentRevisions(state: AuthoringState): Map<AuthoringArtifactId, ArtifactRevision> =
        state.revisions
            .filter { it.disposition == RecordDisposition.CURRENT }
            .groupBy(ArtifactRevision::artifactId)
            .mapValues { (_, revisions) -> revisions.maxBy(ArtifactRevision::revision) }

    private fun latestDecision(
        state: AuthoringState,
        checkpoint: ApprovalId,
        subject: List<ContentBinding>,
    ): ApprovalDecision? = state.decisions.lastOrNull { decision ->
        decision.checkpoint == checkpoint && decision.subject.sortedBindings() == subject
    }

    private fun questionOutcome(
        state: AuthoringState,
        proposalSubject: List<ContentBinding>,
    ): AuthoringNext? {
        val round = state.questionRounds.lastOrNull { it.boundInputs.sortedBindings() == proposalSubject }
            ?: return AuthoringNext.ExecuteQuestionReview

        if (!round.isResolved()) {
            return if (round.disposition == RecordDisposition.CURRENT) {
                AuthoringNext.NeedsUserInput(round.id)
            } else {
                AuthoringNext.ExecuteQuestionReview
            }
        }

        if (round.disposition == RecordDisposition.CURRENT && round.resumeArtifacts.isNotEmpty()) {
            val requestedRevision = round.requestedRevision
                ?: return AuthoringNext.Blocked(listOf("Question round ${round.id.value} has no requested revision"))
            return AuthoringNext.ResumeAfterQuestions(
                roundId = round.id,
                artifactIds = round.resumeArtifacts.sortedBy { it.value },
                revision = requestedRevision,
            )
        }

        return null
    }

    private fun QuestionRound.isResolved(): Boolean {
        if (questions.isEmpty()) return true
        val questionIds = questions.map(AuthoringQuestion::id)
        if (questionIds.distinct().size != questionIds.size) return false
        if (answers.size != questionIds.size) return false
        return answers.groupingBy(AuthoringAnswer::questionId).eachCount() == questionIds.associateWith { 1 }
    }

    private fun nextReadyArtifact(
        plan: AuthoringPlan,
        candidates: List<AuthoringArtifactId>,
        currentRevisions: Map<AuthoringArtifactId, ArtifactRevision>,
    ): AuthoringArtifactId? {
        val nodes = plan.artifacts.associateBy(AuthoringArtifactNode::id)
        return candidates
            .firstOrNull { candidate ->
                nodes[candidate]?.requires?.all(currentRevisions::containsKey) == true
            }
    }

    private fun List<ContentBinding>.sortedBindings(): List<ContentBinding> =
        sortedWith(compareBy(ContentBinding::path, { it.hash.value }))
}

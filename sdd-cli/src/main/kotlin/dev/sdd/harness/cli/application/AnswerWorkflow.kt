package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.core.authoring.*
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.vcs.RevisionSource
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal class AnswerWorkflow(
    openSpec: OpenSpecCli,
    private val authoringStore: FileAuthoringStore,
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val lock: ChangeLock,
) {
    private val context = AuthoringContext(openSpec)
    private val freshness = AuthoringFreshnessStore()
    private val decider = AuthoringDecider()
    private val drift = AuthoringDriftReconciler(openSpec, authoringStore)

    fun answer(root: Path, changeId: ChangeId, bytes: ByteArray): SddResult<QuestionRound> {
        if (!RuntimeIdentifierPolicy.isValid(changeId.value)) return failure(FailureCode.INVALID_IDENTIFIER, "Invalid change ID")
        val envelope = decode(bytes) ?: return failure(FailureCode.ROLE_OUTPUT_INVALID, "Answer file is invalid")
        return lock.withLock(root, changeId) {
            val loaded = when (val result = authoringStore.load(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value ?: return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Change was not started")
            }
            val resolved = when (val result = context.resolve(root, changeId, loaded.state)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val authoringState = when (val result = drift.reconcileCurrent(root, resolved.plan, loaded.state, changeSource, revisionSource)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val round = authoringState.questionRounds.singleOrNull { it.disposition == RecordDisposition.CURRENT }
                ?: return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "No current question round")
            if (round.id.value != envelope.roundId || round.roundHash.value != envelope.roundHash ||
                round.roundHash != questionRoundHash(round)) {
                return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Question round identity is stale")
            }
            val proposal = authoringState.revisions.lastOrNull {
                it.artifactId == resolved.plan.mapping.proposal && it.disposition == RecordDisposition.CURRENT
            } ?: return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Proposal is no longer current")
            if (round.boundInputs != proposal.files) return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Question inputs changed")
            val baseline = when (val result = freshness.load(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value ?: return@withLock failure(FailureCode.APPROVAL_STALE, "Published proposal freshness is unavailable")
            }
            val revision = when (val result = revisionSource.capture(root)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val bundle = when (val result = changeSource.load(root, changeId)) {
                is SddResult.Failure -> return@withLock result
                is SddResult.Success -> result.value
            }
            val executionId = proposal.executionId ?: baseline.executionId
            if (!baseline.matches(executionId, revision, bundle)) return@withLock failure(FailureCode.APPROVAL_STALE, "Repository or OpenSpec inputs changed")
            val provided = envelope.answers
            if (round.questions.isEmpty() || provided.size != round.questions.size ||
                provided.map { it.questionId }.distinct().size != provided.size ||
                provided.map { it.questionId }.toSet() != round.questions.map { it.id }.toSet()) {
                return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Answer IDs must match the current question set")
            }
            val byId = provided.associateBy { it.questionId }
            val ordered = round.questions.map { question ->
                val value = byId.getValue(question.id).value
                if (value.isBlank() || value.encodeToByteArray().size > 8192 ||
                    (!question.allowsFreeForm && value !in question.options)) {
                    return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Answer violates question constraints")
                }
                AuthoringAnswer(question.id, value)
            }
            if (round.answers.isNotEmpty()) {
                return@withLock if (round.answers == ordered) SddResult.Success(round)
                    else failure(FailureCode.ANSWER_SET_MISMATCH, "Question round already has different answers")
            }
            if (decider.decide(resolved.plan, authoringState, true) != AuthoringNext.NeedsUserInput(round.id)) {
                return@withLock failure(FailureCode.ANSWER_SET_MISMATCH, "Question round is not awaiting answers")
            }
            val updatedRound = round.copy(answers = ordered)
            val state = authoringState.copy(questionRounds = authoringState.questionRounds.map { if (it.id == round.id) updatedRound else it })
            when (val saved = authoringStore.save(root, state)) {
                is SddResult.Failure -> saved
                is SddResult.Success -> SddResult.Success(updatedRound)
            }
        }
    }

    private fun decode(bytes: ByteArray): AnswerEnvelope? = try {
        require(bytes.size <= 65_536)
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        val shape = JSON.parseToJsonElement(text) as JsonObject
        require(shape.keys == setOf("formatVersion", "roundId", "roundHash", "answers"))
        val version = shape.getValue("formatVersion") as JsonPrimitive
        require(!version.isString && version.intOrNull == 1)
        require((shape.getValue("roundId") as JsonPrimitive).isString)
        require((shape.getValue("roundHash") as JsonPrimitive).isString)
        (shape.getValue("answers") as JsonArray).forEach { item ->
            val answer = item as JsonObject
            require(answer.keys == setOf("questionId", "value"))
            require((answer.getValue("questionId") as JsonPrimitive).isString && (answer.getValue("value") as JsonPrimitive).isString)
        }
        JSON.decodeFromString<AnswerEnvelope>(text).also {
            require(it.formatVersion == 1 && RuntimeIdentifierPolicy.isValid(it.roundId) && it.roundHash.matches(Regex("[0-9a-f]{64}")))
        }
    } catch (_: Exception) { null }

    private fun failure(code: FailureCode, message: String): SddResult.Failure = SddResult.Failure(SddFailure(code, message))
    private companion object { val JSON = Json { ignoreUnknownKeys = false; isLenient = false } }
}

@Serializable private data class AnswerEnvelope(val formatVersion: Int, val roundId: String, val roundHash: String, val answers: List<AnswerItem>)
@Serializable private data class AnswerItem(val questionId: String, val value: String)

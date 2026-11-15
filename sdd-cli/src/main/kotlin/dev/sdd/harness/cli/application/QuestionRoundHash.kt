package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.QuestionRound
import dev.sdd.harness.core.id.ArtifactHash
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Canonical version-1 round identity. Answers and disposition are intentionally excluded. */
internal fun questionRoundHash(round: QuestionRound): ArtifactHash {
    val canonical = buildJsonObject {
        put("formatVersion", 1)
        put("roundId", round.id.value)
        put("boundInputs", JsonArray(round.boundInputs.sortedWith(compareBy({ it.path }, { it.hash.value })).map { binding ->
            buildJsonObject { put("path", binding.path); put("hash", binding.hash.value) }
        }))
        put("questions", JsonArray(round.questions.map { question -> buildJsonObject {
            put("id", question.id)
            put("text", question.text)
            put("rationale", question.rationale)
            put("options", JsonArray(question.options.map(::JsonPrimitive)))
            put("allowsFreeForm", question.allowsFreeForm)
        } }))
        put("resumeArtifacts", JsonArray(round.resumeArtifacts.map { it.value }.sorted().map(::JsonPrimitive)))
        put("requestedRevision", round.requestedRevision?.let(::JsonPrimitive) ?: JsonNull)
    }.toString()
    return ArtifactHash(authoringHash(canonical.encodeToByteArray()))
}

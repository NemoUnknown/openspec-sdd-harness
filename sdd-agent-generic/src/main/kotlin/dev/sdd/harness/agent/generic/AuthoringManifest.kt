package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.AuthoringExecutionContract
import dev.sdd.harness.agent.AuthoringExecutionKind
import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.FileSystems
import java.nio.file.Path

internal fun AuthoringExecutionContract.validated(): AuthoringExecutionContract = apply {
    require(revision > 0 && artifactIds.isNotEmpty()) { "Invalid authoring identity" }
    require(artifactIds.distinct().size == artifactIds.size && artifactIds.all { RuntimeIdentifierPolicy.isValid(it.value) }) {
        "Invalid authoring artifact IDs"
    }
    require(listOf(graphHash, instructionHash).all { Regex("[0-9a-f]{64}").matches(it.value) }) { "Invalid authoring hash" }
    require(targets.distinctBy { it.pattern }.size == targets.size) { "Duplicate authoring target" }
    targets.forEach { target ->
        val value = target.pattern
        require(value.isNotBlank() && '\\' !in value && !Regex("^[A-Za-z]:").containsMatchIn(value)) { "Invalid authoring target" }
        val path = Path.of(value)
        require(!path.isAbsolute && path.none { it.toString() == "." || it.toString() == ".." || it.toString().startsWith(".") }) {
            "Invalid authoring target"
        }
        require(path.normalize().joinToString("/") == value) { "Noncanonical authoring target" }
        if (target.glob) FileSystems.getDefault().getPathMatcher("glob:$value")
        else require(value.none { it in "*?[]{}" }) { "Undeclared authoring glob" }
    }
}

internal fun AuthoringExecutionContract.toJson(): AuthoringJson = validated().let {
    AuthoringJson(kind.name, artifactIds.map { it.value }, revision, graphHash.value, instructionHash.value,
        targets.map { GeneratedTargetJson(it.pattern, it.glob) })
}

internal fun AuthoringJson.toContract(): AuthoringExecutionContract = AuthoringExecutionContract(
    AuthoringExecutionKind.valueOf(kind), artifactIds.map(::AuthoringArtifactId), revision,
    ArtifactHash(graphHash), ArtifactHash(instructionHash), targets.map { GeneratedTarget(it.pattern, it.glob) },
).validated()

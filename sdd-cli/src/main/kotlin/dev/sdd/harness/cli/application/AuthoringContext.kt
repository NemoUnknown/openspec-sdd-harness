package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.AuthoringPlan
import dev.sdd.harness.core.authoring.AuthoringState
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import dev.sdd.harness.openspec.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest

internal data class ResolvedAuthoring(val plan: AuthoringPlan, val instructions: Map<AuthoringArtifactId, OpenSpecInstructions>, val status: OpenSpecChangeStatus) {
    fun instructionHash(id: AuthoringArtifactId): ArtifactHash = ArtifactHash(authoringHash(buildString {
        val value = instructions.getValue(id)
        append(value.instruction).append('\n').append(value.template).append('\n')
        value.generatedTargets.forEach { append(it.pattern).append('|').append(it.glob).append('\n') }
        value.dependencyFiles.forEach { append(it).append('\n') }
    }.encodeToByteArray()))
}

internal class AuthoringContext(private val openSpec: OpenSpecCli, private val resolver: AuthoringPlanResolver = AuthoringPlanResolver()) {
    fun resolve(root: Path, changeId: ChangeId, state: AuthoringState): SddResult<ResolvedAuthoring> {
        val status = when (val result = openSpec.status(root, changeId)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (status.changeId != changeId || status.schemaName != state.schemaName) return failure(FailureCode.STALE_CONFIGURATION)
        val instructions = linkedMapOf<AuthoringArtifactId, OpenSpecInstructions>()
        for (artifact in status.artifacts) {
            when (val result = openSpec.instructions(root, changeId, artifact.id)) {
                is SddResult.Failure -> return result
                is SddResult.Success -> instructions[artifact.id] = result.value
            }
        }
        val configPath = root.resolve(".sdd/authoring.json")
        val config = if (Files.exists(configPath, NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(configPath, NOFOLLOW_LINKS) || Files.isSymbolicLink(configPath)) return failure(FailureCode.RUNTIME_DATA_INVALID)
            try { Files.readAllBytes(configPath) } catch (_: Exception) { return failure(FailureCode.IO_FAILURE) }
        } else null
        val plan = when (val result = resolver.resolve(status, instructions, config)) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (plan.schema.graphHash != state.graphHash || plan.semanticMappingHash() != state.mappingHash) return failure(FailureCode.STALE_CONFIGURATION)
        return SddResult.Success(ResolvedAuthoring(plan, instructions, status))
    }

    private fun failure(code: FailureCode): SddResult.Failure = SddResult.Failure(SddFailure(code, "Authoring configuration changed or is invalid"))
}

internal fun authoringHash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

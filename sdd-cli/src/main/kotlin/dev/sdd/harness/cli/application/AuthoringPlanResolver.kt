package dev.sdd.harness.cli.application

import dev.sdd.harness.cli.runtime.AuthoringConfigJson
import dev.sdd.harness.cli.runtime.SemanticMappingJson
import dev.sdd.harness.core.authoring.AuthoringArtifactNode
import dev.sdd.harness.core.authoring.AuthoringPlan
import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.authoring.SchemaIdentity
import dev.sdd.harness.core.authoring.SemanticArtifactMapping
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import dev.sdd.harness.openspec.OpenSpecArtifactState
import dev.sdd.harness.openspec.OpenSpecChangeStatus
import dev.sdd.harness.openspec.OpenSpecInstructions
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

internal class AuthoringPlanResolver {
    fun resolve(
        status: OpenSpecChangeStatus,
        instructions: Map<AuthoringArtifactId, OpenSpecInstructions>,
        configBytes: ByteArray?,
    ): SddResult<AuthoringPlan> = try {
        SddResult.Success(resolveValid(status, instructions, configBytes))
    } catch (failure: MappingFailure) {
        SddResult.Failure(SddFailure(FailureCode.SCHEMA_MAPPING_INVALID, failure.message.orEmpty()))
    } catch (_: Exception) {
        invalidResult("Authoring mapping is invalid")
    }

    private fun resolveValid(
        status: OpenSpecChangeStatus,
        instructions: Map<AuthoringArtifactId, OpenSpecInstructions>,
        configBytes: ByteArray?,
    ): AuthoringPlan {
        valid(RuntimeIdentifierPolicy.isValid(status.schemaName)) {
            "Invalid schema ID ${status.schemaName.safeId()}"
        }
        val artifactsById = linkedMapOf<AuthoringArtifactId, dev.sdd.harness.openspec.OpenSpecArtifactStatus>()
        status.artifacts.forEach { artifact ->
            valid(RuntimeIdentifierPolicy.isValid(artifact.id.value)) {
                "Invalid artifact ID ${artifact.id.value.safeId()}"
            }
            valid(artifactsById.put(artifact.id, artifact) == null) {
                "Duplicate artifact ID ${artifact.id.value.safeId()}"
            }
        }
        val knownIds = artifactsById.keys
        artifactsById.values.forEach { artifact ->
            val unknown = artifact.requires - knownIds
            valid(unknown.isEmpty()) {
                "Artifact ${artifact.id.value} requires unknown ID ${unknown.first().value.safeId()}"
            }
            valid(artifact.id !in artifact.requires) { "Dependency cycle includes ${artifact.id.value}" }
        }
        validateAcyclic(artifactsById.mapValues { it.value.requires })

        valid(instructions.keys == knownIds) { "Instructions must match every artifact ID" }
        instructions.forEach { (id, value) ->
            valid(id == value.artifactId) { "Instruction identity mismatch for ${id.value.safeId()}" }
        }

        val mappingJson = resolveMapping(status.schemaName, configBytes)
        val mapping = mappingJson.toDomain()
        val memberships = listOf(mapping.proposal) +
            mapping.requirements +
            mapping.design +
            mapping.tasks
        valid(mapping.requirements.isNotEmpty()) { "requirements mapping must not be empty" }
        valid(mapping.design.isNotEmpty()) { "design mapping must not be empty" }
        valid(memberships.size == memberships.distinct().size) {
            "Artifact ID ${memberships.groupingBy { it }.eachCount().entries.first { it.value > 1 }.key.value} has duplicate semantic membership"
        }
        val unknownMapped = memberships.filterNot { it in knownIds }
        valid(unknownMapped.isEmpty()) {
            "Mapped artifact ID ${unknownMapped.first().value.safeId()} is unknown"
        }
        valid(artifactsById.getValue(mapping.proposal).requires.isEmpty()) {
            "Proposal ${mapping.proposal.value} depends on another artifact"
        }

        val mappedAfterProposal = mapping.requirements + mapping.design + mapping.tasks
        val dependencies = artifactsById.mapValues { it.value.requires }
        valid(mappedAfterProposal.all { dependsOn(it, mapping.proposal, dependencies) }) {
            "Mapped artifact must follow proposal ${mapping.proposal.value}"
        }
        val taskAncestors = ancestorsOf(mapping.tasks, dependencies)
        val mappedPlanning = mapping.requirements + mapping.design
        valid(taskAncestors.containsAll(mappedPlanning)) {
            "Tasks ${mapping.tasks.value} do not depend on every planning artifact"
        }
        val skippedRequirement = mapping.requirements.firstOrNull {
            artifactsById.getValue(it).state == OpenSpecArtifactState.SKIPPED
        }
        valid(skippedRequirement == null) {
            "Requirements artifact ${skippedRequirement?.value} is skipped"
        }

        val normalizedTargets = linkedMapOf<AuthoringArtifactId, List<GeneratedTarget>>()
        val targetOwners = mutableMapOf<String, AuthoringArtifactId>()
        knownIds.sortedBy { it.value }.forEach { id ->
            val targets = instructions.getValue(id).generatedTargets
                .map { normalizeTarget(id, it) }
                .sortedWith(compareBy(GeneratedTarget::pattern, GeneratedTarget::glob))
            targets.forEach { target ->
                val previous = targetOwners.putIfAbsent(target.pattern, id)
                valid(previous == null) { "Artifact ${id.value} has a duplicate normalized target" }
            }
            normalizedTargets[id] = targets
        }

        val nodes = knownIds.sortedBy { it.value }.map { id ->
            AuthoringArtifactNode(
                id = id,
                requires = artifactsById.getValue(id).requires.sortedBy { it.value }.toCollection(linkedSetOf()),
                targets = normalizedTargets.getValue(id),
            )
        }
        val planning = (taskAncestors - mapping.proposal)
            .sortedBy { it.value }
            .toCollection(linkedSetOf())
        val graphHash = ArtifactHash(hashGraph(status.schemaName, nodes))
        return AuthoringPlan(
            schema = SchemaIdentity(status.schemaName, graphHash),
            artifacts = nodes,
            mapping = mapping,
            planningApprovalArtifacts = planning,
        )
    }

    private fun resolveMapping(schemaName: String, configBytes: ByteArray?): SemanticMappingJson {
        val config = configBytes?.let { bytes ->
            val text = decodeUtf8(bytes) ?: fail("Authoring config is not UTF-8")
            runCatching { CONFIG_JSON.decodeFromString<AuthoringConfigJson>(text) }
                .getOrElse { fail("Authoring config JSON is invalid") }
                .also { parsed ->
                    valid(parsed.formatVersion == FORMAT_VERSION) { "Unsupported formatVersion" }
                    parsed.schemas.keys.forEach { schema ->
                        valid(RuntimeIdentifierPolicy.isValid(schema)) { "Invalid schema ID ${schema.safeId()}" }
                    }
                }
        }
        return config?.schemas?.get(schemaName)
            ?: if (schemaName == SPEC_DRIVEN) BUILT_IN_SPEC_DRIVEN else fail(
                "Schema $schemaName has no semantic mapping",
            )
    }

    private fun SemanticMappingJson.toDomain(): SemanticArtifactMapping {
        val values = listOf(proposal, tasks) + requirements + design
        values.forEach { value ->
            valid(RuntimeIdentifierPolicy.isValid(value)) { "Invalid mapped artifact ID ${value.safeId()}" }
        }
        return SemanticArtifactMapping(
            proposal = AuthoringArtifactId(proposal),
            requirements = requirements.map(::AuthoringArtifactId).toCollection(linkedSetOf()),
            design = design.map(::AuthoringArtifactId).toCollection(linkedSetOf()),
            tasks = AuthoringArtifactId(tasks),
        )
    }

    private fun normalizeTarget(id: AuthoringArtifactId, target: GeneratedTarget): GeneratedTarget {
        val value = target.pattern
        valid(value.isNotBlank() && '\\' !in value) { "Invalid generated target for artifact ${id.value}" }
        val path = runCatching { Path.of(value) }.getOrElse {
            fail("Invalid generated target for artifact ${id.value}")
        }
        valid(!path.isAbsolute) { "Invalid generated target for artifact ${id.value}" }
        valid(path.none { it.toString() == ".." || it.toString() == "." }) {
            "Invalid generated target for artifact ${id.value}"
        }
        val normalized = path.normalize()
        valid(!normalized.startsWith("..")) { "Invalid generated target for artifact ${id.value}" }
        val canonical = normalized.joinToString("/")
        valid(canonical.isNotBlank()) { "Invalid generated target for artifact ${id.value}" }
        return GeneratedTarget(canonical, target.glob)
    }

    private fun validateAcyclic(dependencies: Map<AuthoringArtifactId, Set<AuthoringArtifactId>>) {
        val visiting = mutableSetOf<AuthoringArtifactId>()
        val visited = mutableSetOf<AuthoringArtifactId>()
        fun visit(id: AuthoringArtifactId) {
            if (id in visited) return
            valid(visiting.add(id)) { "Dependency cycle includes ${id.value}" }
            dependencies.getValue(id).forEach(::visit)
            visiting.remove(id)
            visited.add(id)
        }
        dependencies.keys.sortedBy { it.value }.forEach(::visit)
    }

    private fun dependsOn(
        artifact: AuthoringArtifactId,
        dependency: AuthoringArtifactId,
        dependencies: Map<AuthoringArtifactId, Set<AuthoringArtifactId>>,
    ): Boolean = dependency in ancestorsOf(artifact, dependencies)

    private fun ancestorsOf(
        artifact: AuthoringArtifactId,
        dependencies: Map<AuthoringArtifactId, Set<AuthoringArtifactId>>,
    ): Set<AuthoringArtifactId> {
        val ancestors = linkedSetOf<AuthoringArtifactId>()
        val pending = ArrayDeque(dependencies.getValue(artifact).sortedBy { it.value })
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (!ancestors.add(current)) continue
            dependencies.getValue(current).sortedBy { it.value }.forEach(pending::addLast)
        }
        return ancestors
    }

    private fun hashGraph(schemaName: String, nodes: List<AuthoringArtifactNode>): String = sha256(
        buildString {
            append("schema=").append(schemaName).append('\n')
            nodes.forEach { node ->
                append("artifact=").append(node.id.value).append('\n')
                node.requires.sortedBy { it.value }.forEach { append("requires=").append(it.value).append('\n') }
                node.targets.forEach { target ->
                    append("target=").append(target.pattern).append('|').append(target.glob).append('\n')
                }
            }
        }.encodeToByteArray(),
    )

    private fun decodeUtf8(bytes: ByteArray): String? = runCatching {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun valid(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun fail(message: String): Nothing = throw MappingFailure(message)

    private fun String.safeId(): String = takeIf(RuntimeIdentifierPolicy::isValid) ?: "invalid"

    private class MappingFailure(message: String) : IllegalArgumentException(message)

    private companion object {
        const val FORMAT_VERSION = 1
        const val SPEC_DRIVEN = "spec-driven"
        val CONFIG_JSON = Json {
            ignoreUnknownKeys = false
            isLenient = false
        }
        val BUILT_IN_SPEC_DRIVEN = SemanticMappingJson(
            proposal = "proposal",
            requirements = listOf("specs"),
            design = listOf("design"),
            tasks = "tasks",
        )
    }
}

internal fun AuthoringPlan.semanticMappingHash(): ArtifactHash = ArtifactHash(
    sha256(
        buildString {
            append("proposal=").append(mapping.proposal.value).append('\n')
            mapping.requirements.sortedBy { it.value }
                .forEach { append("requirements=").append(it.value).append('\n') }
            mapping.design.sortedBy { it.value }
                .forEach { append("design=").append(it.value).append('\n') }
            append("tasks=").append(mapping.tasks.value).append('\n')
        }.encodeToByteArray(),
    ),
)

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes)
    .joinToString("") { byte -> "%02x".format(byte) }

private fun invalidResult(message: String): SddResult.Failure = SddResult.Failure(
    SddFailure(FailureCode.SCHEMA_MAPPING_INVALID, message),
)

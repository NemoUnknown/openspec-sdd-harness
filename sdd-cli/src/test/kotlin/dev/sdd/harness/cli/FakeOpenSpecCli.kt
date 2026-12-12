package dev.sdd.harness.cli

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.openspec.*
import java.nio.file.Files
import java.nio.file.Path

internal class FakeOpenSpecCli : OpenSpecCli {
    val schemaNames = mutableSetOf("spec-driven")
    var compatible = true
    var available = true
    var createCalls = 0
    var interruptAfterCanonicalCreate = false
    var driftOnCanonicalCreate = false
    var returnedRoot: ((Path, ChangeId) -> Path)? = null
    var instructionSuffix: String = ""
    var validationValid: Boolean = true
    var customGraph: Map<String, Set<String>>? = null
    var applyResult: OpenSpecApplyInstructions? = null

    override fun capabilities(root: Path): SddResult<OpenSpecCapabilities> =
        if (!available) failure(FailureCode.OPENSPEC_CLI_NOT_FOUND)
        else if (compatible) SddResult.Success(OpenSpecCapabilities(setOf("schemas", "new change", "status", "instructions", "validate")))
        else failure(FailureCode.OPENSPEC_CLI_INCOMPATIBLE)

    override fun schemas(root: Path): SddResult<List<OpenSpecSchema>> = SddResult.Success(
        schemaNames.map { OpenSpecSchema(it, ids) },
    )

    override fun createChange(root: Path, changeId: ChangeId, schema: String): SddResult<CreatedOpenSpecChange> {
        createCalls++
        val changeRoot = root.resolve("openspec/changes/${changeId.value}")
        if (Files.exists(changeRoot)) return failure(FailureCode.AUTHORING_CHANGE_ALREADY_EXISTS)
        Files.createDirectories(changeRoot)
        Files.writeString(changeRoot.resolve(".openspec.yaml"), "schema: $schema\n")
        if (!root.toString().contains("/preflight/")) {
            if (driftOnCanonicalCreate) {
                Files.createDirectories(root.resolve("openspec"))
                Files.writeString(root.resolve("openspec/config.yaml"), "drift\n")
            }
            if (interruptAfterCanonicalCreate) {
                interruptAfterCanonicalCreate = false
                throw IllegalStateException("simulated process interruption")
            }
        }
        return SddResult.Success(CreatedOpenSpecChange(changeId, schema, returnedRoot?.invoke(root, changeId) ?: changeRoot))
    }

    override fun status(root: Path, changeId: ChangeId): SddResult<OpenSpecChangeStatus> {
        val changeRoot = root.resolve("openspec/changes/${changeId.value}")
        if (!Files.exists(changeRoot)) return failure(FailureCode.CHANGE_NOT_FOUND)
        val schema = Files.readString(changeRoot.resolve(".openspec.yaml")).substringAfter("schema: ").trim()
        customGraph?.let { graph ->
            return SddResult.Success(OpenSpecChangeStatus(changeId, schema, graph.map { (name, requirements) ->
                val state = when {
                    Files.exists(changeRoot.resolve("$name.md")) -> OpenSpecArtifactState.COMPLETE
                    requirements.all { Files.exists(changeRoot.resolve("$it.md")) } -> OpenSpecArtifactState.READY
                    else -> OpenSpecArtifactState.BLOCKED
                }
                OpenSpecArtifactStatus(id(name), state, requirements.map(::id).toSet())
            }))
        }
        val proposalDone = Files.exists(changeRoot.resolve("proposal.md"))
        val specsDone = Files.exists(changeRoot.resolve("specs.md"))
        val designDone = Files.exists(changeRoot.resolve("design.md"))
        return SddResult.Success(OpenSpecChangeStatus(changeId, schema, listOf(
            OpenSpecArtifactStatus(id("proposal"), if (proposalDone) OpenSpecArtifactState.COMPLETE else OpenSpecArtifactState.READY, emptySet()),
            OpenSpecArtifactStatus(id("specs"), if (specsDone) OpenSpecArtifactState.COMPLETE else if (proposalDone) OpenSpecArtifactState.READY else OpenSpecArtifactState.BLOCKED, setOf(id("proposal"))),
            OpenSpecArtifactStatus(id("design"), if (designDone) OpenSpecArtifactState.COMPLETE else if (proposalDone) OpenSpecArtifactState.READY else OpenSpecArtifactState.BLOCKED, setOf(id("proposal"))),
            OpenSpecArtifactStatus(id("tasks"), if (Files.exists(changeRoot.resolve("tasks.md"))) OpenSpecArtifactState.COMPLETE else if (specsDone && designDone) OpenSpecArtifactState.READY else OpenSpecArtifactState.BLOCKED, setOf(id("specs"), id("design"))),
        )))
    }

    override fun instructions(root: Path, changeId: ChangeId, artifactId: AuthoringArtifactId): SddResult<OpenSpecInstructions> =
        SddResult.Success(OpenSpecInstructions(
            artifactId, "Write ${artifactId.value}$instructionSuffix", "", listOf(GeneratedTarget(
                "${artifactId.value}${if (Files.exists(root.resolve("openspec/config.yaml")) && Files.readString(root.resolve("openspec/config.yaml")).contains("drift")) "-drift" else ""}.md",
                false,
            )), emptyList(),
        ))

    override fun validate(root: Path, changeId: ChangeId): SddResult<OpenSpecValidation> =
        SddResult.Success(OpenSpecValidation(validationValid, emptyList()))

    override fun applyInstructions(root: Path, changeId: ChangeId): SddResult<OpenSpecApplyInstructions> =
        applyResult?.takeIf { it.changeId == changeId }?.let { SddResult.Success(it) }
            ?: failure(FailureCode.OPENSPEC_OUTPUT_INVALID)

    private fun failure(code: FailureCode) = SddResult.Failure(SddFailure(code, code.name))

    private fun id(value: String) = AuthoringArtifactId(value)
    private companion object { val ids = listOf("proposal", "specs", "design", "tasks").map(::AuthoringArtifactId) }
}

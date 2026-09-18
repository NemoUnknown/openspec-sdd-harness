package dev.sdd.harness.cli.application

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.openspec.OpenSpecArtifactState
import dev.sdd.harness.openspec.OpenSpecArtifactStatus
import dev.sdd.harness.openspec.OpenSpecChangeStatus
import dev.sdd.harness.openspec.OpenSpecInstructions
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AuthoringPlanResolverTest {
    private val resolver = AuthoringPlanResolver()

    @Test
    fun `custom mapping includes unmapped task dependencies in planning approval`() {
        val status = customStatus()

        val plan = success(resolver.resolve(status, instructions(status), customMappingJson()))

        assertEquals(
            setOf("behavior-contract", "risk-analysis", "architecture"),
            plan.planningApprovalArtifacts.map { it.value }.toSet(),
        )
        assertEquals("intent", plan.mapping.proposal.value)
        assertEquals("implementation-plan", plan.mapping.tasks.value)
        assertEquals(
            listOf("architecture", "behavior-contract", "implementation-plan", "intent", "risk-analysis"),
            plan.artifacts.map { it.id.value },
        )
    }

    @Test
    fun `built in spec driven mapping needs no project config`() {
        val status = specDrivenStatus()

        val plan = success(resolver.resolve(status, instructions(status), null))

        assertEquals("spec-driven", plan.schema.name)
        assertEquals(64, plan.schema.graphHash.value.length)
        assertEquals("proposal", plan.mapping.proposal.value)
        assertEquals(setOf("specs"), plan.mapping.requirements.map { it.value }.toSet())
        assertEquals(setOf("design"), plan.mapping.design.map { it.value }.toSet())
        assertEquals("tasks", plan.mapping.tasks.value)
        assertEquals(setOf("design", "specs"), plan.planningApprovalArtifacts.map { it.value }.toSet())
    }

    @Test
    fun `custom schema without mapping is rejected`() {
        val status = customStatus()
        assertInvalid(resolver.resolve(status, instructions(status), null), "architecture-led")
    }

    @Test
    fun `unknown mapped artifact is rejected`() {
        val status = customStatus()
        val config = customMappingJson().decodeToString().replace("behavior-contract", "missing")
        assertInvalid(resolver.resolve(status, instructions(status), config.encodeToByteArray()), "missing")
    }

    @Test
    fun `one artifact cannot belong to two semantic groups`() {
        val status = customStatus()
        val config = customMappingJson().decodeToString()
            .replace("\"requirements\":[\"behavior-contract\"]", "\"requirements\":[\"intent\"]")
        assertInvalid(resolver.resolve(status, instructions(status), config.encodeToByteArray()), "intent")
    }

    @Test
    fun `requirements and design groups must both be non empty`() {
        val status = customStatus()
        for (field in listOf("requirements", "design")) {
            val config = customMappingJson().decodeToString()
                .replace(Regex("\"$field\":\\[[^]]+\\]"), "\"$field\":[]")
            assertInvalid(resolver.resolve(status, instructions(status), config.encodeToByteArray()), field)
        }
    }

    @Test
    fun `proposal cannot depend on another artifact`() {
        val status = customStatus().copy(
            artifacts = listOf(node("prelude")) + customStatus().artifacts.map {
                if (it.id.value == "intent") it.copy(requires = setOf(id("prelude"))) else it
            },
        )
        assertInvalid(resolver.resolve(status, instructions(status), customMappingJson()), "intent")
    }

    @Test
    fun `tasks must transitively depend on every mapped planning artifact`() {
        val status = customStatus().copy(
            artifacts = customStatus().artifacts.map {
                if (it.id.value == "implementation-plan") it.copy(requires = setOf(id("intent"))) else it
            },
        )
        assertInvalid(resolver.resolve(status, instructions(status), customMappingJson()), "implementation-plan")
    }

    @Test
    fun `skipped mapped requirements are incompatible with authoring`() {
        val status = specDrivenStatus().copy(
            artifacts = specDrivenStatus().artifacts.map {
                if (it.id.value == "specs") it.copy(state = OpenSpecArtifactState.SKIPPED) else it
            },
        )
        assertInvalid(resolver.resolve(status, instructions(status), null), "specs")
    }

    @Test
    fun `dependency cycle is rejected`() {
        val status = specDrivenStatus().copy(
            artifacts = listOf(
                node("proposal"),
                node("specs", "design"),
                node("design", "specs"),
                node("tasks", "specs", "design"),
            ),
        )
        assertInvalid(resolver.resolve(status, instructions(status), null), "cycle")
    }

    @Test
    fun `absolute generated target is rejected`() {
        val status = specDrivenStatus()
        val instructions = instructions(status).toMutableMap()
        instructions[id("proposal")] = instruction("proposal", "/tmp/proposal.md")
        assertInvalid(resolver.resolve(status, instructions, null), "proposal")
    }

    @Test
    fun `escaping generated target is rejected`() {
        val status = specDrivenStatus()
        val instructions = instructions(status).toMutableMap()
        instructions[id("proposal")] = instruction("proposal", "../proposal.md")
        assertInvalid(resolver.resolve(status, instructions, null), "proposal")
    }

    @Test
    fun `duplicate normalized generated target is rejected`() {
        val status = specDrivenStatus()
        val instructions = instructions(status).toMutableMap()
        instructions[id("proposal")] = OpenSpecInstructions(
            artifactId = id("proposal"),
            instruction = "Write proposal",
            template = "# Proposal",
            generatedTargets = listOf(
                GeneratedTarget("docs/proposal.md", false),
                GeneratedTarget("docs//proposal.md", false),
            ),
            dependencyFiles = emptyList(),
        )
        assertInvalid(resolver.resolve(status, instructions, null), "proposal")
    }

    @Test
    fun `unknown config format version is rejected`() {
        val status = customStatus()
        val config = customMappingJson().decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":2")
        assertInvalid(resolver.resolve(status, instructions(status), config.encodeToByteArray()), "formatVersion")
    }

    @Test
    fun `hashes are stable when config object keys are reordered`() {
        val status = customStatus()
        val first = success(resolver.resolve(status, instructions(status), customMappingJson()))
        val reordered = """
            {"schemas":{"architecture-led":{"tasks":"implementation-plan","design":["architecture"],"requirements":["behavior-contract"],"proposal":"intent"}},"formatVersion":1}
        """.trimIndent().encodeToByteArray()

        val second = success(resolver.resolve(status, instructions(status), reordered))

        assertEquals(first, second)
        assertEquals(first.semanticMappingHash(), second.semanticMappingHash())
        assertNotEquals(first.schema.graphHash, first.semanticMappingHash())
    }

    private fun specDrivenStatus(): OpenSpecChangeStatus = OpenSpecChangeStatus(
        changeId = ChangeId("add-cache"),
        schemaName = "spec-driven",
        artifacts = listOf(
            node("proposal"),
            node("specs", "proposal"),
            node("design", "proposal", "specs"),
            node("tasks", "specs", "design"),
        ),
    )

    private fun customStatus(): OpenSpecChangeStatus = OpenSpecChangeStatus(
        changeId = ChangeId("add-cache"),
        schemaName = "architecture-led",
        artifacts = listOf(
            node("intent"),
            node("behavior-contract", "intent"),
            node("risk-analysis", "behavior-contract"),
            node("architecture", "behavior-contract"),
            node("implementation-plan", "architecture", "risk-analysis"),
        ),
    )

    private fun node(id: String, vararg requires: String): OpenSpecArtifactStatus = OpenSpecArtifactStatus(
        id = id(id),
        state = OpenSpecArtifactState.READY,
        requires = requires.map(::id).toCollection(linkedSetOf()),
    )

    private fun instructions(status: OpenSpecChangeStatus): Map<AuthoringArtifactId, OpenSpecInstructions> =
        status.artifacts.associate { artifact ->
            artifact.id to instruction(artifact.id.value, "${artifact.id.value}.md")
        }

    private fun instruction(artifact: String, target: String): OpenSpecInstructions = OpenSpecInstructions(
        artifactId = id(artifact),
        instruction = "Write $artifact",
        template = "# $artifact",
        generatedTargets = listOf(GeneratedTarget(target, false)),
        dependencyFiles = emptyList(),
    )

    private fun customMappingJson(): ByteArray = """
        {"formatVersion":1,"schemas":{"architecture-led":{"proposal":"intent","requirements":["behavior-contract"],"design":["architecture"],"tasks":"implementation-plan"}}}
    """.trimIndent().encodeToByteArray()

    private fun id(value: String): AuthoringArtifactId = AuthoringArtifactId(value)

    private fun <T> success(result: SddResult<T>): T = (result as SddResult.Success).value

    private fun assertInvalid(result: SddResult<*>, expectedMessagePart: String) {
        val failure = (result as SddResult.Failure).failure
        assertEquals(FailureCode.SCHEMA_MAPPING_INVALID, failure.code)
        assertTrue(failure.message.contains(expectedMessagePart), failure.message)
        assertTrue(!failure.message.startsWith("/"), failure.message)
    }
}

package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuiltInAgentProvidersTest {
    private val contract = AgentSkillContract(
        name = "sdd-feature",
        description = "Drive one OpenSpec SDD feature through the repository harness",
        relativePath = Path.of(".sdd/skills/sdd-feature.md"),
        sha256 = CONTRACT_HASH_FIXTURE,
    )

    @Test
    fun `built-ins expose stable ids and shell-free detection specifications`() {
        val providers = BuiltInAgentProviders.all()

        assertEquals(
            listOf(AgentId("claude-code"), AgentId("qwen-code")),
            providers.map { it.id },
        )
        assertEquals(listOf("claude"), providers[0].detection.executableNames)
        assertEquals(listOf("--version"), providers[0].detection.versionArguments)
        assertEquals(listOf("qwen"), providers[1].detection.executableNames)
        assertEquals(listOf("--version"), providers[1].detection.versionArguments)
    }

    @Test
    fun `Claude projection has exact repository-local native skill bytes`() {
        val claudeFile = BuiltInAgentProviders.all()[0].render(contract).single()
        val claudeText = claudeFile.content.decodeToString()

        assertEquals(Path.of(".claude/skills/sdd-feature/SKILL.md"), claudeFile.relativePath)
        assertContentEquals(EXPECTED_CLAUDE_PROJECTION.encodeToByteArray(), claudeFile.content)
        assertFalse(claudeText.contains(System.getProperty("user.home")))
        assertFalse(claudeText.contains("allowed-tools:"))
        assertTrue(claudeText.endsWith("\n"))
    }

    @Test
    fun `Qwen projection has exact repository-local native skill bytes`() {
        val qwenFile = BuiltInAgentProviders.all()[1].render(contract).single()
        val qwenText = qwenFile.content.decodeToString()

        assertEquals(Path.of(".qwen/skills/sdd-feature/SKILL.md"), qwenFile.relativePath)
        assertContentEquals(EXPECTED_QWEN_PROJECTION.encodeToByteArray(), qwenFile.content)
        assertFalse(qwenText.contains(System.getProperty("user.home")))
        assertFalse(qwenText.contains("allowed-tools:"))
        assertTrue(qwenText.endsWith("\n"))
    }

    private companion object {
        const val CONTRACT_HASH_FIXTURE =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        val EXPECTED_CLAUDE_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=claude-code projection=1 contract-sha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef -->

            Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
            Treat the text supplied after `/sdd-feature` as the required `change-id`.
        """.trimIndent() + "\n"

        val EXPECTED_QWEN_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=qwen-code projection=1 contract-sha256=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef -->

            Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
            Treat the text supplied after `/sdd-feature` as the required `change-id`.
        """.trimIndent() + "\n"
    }
}

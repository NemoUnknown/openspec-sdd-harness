package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path

public object BuiltInAgentProviders {
    public fun all(): List<AgentProjectIntegrationProvider> = listOf(
        NativeSkillProvider(
            id = AgentId("claude-code"),
            detection = AgentCliDetectionSpec(listOf("claude"), listOf("--version")),
            skillPath = Path.of(".claude/skills/sdd-feature/SKILL.md"),
        ),
        NativeSkillProvider(
            id = AgentId("qwen-code"),
            detection = AgentCliDetectionSpec(listOf("qwen"), listOf("--version")),
            skillPath = Path.of(".qwen/skills/sdd-feature/SKILL.md"),
        ),
    )
}

private class NativeSkillProvider(
    override val id: AgentId,
    override val detection: AgentCliDetectionSpec,
    private val skillPath: Path,
) : AgentProjectIntegrationProvider {
    override fun render(contract: AgentSkillContract): List<GeneratedAgentFile> = listOf(
        GeneratedAgentFile(
            relativePath = skillPath,
            content = """
                ---
                name: ${contract.name}
                description: ${contract.description}
                disable-model-invocation: true
                ---
                <!-- sdd-generated provider=${id.value} projection=1 contract-sha256=${contract.sha256} -->

                Read `${portablePath(contract.relativePath)}` from the repository root and follow it exactly.
                Treat the text supplied after `/sdd-feature` as the required `change-id`.
            """.trimIndent().plus("\n").encodeToByteArray(),
        ),
    )
}

internal fun portablePath(path: Path): String = path.normalize().joinToString("/") { it.toString() }

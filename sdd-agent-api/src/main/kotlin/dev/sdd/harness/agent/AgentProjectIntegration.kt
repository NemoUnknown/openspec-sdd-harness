package dev.sdd.harness.agent

import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path

public interface AgentProjectIntegrationProvider {
    public val id: AgentId
    public val detection: AgentCliDetectionSpec
    public fun render(contract: AgentSkillContract): List<GeneratedAgentFile>
}

public data class AgentCliDetectionSpec(
    val executableNames: List<String>,
    val versionArguments: List<String>,
)

public data class AgentSkillContract(
    val name: String,
    val description: String,
    val relativePath: Path,
    val sha256: String,
)

public data class GeneratedAgentFile(
    val relativePath: Path,
    val content: ByteArray,
)

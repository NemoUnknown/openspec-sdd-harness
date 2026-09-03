package dev.sdd.harness.agent.local

import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path

public interface AgentIntegrationOperations {
    public fun initialize(root: Path, force: Boolean = false): SddResult<AgentIntegrationReport>
    public fun check(root: Path): SddResult<AgentIntegrationReport>
    public fun doctor(root: Path): SddResult<AgentIntegrationReport>
}

public data class AgentProviderReport(
    val id: AgentId,
    val configured: Boolean,
    val detectionStatus: AgentCliDetectionStatus,
    val version: String? = null,
)

public data class AgentIntegrationReport(
    val formatVersion: Int,
    val generatorVersion: String,
    val harnessCommandStatus: HarnessCommandStatus,
    val harnessCommandPath: Path? = null,
    val providers: List<AgentProviderReport>,
    val ownedFiles: List<Path>,
    val changedFiles: List<Path>,
    val drift: List<Path>,
    val correctiveCommand: String? = null,
)

public enum class HarnessCommandStatus {
    AVAILABLE_FROM_PATH,
    MISSING_FROM_PATH,
}

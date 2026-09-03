package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path

public class AgentIntegrationService internal constructor(
    private val providers: List<AgentProjectIntegrationProvider>,
    private val detector: AgentCliDetector,
    private val files: IntegrationFileAccess,
) : AgentIntegrationOperations {
    public companion object {
        public fun builtIn(): AgentIntegrationService = AgentIntegrationService(
            BuiltInAgentProviders.all(),
            AgentCliDetector(),
            ContainedIntegrationFiles(),
        )
    }

    override fun initialize(root: Path, force: Boolean): SddResult<AgentIntegrationReport> {
        val detections = providers.associateWith(detector::detect)
        val existingProviderIds = when (val configured = readConfiguredProviderIds(root)) {
            is SddResult.Failure -> return configured
            is SddResult.Success -> configured.value
        }
        val providersById = providers.associateBy { it.id }
        val existingProviders = existingProviderIds.map { id ->
            providersById[id] ?: return integrationDataFailure("integration manifest names an unsupported provider: ${id.value}")
        }
        val availableProviders = detections
            .filterValues { it.status == AgentCliDetectionStatus.AVAILABLE }
            .keys
        val configuredProviders = (existingProviders + availableProviders)
            .distinctBy { it.id }
            .sortedBy { it.id.value }
        if (configuredProviders.isEmpty()) {
            return SddResult.Failure(
                SddFailure(FailureCode.NO_SUPPORTED_AGENT_FOUND, "no supported local agent CLI was detected"),
            )
        }

        val plan = AgentIntegrationPlan.create(command = "sdd", configuredProviders = configuredProviders)
        val priorContents = linkedMapOf<Path, ByteArray?>()
        for (file in plan.files) {
            when (val existing = files.readContained(root, file.relativePath)) {
                is SddResult.Failure -> return existing
                is SddResult.Success -> priorContents[file.relativePath] = existing.value
            }
        }

        val manifestPath = Path.of(".sdd/agent-integration.json")
        val changedFiles = plan.files
            .filter { file -> priorContents.getValue(file.relativePath)?.contentEquals(file.content) != true }
            .map { it.relativePath }
        for (file in plan.files.filter { it.relativePath != manifestPath }) {
            when (val installed = files.install(root, file.relativePath, file.content, replace = force)) {
                is SddResult.Failure -> return installed
                is SddResult.Success -> Unit
            }
        }
        val manifest = plan.files.single { it.relativePath == manifestPath }
        val manifestWasPresent = priorContents.getValue(manifestPath) != null
        when (val installed = files.install(root, manifest.relativePath, manifest.content, replace = force || manifestWasPresent)) {
            is SddResult.Failure -> return installed
            is SddResult.Success -> Unit
        }

        return SddResult.Success(report(plan, detections, configuredProviders.map { it.id }.toSet(), changedFiles))
    }

    override fun check(root: Path): SddResult<AgentIntegrationReport> =
        integrationDataFailure("integration checking is available after drift support is installed")

    override fun doctor(root: Path): SddResult<AgentIntegrationReport> =
        integrationDataFailure("integration diagnostics are available after drift support is installed")

    private fun readConfiguredProviderIds(root: Path): SddResult<List<AgentId>> = when (
        val manifest = files.readContained(root, Path.of(".sdd/agent-integration.json"))
    ) {
        is SddResult.Failure -> manifest
        is SddResult.Success -> {
            val bytes = manifest.value ?: return SddResult.Success(emptyList())
            val decoded = runCatching { AgentIntegrationJson.decodeManifest(bytes) }.getOrElse {
                return integrationDataFailure("could not decode integration manifest")
            }
            SddResult.Success(decoded.providers.map { AgentId(it.id) }.distinct())
        }
    }

    private fun report(
        plan: AgentIntegrationPlan,
        detections: Map<AgentProjectIntegrationProvider, AgentCliDetection>,
        configuredProviderIds: Set<AgentId>,
        changedFiles: List<Path>,
    ): AgentIntegrationReport {
        val harnessCommandPath = detector.locateOnPath(listOf("sdd"))
        return AgentIntegrationReport(
            formatVersion = 1,
            generatorVersion = "1",
            harnessCommandStatus = if (harnessCommandPath == null) {
                HarnessCommandStatus.MISSING_FROM_PATH
            } else {
                HarnessCommandStatus.AVAILABLE_FROM_PATH
            },
            harnessCommandPath = harnessCommandPath,
            providers = detections.entries
                .sortedBy { it.key.id.value }
                .map { (provider, detection) ->
                    AgentProviderReport(
                        id = provider.id,
                        configured = provider.id in configuredProviderIds,
                        detectionStatus = detection.status,
                        version = detection.version,
                    )
                },
            ownedFiles = plan.files.map { it.relativePath },
            changedFiles = changedFiles,
            drift = emptyList(),
        )
    }

    private fun integrationDataFailure(message: String): SddResult.Failure =
        SddResult.Failure(SddFailure(FailureCode.INTEGRATION_DATA_INVALID, message))
}

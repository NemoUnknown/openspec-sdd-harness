package dev.sdd.harness.cli

import dev.sdd.harness.agent.local.AgentIntegrationOperations
import dev.sdd.harness.agent.local.AgentIntegrationReport
import dev.sdd.harness.agent.local.AgentProviderReport
import dev.sdd.harness.agent.local.AgentCliDetectionStatus
import dev.sdd.harness.core.error.SddResult
import java.io.PrintStream
import java.nio.file.Path

public enum class InitMode {
    INIT,
    CHECK,
    FORCE,
}

public class InitCommand internal constructor(private val operations: AgentIntegrationOperations) {
    public fun run(root: Path, mode: InitMode, out: PrintStream, err: PrintStream): Int = when (
        val result = when (mode) {
            InitMode.INIT -> operations.initialize(root, force = false)
            InitMode.CHECK -> operations.check(root)
            InitMode.FORCE -> operations.initialize(root, force = true)
        }
    ) {
        is SddResult.Failure -> renderFailure("init", result, CliOutputFormat.HUMAN, out, err)
        is SddResult.Success -> renderInitReport(mode, result.value, out)
    }
}

internal fun renderInitReport(mode: InitMode, report: AgentIntegrationReport, out: PrintStream): Int {
    out.println(
        when (mode) {
            InitMode.INIT -> "Integration initialized"
            InitMode.CHECK -> "Integration synchronized"
            InitMode.FORCE -> "Integration repaired"
        },
    )
    report.providers.sortedBy { it.id.value }.forEach { provider ->
        out.println("Provider ${provider.id.value}: ${providerStatus(provider)}")
    }
    report.changedFiles.sortedBy { portablePath(it) }.forEach { path ->
        out.println("Generated: ${portablePath(path)}")
    }
    return 0
}

internal fun providerStatus(provider: AgentProviderReport): String = when {
    provider.configured && provider.detectionStatus == AgentCliDetectionStatus.AVAILABLE -> "CONFIGURED_AVAILABLE"
    provider.configured && provider.detectionStatus == AgentCliDetectionStatus.MISSING -> "CONFIGURED_MISSING"
    provider.configured && provider.detectionStatus == AgentCliDetectionStatus.VERSION_FAILED -> "CONFIGURED_DETECTION_FAILED"
    !provider.configured && provider.detectionStatus == AgentCliDetectionStatus.AVAILABLE -> "AVAILABLE_NOT_CONFIGURED"
    !provider.configured && provider.detectionStatus == AgentCliDetectionStatus.MISSING -> "NOT_CONFIGURED_MISSING"
    else -> "NOT_CONFIGURED_DETECTION_FAILED"
}

internal fun portablePath(path: Path): String = path.normalize().joinToString("/") { it.toString() }

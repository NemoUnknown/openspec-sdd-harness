package dev.sdd.harness.cli

import dev.sdd.harness.agent.local.AgentIntegrationOperations
import dev.sdd.harness.agent.local.AgentIntegrationReport
import dev.sdd.harness.core.error.SddResult
import java.io.PrintStream
import java.nio.file.Path

public class DoctorCommand internal constructor(private val operations: AgentIntegrationOperations) {
    public fun run(root: Path, out: PrintStream, err: PrintStream): Int = when (val result = operations.doctor(root)) {
        is SddResult.Failure -> renderFailure(result, err)
        is SddResult.Success -> renderDoctorReport(result.value, out)
    }
}

internal fun renderDoctorReport(report: AgentIntegrationReport, out: PrintStream): Int {
    out.println("Integration format: ${report.formatVersion}")
    out.println("Generator version: ${report.generatorVersion}")
    out.println("Harness command: ${report.harnessCommandStatus}")
    report.providers.sortedBy { it.id.value }.forEach { provider ->
        out.println("Provider ${provider.id.value}: ${providerStatus(provider)}")
    }
    if (report.drift.isEmpty()) {
        out.println("Drift: none")
    } else {
        report.drift.sortedBy { portablePath(it) }.forEach { path ->
            out.println("Drift: ${portablePath(path)}")
        }
    }
    out.println("Next: ${report.correctiveCommand ?: "none"}")
    return 0
}

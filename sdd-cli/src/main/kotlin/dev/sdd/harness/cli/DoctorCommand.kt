package dev.sdd.harness.cli

import dev.sdd.harness.agent.local.AgentIntegrationOperations
import dev.sdd.harness.agent.local.AgentIntegrationReport
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.openspec.OpenSpecCli
import java.io.PrintStream
import java.nio.file.Path
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class DoctorCommand internal constructor(
    private val operations: AgentIntegrationOperations,
    private val openSpec: OpenSpecCli,
) {
    public fun run(root: Path, out: PrintStream, err: PrintStream): Int =
        run(root, CliOutputFormat.HUMAN, out, err)

    internal fun run(
        root: Path,
        format: CliOutputFormat,
        out: PrintStream,
        err: PrintStream,
    ): Int = when (val result = operations.doctor(root)) {
        is SddResult.Failure -> renderFailure("doctor", result, format, out, err)
        is SddResult.Success -> {
            val openSpecStatus = when (val checked = openSpec.capabilities(root)) {
                is SddResult.Success -> if (checked.value.commands.containsAll(REQUIRED_OPENSPEC_COMMANDS)) "AVAILABLE" else "INCOMPATIBLE"
                is SddResult.Failure -> if (checked.failure.code == FailureCode.OPENSPEC_CLI_NOT_FOUND) "MISSING" else "INCOMPATIBLE"
            }
            when (format) {
                CliOutputFormat.HUMAN -> renderDoctorReport(result.value, openSpecStatus, out)
                CliOutputFormat.JSON -> renderJsonDoctorReport(result.value, openSpecStatus, out)
            }
        }
    }
}

private val REQUIRED_OPENSPEC_COMMANDS = setOf("schemas", "new change", "status", "instructions", "validate")
private val OPENSPEC_CAPABILITIES = listOf("instructions-json", "new-change-json", "schemas-json", "status-json", "validate-json")

private fun renderJsonDoctorReport(report: AgentIntegrationReport, openSpecStatus: String, out: PrintStream): Int = JsonCliOutput.success(
    "doctor",
    buildJsonObject {
        put("type", "DOCTOR")
        put("integrationFormatVersion", report.formatVersion)
        put("generatorVersion", report.generatorVersion)
        put("harnessCommandStatus", report.harnessCommandStatus.name)
        put(
            "providers",
            JsonArray(report.providers.sortedBy { it.id.value }.map { provider ->
                buildJsonObject {
                    put("id", provider.id.value)
                    put("configured", provider.configured)
                    put("detectionStatus", provider.detectionStatus.name)
                    provider.version
                        ?.trim()
                        ?.removeSuffix("\\n")
                        ?.removeSuffix("\\r")
                        ?.takeIf(String::isNotEmpty)
                        ?.let { put("version", it) }
                }
            }),
        )
        put("openspec", buildJsonObject {
            put("status", openSpecStatus)
            put("capabilities", JsonArray(if (openSpecStatus == "AVAILABLE") OPENSPEC_CAPABILITIES.map(::JsonPrimitive) else emptyList()))
        })
        put("drift", JsonArray(report.drift.sortedBy(::portablePath).map { path -> JsonPrimitive(portablePath(path)) }))
        report.correctiveCommand?.let { put("correctiveCommand", it) }
    },
    out,
)

internal fun renderDoctorReport(report: AgentIntegrationReport, openSpecStatus: String, out: PrintStream): Int {
    out.println("Integration format: ${report.formatVersion}")
    out.println("Generator version: ${report.generatorVersion}")
    out.println("Harness command: ${report.harnessCommandStatus}")
    report.providers.sortedBy { it.id.value }.forEach { provider ->
        out.println("Provider ${provider.id.value}: ${providerStatus(provider)}")
    }
    out.println("OpenSpec: $openSpecStatus")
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

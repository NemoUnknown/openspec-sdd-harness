package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.id.AgentId
import dev.sdd.harness.core.error.SddResult
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

class AgentDoctorTest {
    @Test
    fun `doctor reports configured and available provider states in stable id order`() {
        val root = Files.createTempDirectory("agent-doctor-provider-states-")
        val configuredAvailable = fixtureProvider("configured-available", "configured-available")
        val configuredMissing = fixtureProvider("configured-missing", "configured-missing")
        val configuredFailed = fixtureProvider("configured-failed", "configured-failed")
        val availableNotConfigured = fixtureProvider("available-not-configured", "available-not-configured")
        val configuredProviders = listOf(configuredAvailable, configuredMissing, configuredFailed)
        val initialized = service(
            configuredProviders,
            availableExecutables = configuredProviders.map { it.detection.executableNames.single() }.toSet(),
        )
        assertIs<SddResult.Success<AgentIntegrationReport>>(initialized.initialize(root))
        val doctor = service(
            listOf(configuredAvailable, configuredMissing, configuredFailed, availableNotConfigured),
            availableExecutables = setOf("configured-available", "configured-failed", "available-not-configured"),
            failedExecutable = "configured-failed",
        )

        val report = assertIs<SddResult.Success<AgentIntegrationReport>>(doctor.doctor(root)).value

        assertEquals(
            listOf(
                "available-not-configured",
                "configured-available",
                "configured-failed",
                "configured-missing",
            ),
            report.providers.map { it.id.value },
        )
        assertProvider(report, "configured-available", configured = true, AgentCliDetectionStatus.AVAILABLE)
        assertProvider(report, "configured-missing", configured = true, AgentCliDetectionStatus.MISSING)
        assertProvider(report, "available-not-configured", configured = false, AgentCliDetectionStatus.AVAILABLE)
        assertProvider(report, "configured-failed", configured = true, AgentCliDetectionStatus.VERSION_FAILED)
    }

    @Test
    fun `doctor reports versioned synchronized integration and a non-mutating check command`() {
        val root = Files.createTempDirectory("agent-doctor-synchronized-")
        val sddDirectory = Files.createTempDirectory("agent-doctor-sdd-")
        val sdd = Files.writeString(sddDirectory.resolve("sdd"), "fixture")
        check(sdd.toFile().setExecutable(true)) { "Could not mark $sdd executable" }
        val service = service(BuiltInAgentProviders.all(), availableExecutables = setOf("claude", "sdd"), pathDirectory = sddDirectory)
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val beforeDoctor = snapshotEveryEntry(root)

        val report = assertIs<SddResult.Success<AgentIntegrationReport>>(service.doctor(root)).value

        assertEquals(1, report.formatVersion)
        assertEquals("1", report.generatorVersion)
        assertEquals(HarnessCommandStatus.AVAILABLE_FROM_PATH, report.harnessCommandStatus)
        assertEquals(sdd.toRealPath(), report.harnessCommandPath)
        assertEquals("sdd init --check", report.correctiveCommand)
        assertEquals(emptyList(), report.drift)
        assertEquals(beforeDoctor, snapshotEveryEntry(root))
    }

    @Test
    fun `doctor reports a missing integration with the safe initialization command`() {
        val root = Files.createTempDirectory("agent-doctor-missing-integration-")
        val service = service(BuiltInAgentProviders.all(), availableExecutables = setOf("claude"))
        val beforeDoctor = snapshotEveryEntry(root)

        val report = assertIs<SddResult.Success<AgentIntegrationReport>>(service.doctor(root)).value

        assertEquals(HarnessCommandStatus.MISSING_FROM_PATH, report.harnessCommandStatus)
        assertNull(report.harnessCommandPath)
        assertEquals("sdd init", report.correctiveCommand)
        assertEquals(listOf(Path.of(".sdd/agent-integration.json")), report.drift)
        assertEquals(beforeDoctor, snapshotEveryEntry(root))
    }

    @Test
    fun `doctor reports projection drift and the safe force repair command without mutation`() {
        val root = Files.createTempDirectory("agent-doctor-drift-")
        val service = service(BuiltInAgentProviders.all(), availableExecutables = setOf("claude"))
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        Files.writeString(root.resolve(".claude/skills/sdd-feature/SKILL.md"), "changed native skill\n")
        val beforeDoctor = snapshotEveryEntry(root)

        val report = assertIs<SddResult.Success<AgentIntegrationReport>>(service.doctor(root)).value

        assertEquals("sdd init --force", report.correctiveCommand)
        assertEquals(listOf(Path.of(".claude/skills/sdd-feature/SKILL.md")), report.drift)
        assertEquals(beforeDoctor, snapshotEveryEntry(root))
    }

    @Test
    fun `doctor keeps executable paths out of generated manifest bytes`() {
        val root = Files.createTempDirectory("agent-doctor-portable-manifest-")
        val executableDirectory = Files.createTempDirectory("agent-doctor-portable-executable-")
        val claude = Files.writeString(executableDirectory.resolve("claude"), "fixture")
        check(claude.toFile().setExecutable(true)) { "Could not mark $claude executable" }
        val service = service(BuiltInAgentProviders.all(), availableExecutables = setOf("claude"), pathDirectory = executableDirectory)

        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val manifest = Files.readAllBytes(root.resolve(".sdd/agent-integration.json")).decodeToString()

        assertFalse(manifest.contains(claude.toRealPath().toString()))
        assertFalse(manifest.contains(executableDirectory.toString()))
    }

    private fun assertProvider(
        report: AgentIntegrationReport,
        id: String,
        configured: Boolean,
        detectionStatus: AgentCliDetectionStatus,
    ) {
        val provider = report.providers.single { it.id == AgentId(id) }
        assertEquals(configured, provider.configured)
        assertEquals(detectionStatus, provider.detectionStatus)
    }

    private fun fixtureProvider(id: String, executableName: String): AgentProjectIntegrationProvider = object : AgentProjectIntegrationProvider {
        override val id: AgentId = AgentId(id)
        override val detection: AgentCliDetectionSpec = AgentCliDetectionSpec(listOf(executableName), listOf("--version"))

        override fun render(contract: AgentSkillContract): List<GeneratedAgentFile> = listOf(
            GeneratedAgentFile(Path.of(".$id/skills/sdd-feature/SKILL.md"), "provider=$id\n".encodeToByteArray()),
        )
    }

    private fun service(
        providers: List<AgentProjectIntegrationProvider>,
        availableExecutables: Set<String>,
        failedExecutable: String? = null,
        pathDirectory: Path? = null,
    ): AgentIntegrationService {
        val directory = pathDirectory ?: Files.createTempDirectory("agent-doctor-executables-")
        availableExecutables.forEach { executableName ->
            val executable = directory.resolve(executableName)
            if (!Files.exists(executable)) Files.writeString(executable, "fixture")
            check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
        }
        val probe = AgentCliProbe { executable, _ ->
            if (executable.fileName.toString() == failedExecutable) {
                ProbeOutcome.Completed(7, "probe failed\n".encodeToByteArray(), truncated = false)
            } else {
                ProbeOutcome.Completed(0, "fixture 1.2.3\n".encodeToByteArray(), truncated = false)
            }
        }
        return AgentIntegrationService(
            providers = providers,
            detector = AgentCliDetector(directory.toString(), probe),
            files = ContainedIntegrationFiles(),
        )
    }
}

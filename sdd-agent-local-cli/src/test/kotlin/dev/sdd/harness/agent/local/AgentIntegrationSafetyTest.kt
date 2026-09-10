package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentIntegrationSafetyTest {
    @Test
    fun `check leaves synchronized integration byte and timestamp identical`() {
        val root = Files.createTempDirectory("agent-check-synchronized-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val beforeCheck = snapshotEveryEntry(root)

        val result = service.check(root)

        assertIs<SddResult.Success<AgentIntegrationReport>>(result)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check reports generated projection byte drift without mutating the repository`() {
        val root = Files.createTempDirectory("agent-check-drift-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        Files.writeString(root.resolve(".claude/skills/sdd-feature/SKILL.md"), "locally changed\n")
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DRIFT, result.failure.code)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check reports a missing manifest without creating any integration entry`() {
        val root = Files.createTempDirectory("agent-check-missing-manifest-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        Files.delete(root.resolve(".sdd/agent-integration.json"))
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DRIFT, result.failure.code)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects malformed manifest JSON without mutation`() {
        val root = Files.createTempDirectory("agent-check-malformed-manifest-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        Files.writeString(root.resolve(".sdd/agent-integration.json"), "{ not valid JSON\n")
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("manifest"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects an unsupported manifest format without mutation`() {
        val root = Files.createTempDirectory("agent-check-unknown-format-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { it.copy(formatVersion = 2) }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("formatVersion"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects a malformed owned file hash without mutation`() {
        val root = Files.createTempDirectory("agent-check-malformed-hash-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            manifest.copy(contract = manifest.contract.copy(sha256 = "not-a-sha256"))
        }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("sha256"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check reports a manifest owned file that is missing without mutation`() {
        val root = Files.createTempDirectory("agent-check-missing-owned-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        Files.delete(root.resolve(".claude/skills/sdd-feature/SKILL.md"))
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DRIFT, result.failure.code)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects a manifest that claims an extra owned file`() {
        val root = Files.createTempDirectory("agent-check-extra-owned-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            val provider = manifest.providers.single()
            manifest.copy(
                providers = listOf(
                    provider.copy(
                        files = provider.files + AgentIntegrationFileJson(
                            path = ".claude/skills/sdd-feature/extra.md",
                            sha256 = "a".repeat(64),
                        ),
                    ),
                ),
            )
        }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("ownership"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects a manifest naming an unsupported provider without mutation`() {
        val root = Files.createTempDirectory("agent-check-unknown-provider-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            manifest.copy(
                providers = manifest.providers.map {
                    it.copy(id = "unsupported-provider")
                },
            )
        }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("unsupported provider"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check redacts credential-like manifest paths and unsupported provider identifiers`() {
        val root = Files.createTempDirectory("agent-check-redacted-diagnostics-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val marker = "credential-marker-should-not-escape"
        rewriteManifest(root) { manifest ->
            manifest.copy(contract = manifest.contract.copy(path = "/$marker/skill.md"))
        }

        val absolutePathFailure = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, absolutePathFailure.failure.code)
        assertFalse(absolutePathFailure.failure.message.contains(marker))
        val providerRoot = Files.createTempDirectory("agent-check-redacted-provider-")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(providerRoot))
        rewriteManifest(providerRoot) { manifest -> manifest.copy(providers = manifest.providers.map { it.copy(id = marker) }) }
        val unsupportedProviderFailure = assertIs<SddResult.Failure>(service.check(providerRoot))
        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, unsupportedProviderFailure.failure.code)
        assertFalse(unsupportedProviderFailure.failure.message.contains(marker))
    }

    @Test
    fun `check redacts non-normalized and traversal manifest path diagnostics`() {
        val marker = "credential-marker-should-not-escape"
        listOf(
            "./$marker/skill.md",
            ".sdd/skills/../../$marker/skill.md",
        ).forEach { rawPath ->
            val root = Files.createTempDirectory("agent-check-redacted-path-")
            val service = serviceWithAvailableExecutables("claude")
            assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
            rewriteManifest(root) { manifest ->
                manifest.copy(contract = manifest.contract.copy(path = rawPath))
            }

            val failure = assertIs<SddResult.Failure>(service.check(root))

            assertEquals(FailureCode.INTEGRATION_DATA_INVALID, failure.failure.code)
            assertFalse(failure.failure.message.contains(rawPath), failure.failure.message)
            assertFalse(failure.failure.message.contains(marker), failure.failure.message)
            assertFalse(failure.failure.message.contains(root.toString()), failure.failure.message)
            assertFalse(failure.failure.message.contains("Exception"), failure.failure.message)
            assertFalse(Regex("""\bat\s+\S+\(""").containsMatchIn(failure.failure.message), failure.failure.message)
        }
    }

    @Test
    fun `check rejects blank manifest provider identifiers without mutation`() {
        val root = Files.createTempDirectory("agent-check-blank-provider-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest -> manifest.copy(providers = manifest.providers.map { it.copy(id = " ") }) }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check accepts configured provider missing from this machine without mutation`() {
        val root = Files.createTempDirectory("agent-check-configured-missing-")
        val initialized = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(initialized.initialize(root))
        val service = serviceWithAvailableExecutables()
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Success<AgentIntegrationReport>>(service.check(root))

        assertEquals(beforeCheck, snapshotEveryEntry(root))
        assertEquals(
            AgentCliDetectionStatus.MISSING,
            result.value.providers.single { it.id == AgentId("claude-code") }.detectionStatus,
        )
    }

    @Test
    fun `initialization rejects an unrelated generated target collision before writing another file`() {
        val root = Files.createTempDirectory("agent-collision-")
        val projection = root.resolve(".claude/skills/sdd-feature/SKILL.md")
        Files.createDirectories(projection.parent)
        Files.writeString(projection, "human maintained instructions\n")
        val beforeInitialize = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(serviceWithAvailableExecutables("claude").initialize(root))

        assertEquals(FailureCode.INTEGRATION_CONFLICT, result.failure.code)
        assertEquals(beforeInitialize, snapshotEveryEntry(root))
    }

    @Test
    fun `initialization rejects a sdd directory symlink without changing outside bytes`() {
        val root = Files.createTempDirectory("agent-sdd-link-")
        val outside = Files.createTempDirectory("agent-sdd-link-outside-")
        val outsideFile = outside.resolve("sentinel.txt")
        Files.writeString(outsideFile, "outside remains untouched\n")
        Files.createSymbolicLink(root.resolve(".sdd"), outside)
        val beforeInitialize = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(serviceWithAvailableExecutables("claude").initialize(root))

        assertEquals(FailureCode.IO_FAILURE, result.failure.code)
        assertEquals(beforeInitialize, snapshotEveryEntry(root))
        assertContentEquals("outside remains untouched\n".encodeToByteArray(), Files.readAllBytes(outsideFile))
    }

    @Test
    fun `initialization rejects an escaping native skills ancestor before writing another file`() {
        val root = Files.createTempDirectory("agent-native-ancestor-link-")
        val outside = Files.createTempDirectory("agent-native-ancestor-outside-")
        Files.createDirectories(root.resolve(".claude"))
        Files.createSymbolicLink(root.resolve(".claude/skills"), outside)
        val beforeInitialize = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(serviceWithAvailableExecutables("claude").initialize(root))

        assertEquals(FailureCode.IO_FAILURE, result.failure.code)
        assertEquals(beforeInitialize, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects an absolute manifest path without mutation`() {
        val root = Files.createTempDirectory("agent-check-absolute-path-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            manifest.copy(contract = manifest.contract.copy(path = "/outside/sdd-feature.md"))
        }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("relative"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects a manifest traversal path without mutation`() {
        val root = Files.createTempDirectory("agent-check-traversal-path-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            manifest.copy(contract = manifest.contract.copy(path = ".sdd/skills/../../outside.md"))
        }
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.INTEGRATION_DATA_INVALID, result.failure.code)
        assertTrue(result.failure.message.contains("escapes"))
        assertEquals(beforeCheck, snapshotEveryEntry(root))
    }

    @Test
    fun `check rejects a generated leaf symlink without following its target`() {
        val root = Files.createTempDirectory("agent-check-leaf-link-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val projection = root.resolve(".claude/skills/sdd-feature/SKILL.md")
        val outside = Files.createTempFile("agent-check-leaf-outside-", ".md")
        Files.writeString(outside, "outside projection\n")
        Files.delete(projection)
        Files.createSymbolicLink(projection, outside)
        val beforeCheck = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.check(root))

        assertEquals(FailureCode.IO_FAILURE, result.failure.code)
        assertEquals(beforeCheck, snapshotEveryEntry(root))
        assertContentEquals("outside projection\n".encodeToByteArray(), Files.readAllBytes(outside))
    }

    @Test
    fun `force repairs only a drifted generated file and preserves its sibling`() {
        val root = Files.createTempDirectory("agent-force-owned-only-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val projection = root.resolve(".claude/skills/sdd-feature/SKILL.md")
        val sibling = projection.parent.resolve("notes.md")
        Files.writeString(projection, "drifted projection\n")
        Files.writeString(sibling, "human notes\n")
        val siblingBeforeForce = Files.readAllBytes(sibling)

        val result = assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root, force = true))

        val expected = AgentIntegrationPlan.create("sdd", listOf(BuiltInAgentProviders.all().first())).files
            .single { it.relativePath == Path.of(".claude/skills/sdd-feature/SKILL.md") }
        assertContentEquals(expected.content, Files.readAllBytes(projection))
        assertContentEquals(siblingBeforeForce, Files.readAllBytes(sibling))
        assertEquals(listOf(Path.of(".claude/skills/sdd-feature/SKILL.md")), result.value.changedFiles)
    }

    @Test
    fun `force refuses a generated leaf symlink and preserves manifest ownership`() {
        val root = Files.createTempDirectory("agent-force-leaf-link-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val manifestBeforeForce = Files.readAllBytes(root.resolve(".sdd/agent-integration.json"))
        val projection = root.resolve(".claude/skills/sdd-feature/SKILL.md")
        val outside = Files.createTempFile("agent-force-leaf-outside-", ".md")
        Files.writeString(outside, "outside projection\n")
        Files.delete(projection)
        Files.createSymbolicLink(projection, outside)
        val beforeForce = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(service.initialize(root, force = true))

        assertEquals(FailureCode.IO_FAILURE, result.failure.code)
        assertEquals(beforeForce, snapshotEveryEntry(root))
        assertContentEquals("outside projection\n".encodeToByteArray(), Files.readAllBytes(outside))
        assertContentEquals(manifestBeforeForce, Files.readAllBytes(root.resolve(".sdd/agent-integration.json")))
    }

    @Test
    fun `force preserves recorded ownership when another provider becomes available`() {
        val root = Files.createTempDirectory("agent-force-recorded-ownership-")
        val claude = BuiltInAgentProviders.all().single { it.id == AgentId("claude-code") }
        val qwen = BuiltInAgentProviders.all().single { it.id == AgentId("qwen-code") }
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(claude), setOf("claude")).initialize(root),
        )
        val unrelatedProjection = root.resolve(".qwen/skills/sdd-feature/SKILL.md")
        Files.createDirectories(unrelatedProjection.parent)
        Files.writeString(unrelatedProjection, "human maintained qwen instructions\n")

        val result = assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(claude, qwen), setOf("claude", "qwen")).initialize(root, force = true),
        )

        val manifest = AgentIntegrationJson.decodeManifest(
            Files.readAllBytes(root.resolve(".sdd/agent-integration.json")),
        )
        assertEquals(listOf("claude-code"), manifest.providers.map { it.id })
        assertContentEquals("human maintained qwen instructions\n".encodeToByteArray(), Files.readAllBytes(unrelatedProjection))
        assertEquals(listOf(AgentId("claude-code")), result.value.providers.filter { it.configured }.map { it.id })
    }

    @Test
    fun `plain initialization regenerates a structurally valid prior projection`() {
        val root = Files.createTempDirectory("agent-regenerate-prior-")
        val oldProvider = versionedProvider("fixture", "fixture", "old projection\n")
        val currentProvider = versionedProvider("fixture", "fixture", "current projection\n")
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(oldProvider), setOf("fixture")).initialize(root),
        )

        val result = assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(currentProvider), setOf("fixture")).initialize(root),
        )

        val projection = root.resolve(".fixture/skills/sdd-feature/SKILL.md")
        val manifest = AgentIntegrationJson.decodeManifest(Files.readAllBytes(root.resolve(".sdd/agent-integration.json")))
        assertContentEquals("current projection\n".encodeToByteArray(), Files.readAllBytes(projection))
        assertEquals(sha256("current projection\n".encodeToByteArray()), manifest.providers.single().files.single().sha256)
        assertTrue(root.relativize(projection) in result.value.changedFiles)
    }

    @Test
    fun `plain initialization rejects content changed after ownership authorization`() {
        val root = Files.createTempDirectory("agent-authorization-install-handoff-")
        val relativePath = Path.of(".fixture/skills/sdd-feature/SKILL.md")
        val priorContent = "prior generated projection\n".encodeToByteArray()
        val currentContent = "current generated projection\n".encodeToByteArray()
        val concurrentContent = "concurrent user content\n".encodeToByteArray()
        val priorProvider = versionedProvider("fixture", "fixture", priorContent.decodeToString())
        val currentProvider = versionedProvider("fixture", "fixture", currentContent.decodeToString())
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(priorProvider), setOf("fixture")).initialize(root),
        )
        val priorManifestBytes = Files.readAllBytes(root.resolve(".sdd/agent-integration.json"))
        val priorManifest = AgentIntegrationJson.decodeManifest(priorManifestBytes)
        assertEquals(sha256(priorContent), priorManifest.providers.single().files.single().sha256)
        val files = WriteBeforeInstallFileAccess(
            delegate = ContainedIntegrationFiles(),
            targetPath = relativePath,
            concurrentContent = concurrentContent,
        )
        val service = serviceWithProviders(listOf(currentProvider), setOf("fixture"), files)

        val result = service.initialize(root)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.INTEGRATION_CONFLICT, failure.failure.code)
        assertContentEquals(concurrentContent, Files.readAllBytes(root.resolve(relativePath)))
        assertContentEquals(priorManifestBytes, Files.readAllBytes(root.resolve(".sdd/agent-integration.json")))
    }

    @Test
    fun `plain initialization conflicts when manifest changes between verification and plan preflight`() {
        val root = Files.createTempDirectory("agent-manifest-verification-preflight-")
        val contractPath = Path.of(".sdd/skills/sdd-feature.md")
        val projectionPath = Path.of(".fixture/skills/sdd-feature/SKILL.md")
        val manifestPath = Path.of(".sdd/agent-integration.json")
        val priorProjection = "prior generated projection\n".encodeToByteArray()
        val currentProjection = "current generated projection\n".encodeToByteArray()
        val concurrentManifest = "concurrent user manifest bytes\n".encodeToByteArray()
        val priorProvider = versionedProvider("fixture", "fixture", priorProjection.decodeToString())
        val currentProvider = versionedProvider("fixture", "fixture", currentProjection.decodeToString())
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(priorProvider), setOf("fixture")).initialize(root),
        )
        val verifiedManifest = AgentIntegrationJson.decodeManifest(Files.readAllBytes(root.resolve(manifestPath)))
        assertEquals(sha256(priorProjection), verifiedManifest.providers.single().files.single().sha256)
        val priorContract = Files.readAllBytes(root.resolve(contractPath))
        val files = WriteBeforeSecondManifestReadFileAccess(
            delegate = ContainedIntegrationFiles(),
            manifestPath = manifestPath,
            concurrentContent = concurrentManifest,
        )
        val service = serviceWithProviders(listOf(currentProvider), setOf("fixture"), files)

        val result = service.initialize(root, force = false)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.INTEGRATION_CONFLICT, failure.failure.code)
        assertContentEquals(priorContract, Files.readAllBytes(root.resolve(contractPath)))
        assertContentEquals(priorProjection, Files.readAllBytes(root.resolve(projectionPath)))
        assertContentEquals(concurrentManifest, Files.readAllBytes(root.resolve(manifestPath)))
    }

    @Test
    fun `force regenerates a structurally valid prior projection within recorded ownership`() {
        val root = Files.createTempDirectory("agent-force-regenerate-prior-")
        val oldProvider = versionedProvider("fixture", "fixture", "old projection\n")
        val currentProvider = versionedProvider("fixture", "fixture", "current projection\n")
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(oldProvider), setOf("fixture")).initialize(root),
        )

        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(currentProvider), setOf("fixture")).initialize(root, force = true),
        )

        assertContentEquals(
            "current projection\n".encodeToByteArray(),
            Files.readAllBytes(root.resolve(".fixture/skills/sdd-feature/SKILL.md")),
        )
    }

    @Test
    fun `plain initialization conflicts when a prior owned projection was locally modified`() {
        val root = Files.createTempDirectory("agent-regenerate-conflict-")
        val oldProvider = versionedProvider("fixture", "fixture", "old projection\n")
        val currentProvider = versionedProvider("fixture", "fixture", "current projection\n")
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(oldProvider), setOf("fixture")).initialize(root),
        )
        val projection = root.resolve(".fixture/skills/sdd-feature/SKILL.md")
        Files.writeString(projection, "locally modified\n")
        val beforeInitialize = snapshotEveryEntry(root)

        val result = assertIs<SddResult.Failure>(
            serviceWithProviders(listOf(currentProvider), setOf("fixture")).initialize(root),
        )

        assertEquals(FailureCode.INTEGRATION_CONFLICT, result.failure.code)
        assertEquals(beforeInitialize, snapshotEveryEntry(root))
    }

    @Test
    fun `check and doctor report deterministic projection drift from a valid prior manifest`() {
        val root = Files.createTempDirectory("agent-prior-projection-drift-")
        val oldProvider = versionedProvider("fixture", "fixture", "old projection\n")
        val currentProvider = versionedProvider("fixture", "fixture", "current projection\n")
        assertIs<SddResult.Success<AgentIntegrationReport>>(
            serviceWithProviders(listOf(oldProvider), setOf("fixture")).initialize(root),
        )
        val service = serviceWithProviders(listOf(currentProvider), setOf("fixture"))
        val beforeDiagnostics = snapshotEveryEntry(root)

        val check = assertIs<SddResult.Failure>(service.check(root))
        val doctor = assertIs<SddResult.Success<AgentIntegrationReport>>(service.doctor(root)).value

        assertEquals(FailureCode.INTEGRATION_DRIFT, check.failure.code)
        assertEquals(listOf(Path.of(".fixture/skills/sdd-feature/SKILL.md")), doctor.drift)
        assertEquals("sdd init --force", doctor.correctiveCommand)
        assertEquals(beforeDiagnostics, snapshotEveryEntry(root))
    }

    @Test
    fun `check and doctor report stale recorded hashes as repairable drift without mutation`() {
        val root = Files.createTempDirectory("agent-stale-recorded-hash-")
        val service = serviceWithAvailableExecutables("claude")
        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        rewriteManifest(root) { manifest ->
            manifest.copy(contract = manifest.contract.copy(sha256 = "a".repeat(64)))
        }
        val beforeDiagnostics = snapshotEveryEntry(root)

        val check = assertIs<SddResult.Failure>(service.check(root))
        val doctor = assertIs<SddResult.Success<AgentIntegrationReport>>(service.doctor(root)).value

        assertEquals(FailureCode.INTEGRATION_DRIFT, check.failure.code)
        assertEquals("sdd init --force", doctor.correctiveCommand)
        assertTrue(
            Path.of(".sdd/skills/sdd-feature.md") in doctor.drift ||
                Path.of(".sdd/agent-integration.json") in doctor.drift,
        )
        assertEquals(beforeDiagnostics, snapshotEveryEntry(root))
    }

    private fun rewriteManifest(
        root: Path,
        transform: (AgentIntegrationManifestJson) -> AgentIntegrationManifestJson,
    ) {
        val path = root.resolve(".sdd/agent-integration.json")
        val manifest = AgentIntegrationJson.decodeManifest(Files.readAllBytes(path))
        Files.write(path, AgentIntegrationJson.encodeManifest(transform(manifest)))
    }

    private fun serviceWithAvailableExecutables(vararg executableNames: String): AgentIntegrationService {
        val directory = Files.createTempDirectory("agent-safety-executables-")
        executableNames.forEach { name ->
            val executable = Files.writeString(directory.resolve(name), "fixture")
            check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
        }
        return AgentIntegrationService(
            providers = BuiltInAgentProviders.all(),
            detector = AgentCliDetector(directory.toString(), SuccessfulProbe),
            files = ContainedIntegrationFiles(),
        )
    }

    private fun serviceWithProviders(
        providers: List<AgentProjectIntegrationProvider>,
        executableNames: Set<String>,
        files: IntegrationFileAccess = ContainedIntegrationFiles(),
    ): AgentIntegrationService {
        val directory = Files.createTempDirectory("agent-safety-providers-")
        executableNames.forEach { name ->
            val executable = Files.writeString(directory.resolve(name), "fixture")
            check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
        }
        return AgentIntegrationService(
            providers = providers,
            detector = AgentCliDetector(directory.toString(), SuccessfulProbe),
            files = files,
        )
    }

    private class WriteBeforeInstallFileAccess(
        private val delegate: IntegrationFileAccess,
        private val targetPath: Path,
        private val concurrentContent: ByteArray,
    ) : IntegrationFileAccess {
        override fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?> =
            delegate.readContained(root, relativePath)

        override fun install(
            root: Path,
            relativePath: Path,
            content: ByteArray,
            expectedExisting: ByteArray?,
        ): SddResult<Unit> {
            if (relativePath == targetPath) {
                Files.write(root.resolve(relativePath), concurrentContent)
            }
            return delegate.install(root, relativePath, content, expectedExisting)
        }
    }

    private class WriteBeforeSecondManifestReadFileAccess(
        private val delegate: IntegrationFileAccess,
        private val manifestPath: Path,
        private val concurrentContent: ByteArray,
    ) : IntegrationFileAccess {
        private var manifestReadCount: Int = 0

        override fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?> {
            if (relativePath == manifestPath && ++manifestReadCount == 2) {
                Files.write(root.resolve(relativePath), concurrentContent)
            }
            return delegate.readContained(root, relativePath)
        }

        override fun install(
            root: Path,
            relativePath: Path,
            content: ByteArray,
            expectedExisting: ByteArray?,
        ): SddResult<Unit> = delegate.install(root, relativePath, content, expectedExisting)
    }

    private fun versionedProvider(
        id: String,
        executableName: String,
        projection: String,
    ): AgentProjectIntegrationProvider = object : AgentProjectIntegrationProvider {
        override val id: AgentId = AgentId(id)
        override val detection: AgentCliDetectionSpec = AgentCliDetectionSpec(listOf(executableName), listOf("--version"))

        override fun render(contract: AgentSkillContract): List<GeneratedAgentFile> = listOf(
            GeneratedAgentFile(Path.of(".$id/skills/sdd-feature/SKILL.md"), projection.encodeToByteArray()),
        )
    }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private object SuccessfulProbe : AgentCliProbe {
        override fun run(executable: Path, arguments: List<String>): ProbeOutcome =
            ProbeOutcome.Completed(0, "fixture 1.2.3\\n".encodeToByteArray(), truncated = false)
    }
}

internal data class IntegrationEntrySnapshot(
    val relativePath: String,
    val kind: String,
    val bytes: List<Byte>?,
    val symlinkTarget: String?,
    val modifiedMillis: Long,
)

internal fun snapshotEveryEntry(root: Path): List<IntegrationEntrySnapshot> {
    if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
    return Files.walk(root).use { entries ->
        entries
            .filter { it != root }
            .map { path ->
                val attributes = Files.readAttributes(
                    path,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
                IntegrationEntrySnapshot(
                    relativePath = root.relativize(path).toString(),
                    kind = when {
                        attributes.isSymbolicLink -> "SYMLINK"
                        attributes.isDirectory -> "DIRECTORY"
                        attributes.isRegularFile -> "REGULAR"
                        else -> "OTHER"
                    },
                    bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                    symlinkTarget = if (attributes.isSymbolicLink) Files.readSymbolicLink(path).toString() else null,
                    modifiedMillis = attributes.lastModifiedTime().toMillis(),
                )
            }
            .sorted(compareBy(IntegrationEntrySnapshot::relativePath))
            .toList()
    }
}

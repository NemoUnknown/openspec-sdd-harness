package dev.sdd.harness.agent.local

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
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

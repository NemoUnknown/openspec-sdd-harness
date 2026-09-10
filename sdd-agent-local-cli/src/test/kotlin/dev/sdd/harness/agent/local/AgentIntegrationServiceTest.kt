package dev.sdd.harness.agent.local

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.attribute.BasicFileAttributes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentIntegrationServiceTest {
    @Test
    fun `first initialization writes only the available Claude projection and manifest`() {
        val root = Files.createTempDirectory("agent-integration-first-")
        val providers = BuiltInAgentProviders.all()
        val claude = providers.single { it.id == AgentId("claude-code") }
        val service = serviceWithAvailableExecutables("claude")

        val result = service.initialize(root)

        assertIs<SddResult.Success<AgentIntegrationReport>>(result)
        val plan = AgentIntegrationPlan.create("sdd", listOf(claude))
        assertContentEquals(
            plan.files.single { it.relativePath == Path.of(".sdd/skills/sdd-feature.md") }.content,
            Files.readAllBytes(root.resolve(".sdd/skills/sdd-feature.md")),
        )
        assertContentEquals(
            plan.files.single { it.relativePath == Path.of(".claude/skills/sdd-feature/SKILL.md") }.content,
            Files.readAllBytes(root.resolve(".claude/skills/sdd-feature/SKILL.md")),
        )
        assertContentEquals(plan.manifestBytes, Files.readAllBytes(root.resolve(".sdd/agent-integration.json")))
        assertFalse(Files.exists(root.resolve(".qwen"), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun `detected providers are written in sorted manifest order`() {
        val root = Files.createTempDirectory("agent-integration-both-")
        val service = serviceWithAvailableExecutables("qwen", "claude")

        val result = service.initialize(root)

        assertIs<SddResult.Success<AgentIntegrationReport>>(result)
        val manifest = AgentIntegrationJson.decodeManifest(
            Files.readAllBytes(root.resolve(".sdd/agent-integration.json")),
        )
        assertEquals(listOf("claude-code", "qwen-code"), manifest.providers.map { it.id })
        assertTrue(Files.isRegularFile(root.resolve(".claude/skills/sdd-feature/SKILL.md")))
        assertTrue(Files.isRegularFile(root.resolve(".qwen/skills/sdd-feature/SKILL.md")))
    }

    @Test
    fun `repeated initialization leaves every repository entry unchanged`() {
        val root = Files.createTempDirectory("agent-integration-repeat-")
        val service = serviceWithAvailableExecutables("claude", "qwen")

        assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))
        val before = snapshotEveryEntry(root)

        val second = service.initialize(root)

        assertIs<SddResult.Success<AgentIntegrationReport>>(second)
        assertEquals(before, snapshotEveryEntry(root))
    }

    @Test
    fun `manifest installation failure leaves no manifest behind`() {
        val root = Files.createTempDirectory("agent-integration-manifest-failure-")
        val service = AgentIntegrationService(
            providers = BuiltInAgentProviders.all(),
            detector = detectorWithAvailableExecutables("claude"),
            files = FailBeforeManifestFileAccess(ContainedIntegrationFiles()),
        )

        val result = service.initialize(root)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertFalse(Files.exists(root.resolve(".sdd/agent-integration.json"), LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.isRegularFile(root.resolve(".sdd/skills/sdd-feature.md")))
        assertTrue(Files.isRegularFile(root.resolve(".claude/skills/sdd-feature/SKILL.md")))
    }

    @Test
    fun `no supported agent leaves no integration entries`() {
        val root = Files.createTempDirectory("agent-integration-none-")
        val emptyPath = Files.createTempDirectory("agent-integration-empty-path-")
        val service = AgentIntegrationService(
            providers = BuiltInAgentProviders.all(),
            detector = AgentCliDetector(emptyPath.toString(), SuccessfulProbe),
            files = ContainedIntegrationFiles(),
        )

        val result = service.initialize(root)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.NO_SUPPORTED_AGENT_FOUND, failure.failure.code)
        assertFalse(Files.exists(root.resolve(".sdd"), LinkOption.NOFOLLOW_LINKS))
        assertFalse(Files.exists(root.resolve(".claude"), LinkOption.NOFOLLOW_LINKS))
        assertFalse(Files.exists(root.resolve(".qwen"), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun `atomic move unsupported preserves the old target and removes its temporary sibling`() {
        val root = Files.createTempDirectory("agent-integration-atomic-move-")
        val relativePath = Path.of(".sdd/skills/sdd-feature.md")
        val target = root.resolve(relativePath)
        Files.createDirectories(target.parent)
        Files.writeString(target, "old bytes\n")
        val files = ContainedIntegrationFiles { temporary, destination, _ ->
            throw AtomicMoveNotSupportedException(
                temporary.toString(),
                destination.toString(),
                "simulated unsupported atomic move",
            )
        }

        val result = files.install(
            root,
            relativePath,
            "new bytes\n".encodeToByteArray(),
            "old bytes\n".encodeToByteArray(),
        )

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertContentEquals("old bytes\n".encodeToByteArray(), Files.readAllBytes(target))
        Files.list(target.parent).use { entries ->
            assertEquals(listOf(target.fileName.toString()), entries.map { it.fileName.toString() }.sorted().toList())
        }
    }

    @Test
    fun `atomic move cleanup failure is reported without exposing temporary paths`() {
        val root = Files.createTempDirectory("agent-integration-cleanup-failure-")
        val relativePath = Path.of(".sdd/skills/sdd-feature.md")
        val target = root.resolve(relativePath)
        Files.createDirectories(target.parent)
        Files.writeString(target, "old bytes\n")
        val files = ContainedIntegrationFiles { temporary, destination, _ ->
            Files.delete(temporary)
            Files.createDirectory(temporary)
            Files.writeString(temporary.resolve("occupied"), "do not remove recursively\n")
            throw AtomicMoveNotSupportedException(
                temporary.toString(),
                destination.toString(),
                "primary atomic move failure",
            )
        }

        val result = files.install(
            root,
            relativePath,
            "new bytes\n".encodeToByteArray(),
            "old bytes\n".encodeToByteArray(),
        )

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertTrue(failure.failure.message.contains("atomic replacement is not supported"))
        assertTrue(failure.failure.message.contains("temporary sibling cleanup failed"))
        assertFalse(failure.failure.message.contains(root.toString()))
        assertFalse(failure.failure.message.contains("primary atomic move failure"))
        assertContentEquals("old bytes\n".encodeToByteArray(), Files.readAllBytes(target))
    }

    @Test
    fun `replace never clobbers bytes that appear after validation`() {
        val root = Files.createTempDirectory("agent-integration-racing-replace-")
        val relativePath = Path.of(".sdd/skills/sdd-feature.md")
        val target = root.resolve(relativePath)
        Files.createDirectories(target.parent)
        Files.writeString(target, "validated owned bytes\n")
        val files = ContainedIntegrationFiles { _, destination, _ ->
            Files.writeString(destination, "concurrent bytes\n")
        }

        val result = files.install(
            root,
            relativePath,
            "new generated bytes\n".encodeToByteArray(),
            "validated owned bytes\n".encodeToByteArray(),
        )

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.INTEGRATION_CONFLICT, failure.failure.code)
        assertContentEquals("concurrent bytes\n".encodeToByteArray(), Files.readAllBytes(target))
    }

    @Test
    fun `replacement revalidation failure removes its temporary sibling`() {
        val root = Files.createTempDirectory("agent-integration-revalidation-cleanup-")
        val relativePath = Path.of(".sdd/skills/sdd-feature.md")
        val target = root.resolve(relativePath)
        Files.createDirectories(target.parent)
        Files.writeString(target, "validated owned bytes\n")
        val files = ContainedIntegrationFiles { _, destination, _ ->
            Files.delete(destination)
            Files.createDirectory(destination)
        }

        val result = files.install(
            root,
            relativePath,
            "new generated bytes\n".encodeToByteArray(),
            "validated owned bytes\n".encodeToByteArray(),
        )

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertTrue(failure.failure.message.contains("not a regular file"))
        assertFalse(failure.failure.message.contains("temporary sibling cleanup failed"))
        assertTrue(Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS))
        val ownedTemporarySiblings = Files.list(target.parent).use { entries ->
            entries
                .map { it.fileName.toString() }
                .filter { it.startsWith(".${target.fileName}.sdd-") && it.endsWith(".tmp") }
                .toList()
        }
        assertEquals(emptyList(), ownedTemporarySiblings)
    }

    @Test
    fun `create never treats a concurrent target as an installation I O failure`() {
        val root = Files.createTempDirectory("agent-integration-racing-create-")
        val relativePath = Path.of(".sdd/skills/sdd-feature.md")
        val target = root.resolve(relativePath)
        val files = ContainedIntegrationFiles { _, destination, _ ->
            Files.writeString(destination, "concurrent bytes\n")
        }

        val result = files.install(
            root,
            relativePath,
            "new generated bytes\n".encodeToByteArray(),
            null,
        )

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.INTEGRATION_CONFLICT, failure.failure.code)
        assertContentEquals("concurrent bytes\n".encodeToByteArray(), Files.readAllBytes(target))
    }

    @Test
    fun `contained filesystem failures do not expose absolute roots or credential-like path text`() {
        val marker = "credential-marker-should-not-escape"
        val missingRoot = Files.createTempDirectory("agent-integration-$marker-")
        Files.delete(missingRoot)

        val result = ContainedIntegrationFiles().readContained(missingRoot, Path.of(".sdd/agent-integration.json"))

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertTrue(failure.failure.message.contains("could not inspect repository root"))
        assertFalse(failure.failure.message.contains(marker))
        assertFalse(failure.failure.message.contains(missingRoot.toString()))
    }

    @Test
    fun `harness command report uses the injected detector PATH`() {
        val root = Files.createTempDirectory("agent-integration-injected-path-")
        val executableDirectory = Files.createTempDirectory("agent-integration-detector-path-")
        val claude = Files.writeString(executableDirectory.resolve("claude"), "fixture")
        val sdd = Files.writeString(executableDirectory.resolve("sdd"), "fixture")
        check(claude.toFile().setExecutable(true)) { "Could not mark $claude executable" }
        check(sdd.toFile().setExecutable(true)) { "Could not mark $sdd executable" }
        val service = AgentIntegrationService(
            providers = BuiltInAgentProviders.all(),
            detector = AgentCliDetector(executableDirectory.toString(), SuccessfulProbe),
            files = ContainedIntegrationFiles(),
        )

        val result = assertIs<SddResult.Success<AgentIntegrationReport>>(service.initialize(root))

        assertEquals(HarnessCommandStatus.AVAILABLE_FROM_PATH, result.value.harnessCommandStatus)
        assertEquals(sdd.toRealPath(), result.value.harnessCommandPath)
    }

    @Test
    fun `generated-file leaf symbolic link is rejected before any integration file write`() {
        val root = Files.createTempDirectory("agent-integration-leaf-link-")
        val outsideTarget = Files.createTempFile("agent-integration-outside-leaf-", ".md")
        Files.writeString(outsideTarget, "outside leaf bytes\n")
        val generatedLeaf = root.resolve(".claude/skills/sdd-feature/SKILL.md")
        Files.createDirectories(generatedLeaf.parent)
        Files.createSymbolicLink(generatedLeaf, outsideTarget)
        val before = snapshotEveryEntry(root)
        val service = serviceWithAvailableExecutables("claude")

        val result = service.initialize(root)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertEquals(before, snapshotEveryEntry(root))
        assertContentEquals("outside leaf bytes\n".encodeToByteArray(), Files.readAllBytes(outsideTarget))
        assertFalse(Files.exists(root.resolve(".sdd"), LinkOption.NOFOLLOW_LINKS))
    }

    @Test
    fun `escaping existing ancestor symbolic link is rejected before any integration file write`() {
        val root = Files.createTempDirectory("agent-integration-ancestor-link-")
        val outsideDirectory = Files.createTempDirectory("agent-integration-outside-ancestor-")
        val outsideTarget = outsideDirectory.resolve("sdd-feature/SKILL.md")
        Files.createDirectories(outsideTarget.parent)
        Files.writeString(outsideTarget, "outside ancestor bytes\n")
        Files.createDirectories(root.resolve(".claude"))
        Files.createSymbolicLink(root.resolve(".claude/skills"), outsideDirectory)
        val before = snapshotEveryEntry(root)
        val service = serviceWithAvailableExecutables("claude")

        val result = service.initialize(root)

        val failure = assertIs<SddResult.Failure>(result)
        assertEquals(FailureCode.IO_FAILURE, failure.failure.code)
        assertEquals(before, snapshotEveryEntry(root))
        assertContentEquals("outside ancestor bytes\n".encodeToByteArray(), Files.readAllBytes(outsideTarget))
        assertFalse(Files.exists(root.resolve(".sdd"), LinkOption.NOFOLLOW_LINKS))
    }

    private fun serviceWithAvailableExecutables(vararg executableNames: String): AgentIntegrationService =
        AgentIntegrationService(
            providers = BuiltInAgentProviders.all(),
            detector = detectorWithAvailableExecutables(*executableNames),
            files = ContainedIntegrationFiles(),
        )

    private fun detectorWithAvailableExecutables(vararg executableNames: String): AgentCliDetector {
        val directory = Files.createTempDirectory("agent-integration-executables-")
        executableNames.forEach { name ->
            val executable = Files.writeString(directory.resolve(name), "fixture")
            check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
        }
        return AgentCliDetector(directory.toString(), SuccessfulProbe)
    }

    private data class EntrySnapshot(
        val relativePath: String,
        val kind: String,
        val bytes: List<Byte>?,
        val symlinkTarget: String?,
        val modifiedMillis: Long,
    )

    private fun snapshotEveryEntry(root: Path): List<EntrySnapshot> {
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
                    EntrySnapshot(
                        relativePath = root.relativize(path).toString(),
                        kind = when {
                            attributes.isSymbolicLink -> "SYMLINK"
                            attributes.isDirectory -> "DIRECTORY"
                            attributes.isRegularFile -> "REGULAR"
                            else -> "OTHER"
                        },
                        bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                        symlinkTarget = if (attributes.isSymbolicLink) {
                            Files.readSymbolicLink(path).toString()
                        } else {
                            null
                        },
                        modifiedMillis = attributes.lastModifiedTime().toMillis(),
                    )
                }
                .sorted(compareBy(EntrySnapshot::relativePath))
                .toList()
        }
    }

    private class FailBeforeManifestFileAccess(
        private val delegate: IntegrationFileAccess,
    ) : IntegrationFileAccess {
        override fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?> =
            delegate.readContained(root, relativePath)

        override fun install(
            root: Path,
            relativePath: Path,
            content: ByteArray,
            expectedExisting: ByteArray?,
        ): SddResult<Unit> =
            if (relativePath == Path.of(".sdd/agent-integration.json")) {
                SddResult.Failure(SddFailure(FailureCode.IO_FAILURE, "simulated manifest interruption"))
            } else {
                delegate.install(root, relativePath, content, expectedExisting)
            }
    }

    private object SuccessfulProbe : AgentCliProbe {
        override fun run(executable: Path, arguments: List<String>): ProbeOutcome =
            ProbeOutcome.Completed(0, "fixture 1.2.3\\n".encodeToByteArray(), truncated = false)
    }
}

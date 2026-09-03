package dev.sdd.harness.cli

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.readBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentIntegrationCommandAcceptanceTest {
    @Test
    fun `init configures detected providers and renders only repository relative generated files`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("init")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("claude-code: CONFIGURED_AVAILABLE"), result.output)
        assertTrue(result.output.contains("qwen-code: CONFIGURED_AVAILABLE"), result.output)
        assertTrue(result.output.contains(".sdd/skills/sdd-feature.md"), result.output)
        assertTrue(result.output.contains(".claude/skills/sdd-feature/SKILL.md"), result.output)
        assertTrue(result.output.contains(".qwen/skills/sdd-feature/SKILL.md"), result.output)
        assertFalse(result.output.contains(fixture.root.toString()), result.output)
        assertTrue(Files.isRegularFile(fixture.root.resolve(".sdd/agent-integration.json")))
    }

    @Test
    fun `init check confirms synchronization without changing repository or runtime entries`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val beforeCheck = snapshotEveryEntry(fixture.root)

        val result = fixture.run("init", "--check")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Integration synchronized"), result.output)
        assertEquals(beforeCheck, snapshotEveryEntry(fixture.root))
    }

    @Test
    fun `init force repairs only declared drift`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val contract = fixture.root.resolve(".sdd/skills/sdd-feature.md")
        val expectedContract = contract.readBytes()
        val neighbor = fixture.root.resolve(".claude/skills/sdd-feature/notes.md")
        neighbor.writeText("keep this local note\\n")
        contract.writeText("locally changed contract\\n")
        val beforeForce = snapshotEveryEntry(fixture.root)

        val result = fixture.run("init", "--force")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains(".sdd/skills/sdd-feature.md"), result.output)
        assertContentEquals(expectedContract, contract.readBytes())
        assertEquals("keep this local note\\n", Files.readString(neighbor))
        assertEquals(
            setOf(".sdd/skills/sdd-feature.md"),
            changedRegularFilePaths(beforeForce, snapshotEveryEntry(fixture.root)),
        )
    }

    @Test
    fun `doctor renders provider statuses in stable order without changing repository or runtime entries`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val beforeDoctor = snapshotEveryEntry(fixture.root)

        val result = fixture.run("doctor")

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("claude-code: CONFIGURED_AVAILABLE"), result.output)
        assertTrue(result.output.contains("qwen-code: CONFIGURED_AVAILABLE"), result.output)
        assertTrue(result.output.indexOf("claude-code: CONFIGURED_AVAILABLE") < result.output.indexOf("qwen-code: CONFIGURED_AVAILABLE"))
        assertTrue(result.output.contains("Harness command: MISSING_FROM_PATH"), result.output)
        assertTrue(result.output.contains("Next: sdd init --check"), result.output)
        assertFalse(result.output.contains(fixture.root.toString()), result.output)
        assertEquals(beforeDoctor, snapshotEveryEntry(fixture.root))
    }

    @Test
    fun `init and doctor malformed shapes use command specific usage`() {
        val fixture = CliTestFixture.create()

        val init = fixture.run("init", "--unknown")
        val doctor = fixture.run("doctor", "extra")

        assertEquals(2, init.exitCode)
        assertEquals("", init.output)
        assertEquals("Usage: sdd init [--check|--force]\n", init.error)
        assertEquals(2, doctor.exitCode)
        assertEquals("", doctor.output)
        assertEquals("Usage: sdd doctor\n", doctor.error)
    }

    private fun changedRegularFilePaths(
        before: List<RepositoryEntrySnapshot>,
        after: List<RepositoryEntrySnapshot>,
    ): Set<String> {
        val beforeByPath = before.associateBy(RepositoryEntrySnapshot::relativePath)
        val afterByPath = after.associateBy(RepositoryEntrySnapshot::relativePath)
        return (beforeByPath.keys + afterByPath.keys)
            .filter { path ->
                beforeByPath[path]?.kind == "REGULAR" || afterByPath[path]?.kind == "REGULAR"
            }
            .filter { path -> beforeByPath[path] != afterByPath[path] }
            .toSet()
    }
}

private data class RepositoryEntrySnapshot(
    val relativePath: String,
    val kind: String,
    val bytes: List<Byte>?,
    val symlinkTarget: String?,
    val modifiedMillis: Long,
)

private fun snapshotEveryEntry(root: Path): List<RepositoryEntrySnapshot> {
    if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
    return Files.walk(root).use { entries ->
        entries
            .filter { it != root }
            .map { path ->
                val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                RepositoryEntrySnapshot(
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
            .toList()
            .sortedBy(RepositoryEntrySnapshot::relativePath)
    }
}

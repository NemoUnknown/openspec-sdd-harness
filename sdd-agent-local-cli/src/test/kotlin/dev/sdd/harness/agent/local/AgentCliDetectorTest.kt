package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.id.AgentId
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentCliDetectorTest {
    private val provider = fixtureProvider(
        id = "fixture",
        executableNames = listOf("fixture", "fixture-alt"),
        versionArguments = listOf("--version"),
    )

    @Test
    fun `detects the first executable in PATH and returns its bounded version`() {
        val first = executableDirectory("first", "fixture")
        val second = executableDirectory("second", "fixture")
        val detector = AgentCliDetector(
            path = listOf(first, second).joinToString(File.pathSeparator),
            probe = FakeProbe.success("fixture 1.2.3\n"),
        )

        val result = detector.detect(provider)

        assertEquals(AgentCliDetectionStatus.AVAILABLE, result.status)
        assertEquals(first.resolve("fixture").toRealPath(), result.executable)
        assertEquals("1.2.3", result.version)
        assertEquals(14, result.capturedBytes)
    }

    @Test
    fun `prefers the first executable name before applying PATH order`() {
        val earlier = executableDirectory("earlier-alternate", "fixture-alt")
        val later = executableDirectory("later-preferred", "fixture")
        val detector = AgentCliDetector(
            path = listOf(earlier, later).joinToString(File.pathSeparator),
            probe = FakeProbe.success("fixture 1.2.3\n"),
        )

        val result = detector.detect(provider)

        assertEquals(AgentCliDetectionStatus.AVAILABLE, result.status)
        assertEquals(later.resolve("fixture").toRealPath(), result.executable)
    }

    @Test
    fun `reports a missing executable without probing`() {
        val missing = AgentCliDetector(
            path = Files.createTempDirectory("agent-cli-empty-").toString(),
            probe = FakeProbe.success("must not become available"),
        ).detect(provider)

        assertEquals(AgentCliDetectionStatus.MISSING, missing.status)
        assertNull(missing.executable)
        assertNull(missing.version)
        assertEquals(0, missing.capturedBytes)
    }

    @Test
    fun `reports a non-zero version probe as failed`() {
        val directory = executableDirectory("non-zero", "fixture")
        val nonZero = AgentCliDetector(
            path = directory.toString(),
            probe = FakeProbe(ProbeOutcome.Completed(7, "bad version\n".encodeToByteArray(), truncated = false)),
        ).detect(provider)

        assertEquals(AgentCliDetectionStatus.VERSION_FAILED, nonZero.status)
        assertEquals(directory.resolve("fixture").toRealPath(), nonZero.executable)
        assertNull(nonZero.version)
        assertEquals(12, nonZero.capturedBytes)
    }

    @Test
    fun `reports a timed-out version probe as failed`() {
        val directory = executableDirectory("timeout", "fixture")
        val timedOut = AgentCliDetector(
            path = directory.toString(),
            probe = FakeProbe(ProbeOutcome.TimedOut),
        ).detect(provider)

        assertEquals(AgentCliDetectionStatus.VERSION_FAILED, timedOut.status)
        assertEquals(directory.resolve("fixture").toRealPath(), timedOut.executable)
        assertNull(timedOut.version)
        assertEquals(0, timedOut.capturedBytes)
    }

    @Test
    fun `extracts only a compact version token from successful combined probe output`() {
        val directory = executableDirectory("sanitized-version", "fixture")
        val executablePathMarker = "/private/agent-bin/fixture"
        val secretMarker = "token=not-for-diagnostics"
        val rawOutput = """
            fixture 1.2.3
            $executablePathMarker
            provider startup noise
            $secretMarker
        """.trimIndent() + "\n"
        val detected = AgentCliDetector(
            path = directory.toString(),
            probe = FakeProbe.success(rawOutput),
        ).detect(provider)

        assertEquals(AgentCliDetectionStatus.AVAILABLE, detected.status)
        assertEquals("1.2.3", detected.version)
        assertTrue(requireNotNull(detected.version).length <= 64)
        assertFalse(requireNotNull(detected.version).contains("fixture"))
        assertFalse(requireNotNull(detected.version).contains(executablePathMarker))
        assertFalse(requireNotNull(detected.version).contains(secretMarker))
        assertEquals(rawOutput.encodeToByteArray().size, detected.capturedBytes)
    }

    @Test
    fun `reports the bounded byte count from an oversized version probe`() {
        val directory = executableDirectory("oversized", "fixture")
        val oversized = AgentCliDetector(
            path = directory.toString(),
            probe = FakeProbe(
                ProbeOutcome.Completed(0, ByteArray(65_536) { 'x'.code.toByte() }, truncated = true),
            ),
        ).detect(provider)

        assertEquals(AgentCliDetectionStatus.AVAILABLE, oversized.status)
        assertEquals(65_536, oversized.capturedBytes)
        assertNull(oversized.version)
    }

    @Test
    fun `rejects version tokens with credential-like or unrelated suffixes`() {
        val directory = executableDirectory("suspicious-version", "fixture")
        val tokenLike = AgentCliDetector(directory.toString(), FakeProbe.success("token=1.2.3-reviewCredential\n"))
            .detect(provider)
        val unrelatedSuffix = AgentCliDetector(directory.toString(), FakeProbe.success("fixture 1.2.3-secret_token\n"))
            .detect(provider)

        assertNull(tokenLike.version)
        assertNull(unrelatedSuffix.version)
    }

    @Test
    fun `continues accepting normal compact version formats`() {
        val directory = executableDirectory("normal-version", "fixture")
        val detected = AgentCliDetector(directory.toString(), FakeProbe.success("fixture 1.2.3-rc.1\n"))
            .detect(provider)

        assertEquals("1.2.3-rc.1", detected.version)
    }
}

class ProcessAgentCliProbeTest {
    private val java = Path.of(System.getProperty("java.home"), "bin", "java")

    @Test
    fun `runs a version probe without a shell`() {
        val outcome = ProcessAgentCliProbe(Duration.ofSeconds(5), 65_536)
            .run(java, fixtureArguments("success"))

        val completed = assertIs<ProbeOutcome.Completed>(outcome)
        assertEquals(0, completed.exitCode)
        assertContentEquals("fixture 1.2.3\n".encodeToByteArray(), completed.output)
        assertEquals(false, completed.truncated)
    }

    @Test
    fun `returns the non-zero exit from a failed probe`() {
        val outcome = ProcessAgentCliProbe(Duration.ofSeconds(5), 65_536)
            .run(java, fixtureArguments("failure"))

        val completed = assertIs<ProbeOutcome.Completed>(outcome)
        assertEquals(7, completed.exitCode)
        assertContentEquals(byteArrayOf(), completed.output)
        assertEquals(false, completed.truncated)
    }

    @Test
    fun `drains oversized output while retaining only the byte limit`() {
        val outcome = ProcessAgentCliProbe(Duration.ofSeconds(5), 65_536)
            .run(java, fixtureArguments("oversized"))

        val completed = assertIs<ProbeOutcome.Completed>(outcome)
        assertEquals(0, completed.exitCode)
        assertEquals(65_536, completed.output.size)
        assertTrue(completed.output.all { it == 'x'.code.toByte() })
        assertEquals(true, completed.truncated)
    }

    @Test
    fun `forcibly terminates a timed-out process and bounds inherited output cleanup`() {
        val parentPidFile = Files.createTempFile("agent-cli-parent-", ".pid")
        val descendantPidFile = Files.createTempFile("agent-cli-descendant-", ".pid")
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "agent-cli-probe-test").apply { isDaemon = true }
        }
        val startedAt = System.nanoTime()
        val future = executor.submit<ProbeOutcome> {
            ProcessAgentCliProbe(Duration.ofSeconds(1), 65_536).run(
                java,
                fixtureArguments("slow", parentPidFile.toString(), descendantPidFile.toString()),
            )
        }

        try {
            val parentPid = assertNotNull(
                awaitProcessId(parentPidFile),
                "Fixture parent did not become ready by publishing its PID",
            )
            assertNotNull(
                awaitProcessId(descendantPidFile),
                "Fixture descendant did not become ready by publishing its PID",
            )
            val outcome = try {
                future.get(5, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                null
            }
            val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
            assertNotNull(outcome, "Timed-out probe cleanup retained inherited output after ${elapsedMillis}ms")
            assertIs<ProbeOutcome.TimedOut>(outcome)
            assertFalse(isProcessAlive(parentPid), "Timed-out fixture parent $parentPid is still alive")
            assertTrue(elapsedMillis < 5_000, "Timed-out probe cleanup took ${elapsedMillis}ms")
        } finally {
            destroyFixtureProcess(descendantPidFile)
            destroyFixtureProcess(parentPidFile)
            future.cancel(true)
            executor.shutdownNow()
            executor.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `returns within one deadline when a successful parent leaves stdout to a descendant`() {
        val descendantPidFile = Files.createTempFile("agent-cli-output-descendant-", ".pid")
        val startedAt = System.nanoTime()
        val outcome = ProcessAgentCliProbe(Duration.ofSeconds(1), 65_536)
            .run(java, fixtureArguments("success-with-output-descendant", descendantPidFile.toString()))
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000

        try {
            assertNotNull(awaitProcessId(descendantPidFile), "Fixture descendant did not become ready")
            // A ready descendant does not guarantee that the parent's pipe stays open on every JDK.
            // If the reader reaches EOF, completion is valid; a retained pipe must time out.
            assertTrue(
                outcome == ProbeOutcome.TimedOut || (outcome is ProbeOutcome.Completed && outcome.exitCode == 0),
                "Unexpected probe outcome: $outcome",
            )
            assertTrue(elapsedMillis < 5_000, "Probe exceeded its bounded deadline: ${elapsedMillis}ms")
        } finally {
            destroyFixtureProcess(descendantPidFile)
        }
    }

    private fun fixtureArguments(mode: String, vararg extraArguments: String): List<String> = listOf(
        "-cp",
        System.getProperty("java.class.path"),
        ProbeFixtureMain::class.qualifiedName!!,
        mode,
    ) + extraArguments

    private fun awaitProcessId(path: Path): Long? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (System.nanoTime() < deadline) {
            readProcessId(path)?.let { return it }
            Thread.sleep(10)
        }
        return readProcessId(path)
    }

    private fun readProcessId(path: Path): Long? = runCatching {
        Files.readString(path).trim().takeIf(String::isNotEmpty)?.toLong()
    }.getOrNull()

    private fun isProcessAlive(pid: Long): Boolean = ProcessHandle.of(pid)
        .map(ProcessHandle::isAlive)
        .orElse(false)

    private fun destroyFixtureProcess(pidFile: Path) {
        val pid = awaitProcessId(pidFile) ?: return
        ProcessHandle.of(pid).ifPresent { handle ->
            if (handle.isAlive) handle.destroyForcibly()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (handle.isAlive && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            check(!handle.isAlive) { "Fixture process $pid survived test cleanup" }
        }
    }
}

private fun fixtureProvider(
    id: String,
    executableNames: List<String>,
    versionArguments: List<String>,
): AgentProjectIntegrationProvider = object : AgentProjectIntegrationProvider {
    override val id = AgentId(id)
    override val detection = AgentCliDetectionSpec(executableNames, versionArguments)
    override fun render(contract: AgentSkillContract): List<GeneratedAgentFile> = emptyList()
}

private class FakeProbe(private val outcome: ProbeOutcome) : AgentCliProbe {
    override fun run(executable: Path, arguments: List<String>): ProbeOutcome = outcome

    companion object {
        fun success(output: String) = FakeProbe(
            ProbeOutcome.Completed(0, output.encodeToByteArray(), truncated = false),
        )
    }
}

private fun executableDirectory(prefix: String, executableName: String): Path {
    val directory = Files.createTempDirectory("agent-cli-$prefix-")
    val executable = Files.writeString(directory.resolve(executableName), "fixture")
    check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
    return directory
}

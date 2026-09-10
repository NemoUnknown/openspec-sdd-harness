package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.core.id.AgentId
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import kotlin.math.min

public enum class AgentCliDetectionStatus { AVAILABLE, MISSING, VERSION_FAILED }

public data class AgentCliDetection(
    val providerId: AgentId,
    val status: AgentCliDetectionStatus,
    val executable: Path? = null,
    val version: String? = null,
    val capturedBytes: Int = 0,
)

internal fun interface AgentCliProbe {
    fun run(executable: Path, arguments: List<String>): ProbeOutcome
}

internal sealed interface ProbeOutcome {
    data class Completed(val exitCode: Int, val output: ByteArray, val truncated: Boolean) : ProbeOutcome
    data object TimedOut : ProbeOutcome
    data class StartFailed(val category: String) : ProbeOutcome
}

public class AgentCliDetector internal constructor(
    private val path: String,
    private val probe: AgentCliProbe,
) {
    private companion object {
        val VERSION_TOKEN = Regex("""^v?((?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){1,3}(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?)$""")
        val VERSION_PREFIX = Regex("""^[A-Za-z][A-Za-z0-9-]*$""")
        const val MAX_VERSION_LENGTH = 64
    }

    public constructor() : this(
        System.getenv("PATH").orEmpty(),
        ProcessAgentCliProbe(timeout = Duration.ofSeconds(5), maxBytes = 65_536),
    )

    public fun detect(provider: AgentProjectIntegrationProvider): AgentCliDetection {
        val executable = locateOnPath(provider.detection.executableNames)
            ?: return AgentCliDetection(provider.id, AgentCliDetectionStatus.MISSING)

        return when (val outcome = probe.run(executable, provider.detection.versionArguments)) {
            is ProbeOutcome.Completed -> AgentCliDetection(
                providerId = provider.id,
                status = if (outcome.exitCode == 0) {
                    AgentCliDetectionStatus.AVAILABLE
                } else {
                    AgentCliDetectionStatus.VERSION_FAILED
                },
                executable = executable,
                version = if (outcome.exitCode == 0) extractVersion(outcome.output) else null,
                capturedBytes = outcome.output.size,
            )
            ProbeOutcome.TimedOut,
            is ProbeOutcome.StartFailed,
            -> AgentCliDetection(
                providerId = provider.id,
                status = AgentCliDetectionStatus.VERSION_FAILED,
                executable = executable,
            )
        }
    }

    internal fun locateOnPath(executableNames: List<String>): Path? =
        locateExecutable(executableNames, path)

    private fun extractVersion(output: ByteArray): String? {
        val tokens = output.decodeToString().lineSequence().firstOrNull()
            ?.trim()
            ?.split(Regex("""\s+"""))
            ?: return null
        val candidate = when (tokens.size) {
            1 -> tokens.single()
            2 -> tokens[1].takeIf { VERSION_PREFIX.matches(tokens[0]) } ?: return null
            else -> return null
        }
        return VERSION_TOKEN.matchEntire(candidate)
            ?.groupValues?.get(1)
            ?.takeIf { it.length <= MAX_VERSION_LENGTH }
    }
}

internal fun locateExecutable(
    executableNames: List<String>,
    path: String = System.getenv("PATH").orEmpty(),
): Path? {
    for (executableName in executableNames) {
        for (directory in path.split(File.pathSeparator)) {
            val candidate = runCatching {
                Path.of(directory).resolve(executableName).normalize()
            }.getOrNull() ?: continue
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                runCatching { candidate.toRealPath() }.getOrNull()?.let { return it }
            }
        }
    }
    return null
}

internal class ProcessAgentCliProbe(
    private val timeout: Duration,
    private val maxBytes: Int,
) : AgentCliProbe {
    init {
        require(!timeout.isNegative) { "timeout must not be negative" }
        require(maxBytes >= 0) { "maxBytes must not be negative" }
    }

    override fun run(executable: Path, arguments: List<String>): ProbeOutcome {
        val process = try {
            ProcessBuilder(listOf(executable.toString()) + arguments)
                .redirectErrorStream(true)
                .start()
        } catch (exception: IOException) {
            return ProbeOutcome.StartFailed(exception::class.simpleName ?: "IOException")
        } catch (exception: SecurityException) {
            return ProbeOutcome.StartFailed(exception::class.simpleName ?: "SecurityException")
        }

        runCatching { process.outputStream.close() }
        val reader = BoundedOutputReader(process.inputStream, maxBytes)
        val readerThread = thread(start = true, isDaemon = true, name = "agent-cli-probe-output") {
            runCatching { reader.readFully() }
        }

        val deadline = System.nanoTime() + timeout.toNanos()
        val completed = try {
            process.waitFor(timeout.toNanos(), TimeUnit.NANOSECONDS)
        } catch (_: InterruptedException) {
            terminate(process, readerThread)
            Thread.currentThread().interrupt()
            return ProbeOutcome.StartFailed("InterruptedException")
        }

        if (!completed) {
            terminate(process, readerThread)
            return ProbeOutcome.TimedOut
        }

        joinUntil(readerThread, deadline)
        if (readerThread.isAlive) {
            closeProcessStreams(process)
            joinUntil(readerThread, System.nanoTime() + READER_CLOSE_WAIT_NANOS)
            return ProbeOutcome.TimedOut
        }
        closeProcessStreams(process)
        return ProbeOutcome.Completed(process.exitValue(), reader.output(), reader.truncated)
    }

    private fun terminate(process: Process, readerThread: Thread) {
        val descendants = runCatching {
            process.descendants().use { stream -> stream.toList().asReversed() }
        }.getOrDefault(emptyList())
        descendants.forEach { descendant -> descendant.destroyForcibly() }
        process.destroyForcibly()
        val terminationDeadline = System.nanoTime() + CLEANUP_WAIT_NANOS
        var interrupted = waitForUntil(process, terminationDeadline)
        descendants.forEach { descendant ->
            interrupted = waitForUntil(descendant, terminationDeadline) || interrupted
        }
        interrupted = joinUntil(readerThread, terminationDeadline) || interrupted
        if (readerThread.isAlive) {
            runCatching { process.inputStream.close() }
            interrupted = joinUntil(readerThread, System.nanoTime() + READER_CLOSE_WAIT_NANOS) || interrupted
        }
        closeProcessStreams(process)
        if (interrupted) Thread.currentThread().interrupt()
    }

    private fun waitForUntil(process: Process, deadlineNanos: Long): Boolean {
        var interrupted = false
        while (process.isAlive) {
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0) break
            try {
                if (process.waitFor(remaining, TimeUnit.NANOSECONDS)) break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        return interrupted
    }

    private fun waitForUntil(process: ProcessHandle, deadlineNanos: Long): Boolean {
        var interrupted = false
        while (process.isAlive) {
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0) break
            try {
                process.onExit().get(remaining, TimeUnit.NANOSECONDS)
                break
            } catch (_: InterruptedException) {
                interrupted = true
            } catch (_: TimeoutException) {
                break
            } catch (_: ExecutionException) {
                break
            }
        }
        return interrupted
    }

    private fun joinUninterruptibly(readerThread: Thread) {
        var interrupted = false
        while (readerThread.isAlive) {
            try {
                readerThread.join()
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    private fun joinUntil(readerThread: Thread, deadlineNanos: Long): Boolean {
        var interrupted = false
        while (readerThread.isAlive) {
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0) break
            try {
                readerThread.join(
                    TimeUnit.NANOSECONDS.toMillis(remaining),
                    (remaining % TimeUnit.MILLISECONDS.toNanos(1)).toInt(),
                )
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        return interrupted
    }

    private fun closeProcessStreams(process: Process) {
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        runCatching { process.outputStream.close() }
    }

    private companion object {
        val CLEANUP_WAIT_NANOS: Long = TimeUnit.SECONDS.toNanos(2)
        val READER_CLOSE_WAIT_NANOS: Long = TimeUnit.SECONDS.toNanos(1)
    }
}

private class BoundedOutputReader(
    private val input: java.io.InputStream,
    private val maxBytes: Int,
) {
    private val captured = ByteArrayOutputStream(min(maxBytes, 8_192))
    var truncated: Boolean = false
        private set

    fun readFully() {
        input.use {
            val buffer = ByteArray(8_192)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                val retained = min(count, maxBytes - captured.size())
                if (retained > 0) captured.write(buffer, 0, retained)
                if (retained < count) truncated = true
            }
        }
    }

    fun output(): ByteArray = captured.toByteArray()
}

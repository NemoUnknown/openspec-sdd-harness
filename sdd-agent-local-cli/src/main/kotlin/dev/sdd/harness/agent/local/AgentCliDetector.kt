package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.core.id.AgentId
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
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
    public constructor() : this(
        System.getenv("PATH").orEmpty(),
        ProcessAgentCliProbe(timeout = Duration.ofSeconds(5), maxBytes = 65_536),
    )

    public fun detect(provider: AgentProjectIntegrationProvider): AgentCliDetection {
        val executable = locateExecutable(provider.detection.executableNames, path)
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
                version = outcome.output.decodeToString().trim().takeIf { outcome.exitCode == 0 },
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
}

internal fun locateExecutable(
    executableNames: List<String>,
    path: String = System.getenv("PATH").orEmpty(),
): Path? {
    for (directory in path.split(File.pathSeparator)) {
        for (executableName in executableNames) {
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
            reader.readFully()
        }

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

        joinUninterruptibly(readerThread)
        closeProcessStreams(process)
        return ProbeOutcome.Completed(process.exitValue(), reader.output(), reader.truncated)
    }

    private fun terminate(process: Process, readerThread: Thread) {
        process.destroyForcibly()
        waitForUninterruptibly(process)
        joinUninterruptibly(readerThread)
        closeProcessStreams(process)
    }

    private fun waitForUninterruptibly(process: Process) {
        var interrupted = false
        while (true) {
            try {
                process.waitFor()
                break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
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

    private fun closeProcessStreams(process: Process) {
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        runCatching { process.outputStream.close() }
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

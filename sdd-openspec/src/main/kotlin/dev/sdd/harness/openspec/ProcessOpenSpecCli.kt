package dev.sdd.harness.openspec

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.min

internal fun interface OpenSpecProcessRunner {
    fun run(root: Path, arguments: List<String>, deadlineNanos: Long): SddResult<OpenSpecProcessOutput>
}

internal data class OpenSpecProcessOutput(
    val exitCode: Int,
    val stdout: ByteArray,
    val stderr: ByteArray,
)

public class ProcessOpenSpecCli internal constructor(
    private val runner: OpenSpecProcessRunner,
) : OpenSpecCli {
    public constructor() : this(BoundedOpenSpecRunner())

    override fun capabilities(root: Path): SddResult<OpenSpecCapabilities> {
        val normalizedRoot = root.toAbsolutePath().normalize()
        val deadline = System.nanoTime() + COMMAND_TIMEOUT_NANOS
        when (val schemas = execute(normalizedRoot, listOf("schemas", "--json"), deadline)) {
            is SddResult.Failure -> return schemas
            is SddResult.Success -> if (decode { OpenSpecCliJson.schemas(schemas.value) } is SddResult.Failure) {
                return incompatible()
            }
        }
        val probes = listOf(
            listOf("new", "change", "--help") to setOf("--schema", "--json"),
            listOf("status", "--help") to setOf("--change", "--json"),
            listOf("instructions", "--help") to setOf("--change", "--json"),
            listOf("validate", "--help") to setOf("--type", "--strict", "--json"),
        )
        for ((arguments, requiredFlags) in probes) {
            val help = when (val result = execute(normalizedRoot, arguments, deadline)) {
                is SddResult.Success -> result.value
                is SddResult.Failure -> return if (result.failure.code == FailureCode.OPENSPEC_CLI_NOT_FOUND) {
                    result
                } else {
                    incompatible()
                }
            }
            if (requiredFlags.any { flag -> !containsFlag(help, flag) }) return incompatible()
        }
        return SddResult.Success(
            OpenSpecCapabilities(linkedSetOf("schemas", "new change", "status", "instructions", "validate")),
        )
    }

    override fun schemas(root: Path): SddResult<List<OpenSpecSchema>> = withDocument(
        root,
        listOf("schemas", "--json"),
        OpenSpecCliJson::schemas,
    )

    override fun createChange(
        root: Path,
        changeId: ChangeId,
        schema: String,
    ): SddResult<CreatedOpenSpecChange> {
        invalidIdentifier(changeId.value)?.let { return it }
        invalidIdentifier(schema)?.let { return it }
        return withDocument(
            root,
            listOf("new", "change", changeId.value, "--schema", schema, "--json"),
        ) { document -> OpenSpecCliJson.created(document, root, changeId, schema) }
    }

    override fun status(root: Path, changeId: ChangeId): SddResult<OpenSpecChangeStatus> {
        invalidIdentifier(changeId.value)?.let { return it }
        return withDocument(root, listOf("status", "--change", changeId.value, "--json")) { document ->
            OpenSpecCliJson.status(document, changeId)
        }
    }

    override fun instructions(
        root: Path,
        changeId: ChangeId,
        artifactId: AuthoringArtifactId,
    ): SddResult<OpenSpecInstructions> {
        invalidIdentifier(changeId.value)?.let { return it }
        invalidIdentifier(artifactId.value)?.let { return it }
        return withDocument(
            root,
            listOf("instructions", artifactId.value, "--change", changeId.value, "--json"),
        ) { document -> OpenSpecCliJson.instructions(document, root, changeId, artifactId) }
    }

    override fun validate(root: Path, changeId: ChangeId): SddResult<OpenSpecValidation> {
        invalidIdentifier(changeId.value)?.let { return it }
        val output = when (val result = executeOutput(
            root.toAbsolutePath().normalize(),
            listOf("validate", changeId.value, "--type", "change", "--strict", "--json"),
            System.nanoTime() + COMMAND_TIMEOUT_NANOS,
        )) {
            is SddResult.Failure -> return result
            is SddResult.Success -> result.value
        }
        if (output.first !in 0..1) return failure(FailureCode.OPENSPEC_COMMAND_FAILED, "OpenSpec command failed")
        val validation = when (val result = decode { OpenSpecCliJson.validation(output.second, changeId) }) {
            is SddResult.Failure -> return if (output.first == 1) {
                failure(FailureCode.OPENSPEC_COMMAND_FAILED, "OpenSpec command failed")
            } else result
            is SddResult.Success -> result.value
        }
        if (output.first == 1 && validation.valid) return outputInvalid()
        return SddResult.Success(validation)
    }

    override fun applyInstructions(root: Path, changeId: ChangeId): SddResult<OpenSpecApplyInstructions> {
        invalidIdentifier(changeId.value)?.let { return it }
        return withDocument(
            root,
            listOf("instructions", "apply", "--change", changeId.value, "--json"),
        ) { document -> OpenSpecCliJson.applyInstructions(document, root, changeId) }
    }

    private fun <T> withDocument(
        root: Path,
        arguments: List<String>,
        decoder: (String) -> T,
    ): SddResult<T> {
        val document = when (
            val result = execute(
                root.toAbsolutePath().normalize(),
                arguments,
                System.nanoTime() + COMMAND_TIMEOUT_NANOS,
            )
        ) {
            is SddResult.Success -> result.value
            is SddResult.Failure -> return result
        }
        return decode { decoder(document) }
    }

    private fun execute(
        root: Path,
        arguments: List<String>,
        deadlineNanos: Long,
    ): SddResult<String> = when (val result = executeOutput(root, arguments, deadlineNanos)) {
        is SddResult.Failure -> result
        is SddResult.Success -> {
            if (result.value.first != 0) {
                failure(FailureCode.OPENSPEC_COMMAND_FAILED, "OpenSpec command failed")
            } else {
                SddResult.Success(result.value.second)
            }
        }
    }

    private fun executeOutput(
        root: Path,
        arguments: List<String>,
        deadlineNanos: Long,
    ): SddResult<Pair<Int, String>> = when (val result = runner.run(root, arguments, deadlineNanos)) {
        is SddResult.Failure -> result
        is SddResult.Success -> {
            val stdout = decodeUtf8(result.value.stdout) ?: return outputInvalid()
            if (decodeUtf8(result.value.stderr) == null) return outputInvalid()
            SddResult.Success(result.value.exitCode to stdout)
        }
    }

    private fun <T> decode(block: () -> T): SddResult<T> = try {
        SddResult.Success(block())
    } catch (_: Exception) {
        outputInvalid()
    }

    private fun invalidIdentifier(value: String): SddResult.Failure? =
        if (RuntimeIdentifierPolicy.isValid(value)) null else failure(
            FailureCode.INVALID_IDENTIFIER,
            "OpenSpec identifier is invalid",
        )

    private fun decodeUtf8(bytes: ByteArray): String? = runCatching {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun containsFlag(help: String, flag: String): Boolean =
        Regex("(?<![A-Za-z0-9_-])${Regex.escape(flag)}(?![A-Za-z0-9_-])").containsMatchIn(help)

    private fun incompatible(): SddResult.Failure = failure(
        FailureCode.OPENSPEC_CLI_INCOMPATIBLE,
        "OpenSpec CLI is incompatible",
    )

    private fun outputInvalid(): SddResult.Failure = failure(
        FailureCode.OPENSPEC_OUTPUT_INVALID,
        "OpenSpec returned invalid output",
    )

    private companion object {
        val COMMAND_TIMEOUT_NANOS: Long = TimeUnit.SECONDS.toNanos(10)
    }
}

internal class BoundedOpenSpecRunner(
    private val path: String = System.getenv("PATH").orEmpty(),
    private val launch: ((Path, Path, List<String>) -> Process)? = null,
) : OpenSpecProcessRunner {
    override fun run(
        root: Path,
        arguments: List<String>,
        deadlineNanos: Long,
    ): SddResult<OpenSpecProcessOutput> {
        val executable = if (launch == null) locateExecutable() else Path.of("openspec")
        if (executable == null) {
            return failure(FailureCode.OPENSPEC_CLI_NOT_FOUND, "OpenSpec CLI was not found")
        }
        val process = try {
            launch?.invoke(executable, root, arguments)
                ?: ProcessBuilder(listOf(executable.toString()) + arguments)
                    .directory(root.toFile())
                    .start()
        } catch (_: IOException) {
            return failure(FailureCode.OPENSPEC_CLI_NOT_FOUND, "OpenSpec CLI was not found")
        } catch (_: SecurityException) {
            return failure(FailureCode.OPENSPEC_CLI_NOT_FOUND, "OpenSpec CLI was not found")
        }
        runCatching { process.outputStream.close() }

        val stdout = BoundedStream(process.inputStream)
        val stderr = BoundedStream(process.errorStream)
        val stdoutThread = thread(isDaemon = true, name = "openspec-stdout") { stdout.drain() }
        val stderrThread = thread(isDaemon = true, name = "openspec-stderr") { stderr.drain() }
        val knownDescendants = linkedMapOf<Long, ProcessHandle>()

        while (process.isAlive) {
            collectDescendants(process, knownDescendants)
            if (stdout.tooLarge || stderr.tooLarge) {
                terminate(process, knownDescendants.values, stdoutThread, stderrThread)
                return failure(FailureCode.OPENSPEC_OUTPUT_TOO_LARGE, "OpenSpec output exceeded its limit")
            }
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0L) {
                terminate(process, knownDescendants.values, stdoutThread, stderrThread)
                return failure(FailureCode.OPENSPEC_COMMAND_TIMEOUT, "OpenSpec command timed out")
            }
            try {
                process.waitFor(min(remaining, POLL_NANOS), TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                terminate(process, knownDescendants.values, stdoutThread, stderrThread)
                Thread.currentThread().interrupt()
                return failure(FailureCode.OPENSPEC_COMMAND_FAILED, "OpenSpec command was interrupted")
            }
        }

        while (stdoutThread.isAlive || stderrThread.isAlive) {
            collectDescendants(process, knownDescendants)
            if (stdout.tooLarge || stderr.tooLarge) {
                terminate(process, knownDescendants.values, stdoutThread, stderrThread)
                return failure(FailureCode.OPENSPEC_OUTPUT_TOO_LARGE, "OpenSpec output exceeded its limit")
            }
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0L) {
                terminate(process, knownDescendants.values, stdoutThread, stderrThread)
                return failure(FailureCode.OPENSPEC_COMMAND_TIMEOUT, "OpenSpec command timed out")
            }
            joinFor(stdoutThread, min(remaining, POLL_NANOS))
            joinFor(stderrThread, min(remaining, POLL_NANOS))
        }
        closeStreams(process)
        if (stdout.tooLarge || stderr.tooLarge) {
            return failure(FailureCode.OPENSPEC_OUTPUT_TOO_LARGE, "OpenSpec output exceeded its limit")
        }
        if (stdout.failed || stderr.failed) {
            return failure(FailureCode.OPENSPEC_COMMAND_FAILED, "OpenSpec output could not be read")
        }
        return SddResult.Success(OpenSpecProcessOutput(process.exitValue(), stdout.bytes(), stderr.bytes()))
    }

    private fun locateExecutable(): Path? {
        for (directory in path.split(File.pathSeparator).filter(String::isNotBlank)) {
            val candidate = runCatching { Path.of(directory).resolve("openspec").normalize() }.getOrNull()
                ?: continue
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return runCatching { candidate.toRealPath() }.getOrNull()
            }
        }
        return null
    }

    private fun collectDescendants(
        process: Process,
        descendants: MutableMap<Long, ProcessHandle>,
    ) {
        runCatching {
            process.descendants().use { stream ->
                stream.forEach { handle -> descendants[handle.pid()] = handle }
            }
        }
    }

    private fun terminate(
        process: Process,
        descendants: Collection<ProcessHandle>,
        vararg readers: Thread,
    ) {
        val allDescendants = descendants.toMutableList()
        runCatching { process.descendants().use { it.forEach(allDescendants::add) } }
        allDescendants.distinctBy(ProcessHandle::pid).asReversed().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        val cleanupDeadline = System.nanoTime() + CLEANUP_NANOS
        while (process.isAlive && System.nanoTime() < cleanupDeadline) {
            runCatching { process.waitFor(POLL_NANOS, TimeUnit.NANOSECONDS) }
        }
        closeStreams(process)
        readers.forEach { reader -> joinFor(reader, (cleanupDeadline - System.nanoTime()).coerceAtLeast(0L)) }
    }

    private fun joinFor(thread: Thread, nanos: Long) {
        if (!thread.isAlive || nanos <= 0L) return
        try {
            thread.join(
                TimeUnit.NANOSECONDS.toMillis(nanos),
                (nanos % TimeUnit.MILLISECONDS.toNanos(1)).toInt(),
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun closeStreams(process: Process) {
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        runCatching { process.outputStream.close() }
    }

    private companion object {
        const val MAX_BYTES = 1_048_576
        val POLL_NANOS: Long = TimeUnit.MILLISECONDS.toNanos(20)
        val CLEANUP_NANOS: Long = TimeUnit.SECONDS.toNanos(1)
    }

    private class BoundedStream(private val input: java.io.InputStream) {
        private val output = ByteArrayOutputStream()
        @Volatile var tooLarge: Boolean = false
            private set
        @Volatile var failed: Boolean = false
            private set

        fun drain() {
            val buffer = ByteArray(8192)
            try {
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val available = (MAX_BYTES - output.size()).coerceAtLeast(0)
                    if (available > 0) output.write(buffer, 0, min(count, available))
                    if (count > available) tooLarge = true
                }
            } catch (_: IOException) {
                if (!tooLarge) failed = true
            }
        }

        @Synchronized fun bytes(): ByteArray = output.toByteArray()
    }
}

private fun failure(code: FailureCode, message: String): SddResult.Failure =
    SddResult.Failure(SddFailure(code, message))

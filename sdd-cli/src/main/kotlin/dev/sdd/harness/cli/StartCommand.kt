package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.StartRequest
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.io.InputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class StartCommand internal constructor(private val workflow: StartWorkflow) {
    internal fun run(
        root: Path,
        arguments: List<String>,
        format: CliOutputFormat,
        stdin: InputStream,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        val usage = "Usage: sdd start <change-id> (--goal-file <path>|--goal-stdin) [--schema <name>]"
        fun invalid(): Int = when (format) {
            CliOutputFormat.JSON -> JsonCliOutput.usage("start", usage, out)
            CliOutputFormat.HUMAN -> { err.println(usage); 2 }
        }
        if (arguments.size < 3 || arguments[0] != "start" || !RuntimeIdentifierPolicy.isValid(arguments[1])) return invalid()
        var source: String? = null
        var goalPath: Path? = null
        var schema = "spec-driven"
        var schemaSpecified = false
        var index = 2
        while (index < arguments.size) {
            when (arguments[index]) {
                "--goal-file" -> {
                    if (source != null || index + 1 >= arguments.size) return invalid()
                    source = "file"
                    goalPath = runCatching { Path.of(arguments[++index]) }.getOrNull() ?: return invalid()
                }
                "--goal-stdin" -> {
                    if (source != null) return invalid()
                    source = "stdin"
                }
                "--schema" -> {
                    if (schemaSpecified || index + 1 >= arguments.size) return invalid()
                    schemaSpecified = true
                    schema = arguments[++index]
                    if (!RuntimeIdentifierPolicy.isValid(schema)) return invalid()
                }
                else -> return invalid()
            }
            index++
        }
        if (source == null) return invalid()
        val bytes = try {
            if (source == "stdin") stdin.readNBytes(MAX_GOAL_BYTES + 1)
            else {
                val path = goalPath!!.let { if (it.isAbsolute) it else root.resolve(it) }.normalize()
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_GOAL_BYTES) return invalid()
                Files.newInputStream(path).use { it.readNBytes(MAX_GOAL_BYTES + 1) }
            }
        } catch (_: Exception) { return invalid() }
        if (bytes.isEmpty() || bytes.size > MAX_GOAL_BYTES || bytes.all { it.toInt().toChar().isWhitespace() }) return invalid()
        val result = workflow.start(root, StartRequest(ChangeId(arguments[1]), schema, bytes))
        return when (result) {
            is dev.sdd.harness.core.error.SddResult.Failure -> renderFailure("start", result, format, out, err)
            is dev.sdd.harness.core.error.SddResult.Success -> when (format) {
                CliOutputFormat.HUMAN -> {
                    out.println("Change ${result.value.changeId.value} ${if (result.value.recovered) "recovered" else "started"}")
                    0
                }
                CliOutputFormat.JSON -> JsonCliOutput.success("start", buildJsonObject {
                    put("type", "STARTED")
                    put("changeId", result.value.changeId.value)
                    put("schemaName", result.value.schemaName)
                    put("recovered", result.value.recovered)
                }, out)
            }
        }
    }

    private companion object { const val MAX_GOAL_BYTES = 1024 * 1024 }
}

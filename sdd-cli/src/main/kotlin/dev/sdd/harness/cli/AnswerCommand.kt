package dev.sdd.harness.cli

import dev.sdd.harness.cli.application.AnswerWorkflow
import dev.sdd.harness.core.error.*
import dev.sdd.harness.core.id.*
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public class AnswerCommand internal constructor(private val workflow: AnswerWorkflow) {
    internal fun run(root: Path, change: String, file: Path, format: CliOutputFormat, out: PrintStream, err: PrintStream): Int {
        if (!RuntimeIdentifierPolicy.isValid(change)) return renderFailure("answer",
            SddResult.Failure(SddFailure(FailureCode.INVALID_IDENTIFIER, "Invalid change ID")), format, out, err)
        val path = if (file.isAbsolute) file.normalize() else root.resolve(file).normalize()
        val bytes = try {
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > 65_536) throw IllegalArgumentException()
            Files.newInputStream(path).use { it.readNBytes(65_537) }.also { require(it.size <= 65_536) }
        } catch (_: Exception) {
            return renderFailure("answer", SddResult.Failure(SddFailure(FailureCode.ROLE_OUTPUT_INVALID,
                "Answer file must be regular and at most 65536 bytes")), format, out, err)
        }
        return when (val result = workflow.answer(root, ChangeId(change), bytes)) {
            is SddResult.Failure -> renderFailure("answer", result, format, out, err)
            is SddResult.Success -> if (format == CliOutputFormat.JSON) JsonCliOutput.success("answer", buildJsonObject {
                put("type", "ANSWERS_RECORDED")
                put("changeId", change)
                put("roundId", result.value.id.value)
                put("roundHash", result.value.roundHash.value)
            }, out) else { out.println("Recorded answers for ${result.value.id.value}"); 0 }
        }
    }
}

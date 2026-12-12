package dev.sdd.harness.cli

import java.io.PrintStream
import java.io.InputStream
import java.nio.file.Path

public class SddCli(
    private val nextCommand: NextCommand,
    private val submitCommand: SubmitCommand,
    private val statusCommand: StatusCommand,
    private val initCommand: InitCommand,
    private val doctorCommand: DoctorCommand,
    private val startCommand: StartCommand,
    private val approveCommand: ApproveCommand,
    private val rejectCommand: RejectCommand,
    private val answerCommand: AnswerCommand,
    private val deliveryCommand: DeliveryCommand,
) {
    public fun run(arguments: List<String>, workingDirectory: Path, out: PrintStream, err: PrintStream, stdin: InputStream = System.`in`): Int {
        val (format, commandArguments) = if (arguments.take(2) == listOf("--format", "json")) {
            CliOutputFormat.JSON to arguments.drop(2)
        } else {
            CliOutputFormat.HUMAN to arguments
        }

        return route(commandArguments, format, workingDirectory, stdin, out, err)
    }

    private fun route(
        arguments: List<String>,
        format: CliOutputFormat,
        workingDirectory: Path,
        stdin: InputStream,
        out: PrintStream,
        err: PrintStream,
    ): Int =
        when {
            arguments.firstOrNull() == "start" -> startCommand.run(workingDirectory, arguments, format, stdin, out, err)
            arguments.firstOrNull() == "delivery" -> deliveryCommand.run(workingDirectory, arguments, format, out, err)
            arguments.size == 3 && arguments[0] == "approve" -> approveCommand.run(workingDirectory, arguments[1], arguments[2], format, out, err)
            arguments.size == 5 && arguments[0] == "reject" && arguments[3] == "--feedback-file" ->
                rejectCommand.run(workingDirectory, arguments[1], arguments[2], Path.of(arguments[4]), format, out, err)
            arguments.size == 4 && arguments[0] == "answer" && arguments[2] == "--file" ->
                runCatching { Path.of(arguments[3]) }.fold(
                    onSuccess = { answerCommand.run(workingDirectory, arguments[1], it, format, out, err) },
                    onFailure = { usage(format, "answer", "Usage: sdd answer <change-id> --file <answers-file>", out, err) },
                )
            arguments.firstOrNull() == "approve" -> usage(format, "approve", "Usage: sdd approve <change-id> <checkpoint>", out, err)
            arguments.firstOrNull() == "reject" -> usage(format, "reject", "Usage: sdd reject <change-id> <checkpoint> --feedback-file <path>", out, err)
            arguments.firstOrNull() == "answer" -> usage(format, "answer", "Usage: sdd answer <change-id> --file <answers-file>", out, err)
            format == CliOutputFormat.JSON && arguments.firstOrNull() == "init" -> {
                usage(format, "init", "Usage: sdd init is not available with --format json", out, err)
            }
            arguments.size == 2 && arguments[0] == "next" -> nextCommand.run(workingDirectory, arguments[1], format, out, err)
            arguments.size == 3 && arguments[0] == "submit" -> submitCommand.run(workingDirectory, arguments[1], Path.of(arguments[2]), format, out, err)
            arguments.size == 2 && arguments[0] == "status" -> statusCommand.run(workingDirectory, arguments[1], format, out, err)
            arguments == listOf("init") -> initCommand.run(workingDirectory, InitMode.INIT, out, err)
            arguments == listOf("init", "--check") -> initCommand.run(workingDirectory, InitMode.CHECK, out, err)
            arguments == listOf("init", "--force") -> initCommand.run(workingDirectory, InitMode.FORCE, out, err)
            arguments == listOf("doctor") -> doctorCommand.run(workingDirectory, format, out, err)
            arguments.firstOrNull() == "init" -> {
                usage(format, "init", "Usage: sdd init [--check|--force]", out, err)
            }
            arguments.firstOrNull() == "doctor" -> {
                usage(format, "doctor", "Usage: sdd doctor", out, err)
            }
            arguments.firstOrNull() == "next" -> {
                legacyUsage(format, "next", "Usage: sdd next <change-id>", out, err)
            }
            arguments.firstOrNull() == "submit" -> {
                legacyUsage(format, "submit", "Usage: sdd submit <execution-id> <result-file>", out, err)
            }
            arguments.firstOrNull() == "status" -> {
                legacyUsage(format, "status", "Usage: sdd status <change-id>", out, err)
            }
            else -> {
                usage(
                    format,
                    arguments.firstOrNull() ?: "sdd",
                    "Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>",
                    out,
                    err,
                )
            }
        }

    private fun usage(
        format: CliOutputFormat,
        command: String,
        message: String,
        out: PrintStream,
        err: PrintStream,
    ): Int = when (format) {
        CliOutputFormat.HUMAN -> {
            err.println(message)
            2
        }
        CliOutputFormat.JSON -> JsonCliOutput.usage(command, message, out)
    }

    private fun legacyUsage(
        format: CliOutputFormat,
        command: String,
        jsonMessage: String,
        out: PrintStream,
        err: PrintStream,
    ): Int = when (format) {
        CliOutputFormat.HUMAN -> {
            err.println("Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>")
            2
        }
        CliOutputFormat.JSON -> JsonCliOutput.usage(command, jsonMessage, out)
    }
}

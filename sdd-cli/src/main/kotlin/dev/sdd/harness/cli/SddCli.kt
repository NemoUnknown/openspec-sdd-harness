package dev.sdd.harness.cli

import java.io.PrintStream
import java.nio.file.Path

public class SddCli(
    private val nextCommand: NextCommand,
    private val submitCommand: SubmitCommand,
    private val statusCommand: StatusCommand,
    private val initCommand: InitCommand,
    private val doctorCommand: DoctorCommand,
) {
    public fun run(arguments: List<String>, workingDirectory: Path, out: PrintStream, err: PrintStream): Int =
        when {
            arguments.size == 2 && arguments[0] == "next" -> nextCommand.run(workingDirectory, arguments[1], out, err)
            arguments.size == 3 && arguments[0] == "submit" -> submitCommand.run(workingDirectory, arguments[1], Path.of(arguments[2]), out, err)
            arguments.size == 2 && arguments[0] == "status" -> statusCommand.run(workingDirectory, arguments[1], out, err)
            arguments == listOf("init") -> initCommand.run(workingDirectory, InitMode.INIT, out, err)
            arguments == listOf("init", "--check") -> initCommand.run(workingDirectory, InitMode.CHECK, out, err)
            arguments == listOf("init", "--force") -> initCommand.run(workingDirectory, InitMode.FORCE, out, err)
            arguments == listOf("doctor") -> doctorCommand.run(workingDirectory, out, err)
            arguments.firstOrNull() == "init" -> {
                err.println("Usage: sdd init [--check|--force]")
                2
            }
            arguments.firstOrNull() == "doctor" -> {
                err.println("Usage: sdd doctor")
                2
            }
            else -> {
                err.println("Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>")
                2
            }
        }
}

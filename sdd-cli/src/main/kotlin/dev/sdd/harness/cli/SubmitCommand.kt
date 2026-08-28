package dev.sdd.harness.cli

import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import java.io.PrintStream
import java.nio.file.Path

public class SubmitCommand(private val submissions: GenericSubmissionService) {
    public fun run(root: Path, execution: String, resultFile: Path, out: PrintStream, err: PrintStream): Int =
        when (val result = submissions.submit(root, ExecutionId(execution), root.resolve(resultFile).normalize())) {
            is SddResult.Failure -> {
                err.println("${result.failure.code}: ${result.failure.message}")
                1
            }
            is SddResult.Success -> {
                out.println("Accepted ${result.value.executionId.value}: ${result.value.resultHash}")
                0
            }
        }
}


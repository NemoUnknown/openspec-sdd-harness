package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.nio.file.Path
import java.time.Clock
import java.util.UUID

public fun main(arguments: Array<String>) {
    val cli = SddCli(
        NextCommand(
            NextWorkflow(
                FileOpenSpecChangeSource(),
                ProcessGitRevisionSource(),
                GenericExecutionExporter(),
                GenericExecutionReader(),
                FileRuntimeStore(),
                ChangeLock(),
                ExecutionIdSource { ExecutionId("exec-${UUID.randomUUID()}") },
                Clock.systemUTC(),
            ),
        ),
        SubmitCommand(GenericSubmissionService()),
    )
    kotlin.system.exitProcess(cli.run(arguments.toList(), Path.of(".").toAbsolutePath().normalize(), System.out, System.err))
}

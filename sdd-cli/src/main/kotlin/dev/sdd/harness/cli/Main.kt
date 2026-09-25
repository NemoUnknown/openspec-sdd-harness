package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.agent.local.AgentIntegrationService
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.application.StatusQuery
import dev.sdd.harness.cli.application.AuthoringPlanResolver
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.StartReceiptStore
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.openspec.ProcessOpenSpecCli
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.nio.file.Path
import java.time.Clock
import java.util.UUID

public fun main(arguments: Array<String>) {
    val changeSource = FileOpenSpecChangeSource()
    val revisionSource = ProcessGitRevisionSource()
    val reader = GenericExecutionReader()
    val store = FileRuntimeStore()
    val changeLock = ChangeLock()
    val integration = AgentIntegrationService.builtIn()
    val cli = SddCli(
        NextCommand(
            NextWorkflow(
                changeSource,
                revisionSource,
                GenericExecutionExporter(),
                reader,
                store,
                changeLock,
                ExecutionIdSource { ExecutionId("exec-${UUID.randomUUID()}") },
                Clock.systemUTC(),
            ),
        ),
        SubmitCommand(
            SubmissionWorkflow(
                reader,
                GenericSubmissionService(),
                changeSource,
                revisionSource,
                store,
                changeLock,
            ),
        ),
        StatusCommand(StatusQuery(changeSource, store)),
        InitCommand(integration),
        DoctorCommand(integration),
        StartCommand(StartWorkflow(ProcessOpenSpecCli(), AuthoringPlanResolver(), FileAuthoringStore(), StartReceiptStore(), changeLock)),
    )
    kotlin.system.exitProcess(cli.run(arguments.toList(), Path.of(".").toAbsolutePath().normalize(), System.out, System.err))
}

package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.agent.local.AgentIntegrationService
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.application.AuthoringNextWorkflow
import dev.sdd.harness.cli.application.StatusQuery
import dev.sdd.harness.cli.application.AuthoringPlanResolver
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.application.AuthoringSubmissionWorkflow
import dev.sdd.harness.cli.application.DecisionWorkflow
import dev.sdd.harness.cli.application.AnswerWorkflow
import dev.sdd.harness.cli.application.DeliveryWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileDeliveryStore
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
    val openSpec = ProcessOpenSpecCli()
    val authoringStore = FileAuthoringStore()
    val exporter = GenericExecutionExporter()
    val ids = ExecutionIdSource { ExecutionId("exec-${UUID.randomUUID()}") }
    val clock = Clock.systemUTC()
    val cli = SddCli(
        NextCommand(
            NextWorkflow(
                changeSource,
                revisionSource,
                exporter,
                reader,
                store,
                changeLock,
                ids,
                clock,
                AuthoringNextWorkflow(openSpec, authoringStore, store, exporter, reader, ids, clock),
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
                AuthoringSubmissionWorkflow(openSpec, authoringStore, store, GenericSubmissionService(clock), changeSource, revisionSource),
            ),
        ),
        StatusCommand(StatusQuery(changeSource, store, authoringStore = authoringStore, openSpec = openSpec, revisionSource = revisionSource)),
        InitCommand(integration),
        DoctorCommand(integration, openSpec),
        StartCommand(StartWorkflow(openSpec, AuthoringPlanResolver(), authoringStore, StartReceiptStore(), changeLock)),
        ApproveCommand(DecisionWorkflow(openSpec, authoringStore, store, changeLock, clock, revisionSource, changeSource)),
        RejectCommand(DecisionWorkflow(openSpec, authoringStore, store, changeLock, clock, revisionSource, changeSource)),
        AnswerCommand(AnswerWorkflow(openSpec, authoringStore, changeSource, revisionSource, changeLock)),
        DeliveryCommand(DeliveryWorkflow(openSpec, authoringStore, store, changeSource, revisionSource, FileDeliveryStore(), changeLock)),
    )
    kotlin.system.exitProcess(cli.run(arguments.toList(), Path.of(".").toAbsolutePath().normalize(), System.out, System.err))
}

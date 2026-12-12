package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.agent.local.AgentIntegrationOperations
import dev.sdd.harness.agent.local.BuiltInAgentProviders
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.application.AuthoringNextWorkflow
import dev.sdd.harness.cli.application.StatusQuery
import dev.sdd.harness.cli.application.SubmissionWorkflow
import dev.sdd.harness.cli.application.AuthoringSubmissionWorkflow
import dev.sdd.harness.cli.application.DecisionWorkflow
import dev.sdd.harness.cli.application.AnswerWorkflow
import dev.sdd.harness.cli.application.AuthoringPlanResolver
import dev.sdd.harness.cli.application.StartWorkflow
import dev.sdd.harness.cli.application.DeliveryWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileDeliveryStore
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.cli.runtime.FileAuthoringStore
import dev.sdd.harness.cli.runtime.StartReceiptStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.openspec.OpenSpecCli
import dev.sdd.harness.testkit.FixtureProject
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.PrintStream
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertIs
import kotlin.test.assertNotNull

internal data class CliRun(
    val exitCode: Int,
    val output: String,
    val error: String,
)

internal class CliTestFixture private constructor(
    val project: FixtureProject,
    private val injectedExecutionId: ExecutionId?,
    detectedAgentVersionOutput: String,
    private val openSpec: OpenSpecCli = FakeOpenSpecCli(),
    private val withExistingChange: Boolean = true,
) {
    val root = project.root
    val changeId = ChangeId("sample-change")
    val proposal = root.resolve("openspec/changes/${changeId.value}/proposal.md")
    val store = FileRuntimeStore()

    private var nextExecutionNumber = 1
    private val changeSource = FileOpenSpecChangeSource()
    private val revisionSource = ProcessGitRevisionSource()
    private val reader = GenericExecutionReader()
    private val authoringStore = FileAuthoringStore()
    private val exporter = GenericExecutionExporter()
    private val changeLock = ChangeLock()
    private val clock = Clock.fixed(Instant.parse("2026-08-28T10:15:30Z"), ZoneOffset.UTC)
    private val ids = ExecutionIdSource {
        injectedExecutionId ?: ExecutionId("exec-${nextExecutionNumber++.toString().padStart(4, '0')}")
    }
    private val cli = SddCli(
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
                GenericSubmissionService(clock),
                changeSource,
                revisionSource,
                store,
                changeLock,
                AuthoringSubmissionWorkflow(openSpec, authoringStore, store, GenericSubmissionService(clock), changeSource, revisionSource),
            ),
        ),
        StatusCommand(StatusQuery(changeSource, store, authoringStore = authoringStore, openSpec = openSpec, revisionSource = revisionSource)),
        InitCommand(agentIntegrationOperations(detectedAgentVersionOutput)),
        DoctorCommand(agentIntegrationOperations(detectedAgentVersionOutput), openSpec),
        StartCommand(StartWorkflow(openSpec, AuthoringPlanResolver(), authoringStore, StartReceiptStore(), changeLock)),
        ApproveCommand(DecisionWorkflow(openSpec, authoringStore, store, changeLock, clock, revisionSource, changeSource)),
        RejectCommand(DecisionWorkflow(openSpec, authoringStore, store, changeLock, clock, revisionSource, changeSource)),
        AnswerCommand(AnswerWorkflow(openSpec, authoringStore, changeSource, revisionSource, changeLock)),
        DeliveryCommand(DeliveryWorkflow(openSpec, authoringStore, store, changeSource, revisionSource, FileDeliveryStore(), changeLock)),
    )

    init {
        if (withExistingChange) {
            proposal.parent.createDirectories()
            proposal.writeText("# Proposal\n\nExplore the project.\n")
        }
    }

    fun run(vararg arguments: String): CliRun = runWithInput("", *arguments)

    fun runWithInput(input: String, vararg arguments: String): CliRun {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val exit = cli.run(arguments.toList(), root, PrintStream(out), PrintStream(err), ByteArrayInputStream(input.encodeToByteArray()))
        return CliRun(exit, out.toString(), err.toString())
    }

    fun state(): ChangeWorkflowState {
        val result = assertIs<SddResult.Success<ChangeWorkflowState?>>(store.loadState(root, changeId))
        return assertNotNull(result.value, "Expected persisted state")
    }

    companion object {
        fun create(
            executionId: ExecutionId? = null,
            detectedAgentVersionOutput: String = "fixture 1.2.3\n",
            withExistingChange: Boolean = true,
        ): CliTestFixture = CliTestFixture(FixtureProject.gitRepository(), executionId, detectedAgentVersionOutput, withExistingChange = withExistingChange)

        fun createForStart(project: FixtureProject, openSpec: OpenSpecCli): CliTestFixture =
            CliTestFixture(project, null, "fixture 1.2.3\n", openSpec, withExistingChange = false)
    }
}

private fun agentIntegrationOperations(detectedAgentVersionOutput: String): AgentIntegrationOperations {
    val executableDirectory = Files.createTempDirectory("cli-agent-integration-executables-")
    listOf("claude", "qwen").forEach { executableName ->
        val executable = Files.writeString(executableDirectory.resolve(executableName), "fixture")
        check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
    }
    val probeType = Class.forName("dev.sdd.harness.agent.local.AgentCliProbe")
    val completedType = Class.forName("dev.sdd.harness.agent.local.ProbeOutcome\$Completed")
    val completed = completedType.getDeclaredConstructor(
        Int::class.javaPrimitiveType,
        ByteArray::class.java,
        Boolean::class.javaPrimitiveType,
    )
    val probe = Proxy.newProxyInstance(probeType.classLoader, arrayOf(probeType)) { _, method, _ ->
        check(method.name == "run") { "Unexpected probe method: ${method.name}" }
        completed.newInstance(0, detectedAgentVersionOutput.encodeToByteArray(), false)
    }
    val detectorType = Class.forName("dev.sdd.harness.agent.local.AgentCliDetector")
    val detector = detectorType.getDeclaredConstructor(String::class.java, probeType).newInstance(
        listOf(executableDirectory.toString()).joinToString(File.pathSeparator),
        probe,
    )
    val fileAccessType = Class.forName("dev.sdd.harness.agent.local.IntegrationFileAccess")
    val files = Class.forName("dev.sdd.harness.agent.local.ContainedIntegrationFiles")
        .getDeclaredConstructor()
        .newInstance()
    return Class.forName("dev.sdd.harness.agent.local.AgentIntegrationService")
        .getDeclaredConstructor(List::class.java, detectorType, fileAccessType)
        .newInstance(BuiltInAgentProviders.all(), detector, files) as AgentIntegrationOperations
}

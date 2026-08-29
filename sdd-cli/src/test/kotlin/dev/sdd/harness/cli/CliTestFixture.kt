package dev.sdd.harness.cli

import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.agent.generic.GenericExecutionReader
import dev.sdd.harness.agent.generic.GenericSubmissionService
import dev.sdd.harness.cli.application.NextWorkflow
import dev.sdd.harness.cli.runtime.ChangeLock
import dev.sdd.harness.cli.runtime.FileRuntimeStore
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.openspec.FileOpenSpecChangeSource
import dev.sdd.harness.testkit.FixtureProject
import dev.sdd.harness.vcs.ProcessGitRevisionSource
import java.io.ByteArrayOutputStream
import java.io.PrintStream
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
) {
    val root = project.root
    val changeId = ChangeId("sample-change")
    val proposal = root.resolve("openspec/changes/${changeId.value}/proposal.md")
    val store = FileRuntimeStore()

    private var nextExecutionNumber = 1
    private val cli = SddCli(
        NextCommand(
            NextWorkflow(
                FileOpenSpecChangeSource(),
                ProcessGitRevisionSource(),
                GenericExecutionExporter(),
                GenericExecutionReader(),
                store,
                ChangeLock(),
                ExecutionIdSource { ExecutionId("exec-${nextExecutionNumber++.toString().padStart(4, '0')}") },
                Clock.fixed(Instant.parse("2026-08-28T10:15:30Z"), ZoneOffset.UTC),
            ),
        ),
        SubmitCommand(GenericSubmissionService()),
    )

    init {
        proposal.parent.createDirectories()
        proposal.writeText("# Proposal\n\nExplore the project.\n")
    }

    fun run(vararg arguments: String): CliRun {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val exit = cli.run(arguments.toList(), root, PrintStream(out), PrintStream(err))
        return CliRun(exit, out.toString(), err.toString())
    }

    fun state(): ChangeWorkflowState {
        val result = assertIs<SddResult.Success<ChangeWorkflowState?>>(store.loadState(root, changeId))
        return assertNotNull(result.value, "Expected persisted state")
    }

    companion object {
        fun create(): CliTestFixture = CliTestFixture(FixtureProject.gitRepository())
    }
}

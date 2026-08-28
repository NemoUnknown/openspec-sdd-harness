package dev.sdd.harness.cli

import dev.sdd.harness.agent.ContextResource
import dev.sdd.harness.agent.ExecutionIdSource
import dev.sdd.harness.agent.ExecutionPackage
import dev.sdd.harness.agent.OutputContract
import dev.sdd.harness.agent.RoleDefinition
import dev.sdd.harness.agent.RolePermissions
import dev.sdd.harness.agent.ShellMode
import dev.sdd.harness.agent.TaskDefinition
import dev.sdd.harness.agent.generic.GenericExecutionExporter
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.openspec.ChangeSource
import dev.sdd.harness.vcs.RevisionSource
import java.io.PrintStream
import java.nio.file.Path
import java.time.Clock

public class NextCommand(
    private val changeSource: ChangeSource,
    private val revisionSource: RevisionSource,
    private val exporter: GenericExecutionExporter,
    private val executionIds: ExecutionIdSource,
    private val clock: Clock,
) {
    public fun run(root: Path, change: String, out: PrintStream, err: PrintStream): Int {
        val changeId = ChangeId(change)
        val bundleResult = changeSource.load(root, changeId)
        if (bundleResult is SddResult.Failure) return render(bundleResult, err)
        val revisionResult = revisionSource.capture(root)
        if (revisionResult is SddResult.Failure) return render(revisionResult, err)
        val bundle = (bundleResult as SddResult.Success).value
        val permissions = RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, listOf("project-context.json"))
        val execution = ExecutionPackage(
            executionId = executionIds.next(),
            changeId = changeId,
            workflowVersion = "1",
            role = RoleDefinition(RoleId("project-explorer"), "1", "Inspect project evidence", "Inspect the project.", ContextPolicyId("project-exploration"), "project-context-v1", permissions),
            task = TaskDefinition("Explore project", "Inspect the project."),
            context = bundle.artifacts.map { artifact ->
                ContextResource(bundle.directory.resolve(artifact.path), artifact.path, artifact.hash, "OpenSpec change artifact")
            },
            outputContract = OutputContract("project-context-v1", OUTPUT_SCHEMA),
            permissions = permissions,
            revision = (revisionResult as SddResult.Success).value,
            createdAt = clock.instant(),
        )
        return when (val result = exporter.export(root, execution)) {
            is SddResult.Failure -> render(result, err)
            is SddResult.Success -> {
                out.println("Execution ${execution.executionId.value} ready")
                out.println("Role: project-explorer")
                out.println("Submit: sdd submit ${execution.executionId.value} <result.json>")
                0
            }
        }
    }

    private fun render(result: SddResult.Failure, err: PrintStream): Int {
        err.println("${result.failure.code}: ${result.failure.message}")
        return 1
    }

    private companion object {
        const val OUTPUT_SCHEMA = "{\"type\":\"object\",\"required\":[\"executionId\",\"status\",\"project\",\"dependencies\",\"conventions\",\"analogousImplementations\",\"reuseCandidates\",\"userIntentGaps\"]}\n"
    }
}


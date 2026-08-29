package dev.sdd.harness.cli

import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.StageId
import dev.sdd.harness.core.id.WorkflowId
import dev.sdd.harness.core.workflow.AttemptDisposition
import dev.sdd.harness.core.workflow.ChangeWorkflowState
import dev.sdd.harness.core.workflow.CompletedAction
import java.nio.file.Files
import java.util.Comparator
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NextWorkflowAcceptanceTest {
    @Test
    fun `first next creates one active execution and persists feature state`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("next", fixture.changeId.value)

        assertEquals(0, result.exitCode)
        assertEquals("", result.error)
        assertTrue(result.output.contains("Execution exec-0001 ready"))
        val state = fixture.state()
        assertEquals(WorkflowId("feature"), state.workflowId)
        assertEquals("1", state.workflowVersion)
        assertEquals(ExecutionId("exec-0001"), state.activeExecutionId)
        assertEquals(
            listOf(ExecutionId("exec-0001") to AttemptDisposition.ACTIVE),
            state.attempts.map { it.executionId to it.disposition },
        )
    }

    @Test
    fun `unchanged repeated next reuses active execution without allocating another package`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)

        val repeated = fixture.run("next", fixture.changeId.value)

        assertEquals(0, repeated.exitCode)
        assertEquals("", repeated.error)
        assertTrue(repeated.output.contains("Execution exec-0001 ready"))
        assertTrue(repeated.output.contains("reused"))
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0002").exists())
        assertEquals(
            listOf(ExecutionId("exec-0001") to AttemptDisposition.ACTIVE),
            fixture.state().attempts.map { it.executionId to it.disposition },
        )
    }

    @Test
    fun `missing active execution package creates replacement and preserves historical attempt`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        deleteTree(fixture.root.resolve(".sdd/runtime/executions/exec-0001"))

        val repeated = fixture.run("next", fixture.changeId.value)

        assertEquals(0, repeated.exitCode)
        assertEquals("", repeated.error)
        assertTrue(repeated.output.contains("Execution exec-0002 ready"))
        assertTrue(fixture.root.resolve(".sdd/runtime/executions/exec-0002/manifest.json").exists())
        assertEquals(
            listOf(
                ExecutionId("exec-0001") to AttemptDisposition.SUPERSEDED,
                ExecutionId("exec-0002") to AttemptDisposition.ACTIVE,
            ),
            fixture.state().attempts.map { it.executionId to it.disposition },
        )
    }

    @Test
    fun `malformed active execution manifest returns typed failure without replacing state`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve(".sdd/runtime/executions/exec-0001/manifest.json").writeText("{not-json}\n")

        val repeated = fixture.run("next", fixture.changeId.value)

        assertEquals(1, repeated.exitCode)
        assertTrue(repeated.error.startsWith("${FailureCode.RUNTIME_DATA_INVALID}:"))
        assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0002").exists())
        assertEquals(
            listOf(ExecutionId("exec-0001") to AttemptDisposition.ACTIVE),
            fixture.state().attempts.map { it.executionId to it.disposition },
        )
    }

    @Test
    fun `changed OpenSpec bytes supersede active execution and preserve history`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)

        fixture.proposal.writeText("# Proposal\n\nExplore the changed project.\n")
        val changed = fixture.run("next", fixture.changeId.value)

        assertEquals(0, changed.exitCode)
        assertEquals("", changed.error)
        assertTrue(changed.output.contains("Execution exec-0002 ready"))
        assertEquals(
            listOf(
                ExecutionId("exec-0001") to AttemptDisposition.SUPERSEDED,
                ExecutionId("exec-0002") to AttemptDisposition.ACTIVE,
            ),
            fixture.state().attempts.map { it.executionId to it.disposition },
        )
    }

    @Test
    fun `changed content at an already dirty source path supersedes active execution`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("dirty version one\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)

        fixture.root.resolve("tracked.txt").writeText("dirty version two\n")
        val changed = fixture.run("next", fixture.changeId.value)

        assertEquals(0, changed.exitCode)
        assertTrue(changed.output.contains("Execution exec-0002 ready"))
        assertEquals(
            listOf(AttemptDisposition.SUPERSEDED, AttemptDisposition.ACTIVE),
            fixture.state().attempts.map { it.disposition },
        )
    }

    @Test
    fun `unsafe change identifier is rejected before any runtime write`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("next", "../../outside")

        assertEquals(1, result.exitCode)
        assertTrue(result.error.startsWith("${FailureCode.INVALID_IDENTIFIER}:"))
        assertFalse(fixture.root.resolve(".sdd").exists())
    }

    @Test
    fun `persisted state with unsupported workflow identity is rejected without mutation`() {
        listOf(
            WorkflowId("another-workflow") to "1",
            WorkflowId("feature") to "2",
        ).forEach { (workflowId, version) ->
            val fixture = CliTestFixture.create()
            val incompatible = ChangeWorkflowState.initial(fixture.changeId, workflowId, version)
            assertTrue(fixture.store.saveState(fixture.root, incompatible) is SddResult.Success)
            val stateFile = fixture.root.resolve(".sdd/runtime/state/${fixture.changeId.value}.json")
            val before = stateFile.readBytes()

            val result = fixture.run("next", fixture.changeId.value)

            assertEquals(1, result.exitCode, "workflow=$workflowId version=$version")
            assertTrue(
                result.error.startsWith("${FailureCode.RUNTIME_DATA_INVALID}:"),
                "workflow=$workflowId version=$version error=${result.error}",
            )
            assertTrue(before.contentEquals(stateFile.readBytes()))
            assertFalse(fixture.root.resolve(".sdd/runtime/executions/exec-0001").exists())
        }
    }

    @Test
    fun `blocked next renders gate and returns domain failure without exporting`() {
        val fixture = CliTestFixture.create()
        val blocked = ChangeWorkflowState.initial(fixture.changeId, WorkflowId("feature"), "1").copy(
            decisionState = ChangeWorkflowState.initial(
                fixture.changeId,
                WorkflowId("feature"),
                "1",
            ).decisionState.copy(
                completedActions = setOf(CompletedAction(StageId("project-exploration"), 0)),
            ),
        )
        assertTrue(fixture.store.saveState(fixture.root, blocked) is SddResult.Success)

        val result = fixture.run("next", fixture.changeId.value)

        assertEquals(1, result.exitCode)
        assertEquals("Workflow feature: blocked (project-context-valid)\n", result.output)
        assertEquals("", result.error)
        assertFalse(fixture.root.resolve(".sdd/runtime/executions").exists())
    }

    private fun deleteTree(root: java.nio.file.Path) {
        Files.walk(root).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach(Files::delete)
        }
    }
}

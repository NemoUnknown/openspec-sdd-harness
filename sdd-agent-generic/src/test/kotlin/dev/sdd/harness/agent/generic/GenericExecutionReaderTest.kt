package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.ContextResource
import dev.sdd.harness.agent.ExecutionPackage
import dev.sdd.harness.agent.OutputContract
import dev.sdd.harness.agent.RoleDefinition
import dev.sdd.harness.agent.RolePermissions
import dev.sdd.harness.agent.ShellMode
import dev.sdd.harness.agent.TaskDefinition
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempFile
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class GenericExecutionReaderTest {
    @Test
    fun `loads every field from a real exported execution`() {
        val root = createTempDirectory("sdd-generic-reader")
        val input = root.resolve("docs/design.md").also {
            it.parent.createDirectories()
            it.writeText("design\n")
        }
        val execution = executionPackage(input)
        GenericExecutionExporter().export(root, execution)

        val result = GenericExecutionReader().load(root, ExecutionId("exec-reader-1"))

        val record = (result as SddResult.Success).value
        assertEquals(ExecutionId("exec-reader-1"), record.executionId)
        assertEquals(ChangeId("reader-change"), record.changeId)
        assertEquals("workflow-1", record.workflowVersion)
        assertEquals(RoleId("project-explorer"), record.roleId)
        assertEquals("role-2", record.roleVersion)
        assertEquals(RepositoryRevision("commit-42", listOf("dirty.txt"), "snapshot-42"), record.revision)
        assertEquals(listOf("docs/design.md"), record.contextInputs.map { it.path })
        assertEquals(listOf(ArtifactHash("input-hash")), record.contextInputs.map { it.hash })
        assertEquals("project-context-v1", record.outputSchemaId)
        assertEquals("df0ad6e43880f09c90ebf95f19110178aba6890df0010ebda7485029e2b543b4", record.outputSchemaHash)
        assertEquals(Instant.parse("2026-08-28T11:00:00Z"), record.createdAt)
        assertEquals(root.resolve(".sdd/runtime/executions/exec-reader-1"), record.directory)
    }

    @Test
    fun `rejects a malformed execution manifest with runtime data invalid`() {
        val root = executionRoot()
        root.resolve(".sdd/runtime/executions/exec-reader-1/manifest.json").writeText("{not json")

        val result = GenericExecutionReader().load(root, ExecutionId("exec-reader-1"))

        assertEquals(FailureCode.RUNTIME_DATA_INVALID, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `rejects an embedded execution id different from the requested id`() {
        val root = executionRoot()
        root.resolve(".sdd/runtime/executions/exec-reader-1/manifest.json").writeText(manifest("other-execution"))

        val result = GenericExecutionReader().load(root, ExecutionId("exec-reader-1"))

        assertEquals(FailureCode.EXECUTION_ID_MISMATCH, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `rejects an invalid execution id before resolving an execution directory`() {
        val root = createTempFile("sdd-generic-reader-invalid-root").also { it.writeText("not a directory\n") }

        val result = GenericExecutionReader().load(root, ExecutionId("../../outside"))

        assertEquals(FailureCode.INVALID_IDENTIFIER, (result as SddResult.Failure).failure.code)
        assertEquals("not a directory\n", root.readText())
    }

    @Test
    fun `does not read a symlinked execution directory outside the executions root`() {
        val root = executionRoot()
        val outside = createTempDirectory("sdd-generic-reader-outside")
        outside.resolve("manifest.json").writeText("{not json")
        val linked = root.resolve(".sdd/runtime/executions/exec-reader-1")
        Files.delete(linked)
        Files.createSymbolicLink(linked, outside)

        val result = GenericExecutionReader().load(root, ExecutionId("exec-reader-1"))

        assertEquals(FailureCode.EXECUTION_NOT_FOUND, (result as SddResult.Failure).failure.code)
    }

    @Test
    fun `does not read a manifest symlink outside its execution directory`() {
        val root = executionRoot()
        val outside = createTempDirectory("sdd-generic-manifest-outside")
        outside.resolve("manifest.json").writeText(manifest("exec-reader-1"))
        val manifest = root.resolve(".sdd/runtime/executions/exec-reader-1/manifest.json")
        Files.createSymbolicLink(manifest, outside.resolve("manifest.json"))

        val result = GenericExecutionReader().load(root, ExecutionId("exec-reader-1"))

        assertEquals(FailureCode.RUNTIME_DATA_INVALID, (result as SddResult.Failure).failure.code)
    }

    private fun executionRoot(): Path = createTempDirectory("sdd-generic-reader-root").also {
        it.resolve(".sdd/runtime/executions/exec-reader-1").createDirectories()
    }

    private fun executionPackage(input: Path): ExecutionPackage = ExecutionPackage(
        executionId = ExecutionId("exec-reader-1"),
        changeId = ChangeId("reader-change"),
        workflowVersion = "workflow-1",
        role = RoleDefinition(RoleId("project-explorer"), "role-2", "reader role", "Read.", ContextPolicyId("reader-context"), "project-context-v1", permissions),
        task = TaskDefinition("Read", "Read."),
        context = listOf(ContextResource(input, Path.of("docs/design.md"), ArtifactHash("input-hash"), "design")),
        outputContract = OutputContract("project-context-v1", "schema"),
        permissions = permissions,
        revision = RepositoryRevision("commit-42", listOf("dirty.txt"), "snapshot-42"),
        createdAt = Instant.parse("2026-08-28T11:00:00Z"),
    )

    private fun manifest(executionId: String): String = """{"executionId":"$executionId","changeId":"reader-change","workflowVersion":"workflow-1","role":{"id":"project-explorer","version":"role-2"},"revision":{"commitId":"commit-42","changedPaths":[],"snapshotHash":"snapshot-42"},"context":[],"output":{"schemaId":"project-context-v1","schemaHash":"schema-hash"},"permissions":{"repositoryRead":true,"repositoryWriteScopes":[],"openspecRead":true,"openspecWrite":false,"shellMode":"SAFE_READ_ONLY","outputWriteScopes":[]},"createdAt":"2026-08-28T11:00:00Z"}"""

    private val permissions = RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, emptyList())
}

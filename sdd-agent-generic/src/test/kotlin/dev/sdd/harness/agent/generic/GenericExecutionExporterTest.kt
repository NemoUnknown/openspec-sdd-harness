package dev.sdd.harness.agent.generic

import dev.sdd.harness.agent.ContextResource
import dev.sdd.harness.agent.ExecutionPackage
import dev.sdd.harness.agent.OutputContract
import dev.sdd.harness.agent.RoleDefinition
import dev.sdd.harness.agent.RolePermissions
import dev.sdd.harness.agent.ShellMode
import dev.sdd.harness.agent.TaskDefinition
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RoleId
import dev.sdd.harness.core.vcs.RepositoryRevision
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GenericExecutionExporterTest {
    @Test
    fun `authoring metadata round trips with a candidate directory while legacy metadata stays absent`() {
        val root = createTempDirectory("sdd-authoring-export")
        val source = root.resolve("input.txt").also { it.writeText("context") }
        val contract = dev.sdd.harness.agent.AuthoringExecutionContract(
            dev.sdd.harness.agent.AuthoringExecutionKind.ARTIFACT,
            listOf(dev.sdd.harness.core.id.AuthoringArtifactId("proposal")),
            1, ArtifactHash("a".repeat(64)), ArtifactHash("b".repeat(64)),
            listOf(dev.sdd.harness.core.authoring.GeneratedTarget("proposal.md", false)),
        )
        val exported = (GenericExecutionExporter().export(root, executionPackage(source, source).copy(
            authoring = contract,
        )) as SddResult.Success).value.directory
        assertEquals(true, Files.isDirectory(exported.resolve("candidate")))
        assertEquals(contract, (GenericExecutionReader().load(root, ExecutionId("exec-0001")) as SddResult.Success).value.authoring)

        val legacy = createTempDirectory("sdd-legacy-export")
        val input = legacy.resolve("input.txt").also { it.writeText("legacy") }
        GenericExecutionExporter().export(legacy, executionPackage(input, input))
        assertEquals(null, (GenericExecutionReader().load(legacy, ExecutionId("exec-0001")) as SddResult.Success).value.authoring)
    }

    @Test
    fun `rejects unsafe or malformed authoring targets before publishing a package`() {
        listOf("../proposal.md", "/proposal.md", "C:/proposal.md", "specs/[invalid", "proposal*.md").forEach { target ->
            val root = createTempDirectory("sdd-authoring-invalid")
            val source = root.resolve("input.txt").also { it.writeText("context") }
            val authoring = dev.sdd.harness.agent.AuthoringExecutionContract(
                dev.sdd.harness.agent.AuthoringExecutionKind.ARTIFACT,
                listOf(dev.sdd.harness.core.id.AuthoringArtifactId("proposal")), 1,
                ArtifactHash("a".repeat(64)), ArtifactHash("b".repeat(64)),
                listOf(dev.sdd.harness.core.authoring.GeneratedTarget(target, target.startsWith("specs/"))),
            )
            val result = GenericExecutionExporter().export(root, executionPackage(source, source).copy(authoring = authoring))
            assertEquals(true, result is SddResult.Failure, target)
            assertFalse(Files.exists(root.resolve(".sdd/runtime/executions/exec-0001")))
        }
    }

    @Test
    fun `exports a deterministic manifest task schema and sorted context`() {
        val root = createTempDirectory("sdd-generic-export")
        val sources = root.resolve("inputs").createDirectories()
        val alpha = sources.resolve("alpha.txt").also { it.writeText("alpha\n") }
        val beta = sources.resolve("beta.txt").also { it.writeText("beta\n") }

        val result = GenericExecutionExporter().export(root, executionPackage(alpha, beta))

        val exported = (result as SddResult.Success).value.directory
        val manifest = Json.parseToJsonElement(exported.resolve("manifest.json").readText()).jsonObject
        assertEquals("exec-0001", manifest.getValue("executionId").jsonPrimitive.content)
        assertEquals("payment-limit", manifest.getValue("changeId").jsonPrimitive.content)
        assertEquals("1", manifest.getValue("workflowVersion").jsonPrimitive.content)
        assertEquals("abc123", manifest.getValue("revision").jsonObject.getValue("commitId").jsonPrimitive.content)
        assertEquals(
            "4af7f8e1a172b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c",
            manifest.getValue("revision").jsonObject.getValue("snapshotHash").jsonPrimitive.content,
        )
        assertEquals("2026-08-28T10:15:30Z", manifest.getValue("createdAt").jsonPrimitive.content)
        assertEquals(
            listOf("docs/alpha.txt", "src/beta.txt"),
            manifest.getValue("context").jsonArray.map { it.jsonObject.getValue("path").jsonPrimitive.content },
        )
        assertEquals(
            "9091a8164f97eaca182b3d06d0e5a59e923c880ebc0148056c453c651f5b46cb",
            manifest.getValue("output").jsonObject.getValue("schemaHash").jsonPrimitive.content,
        )
        assertEquals("Inspect the project.", exported.resolve("task.md").readText())
        assertEquals("{\"type\":\"object\"}\n", exported.resolve("output.schema.json").readText())
        assertEquals("alpha\n", exported.resolve("context/docs/alpha.txt").readText())
        assertEquals("beta\n", exported.resolve("context/src/beta.txt").readText())
    }

    @Test
    fun `rejects a context destination that escapes the context directory`() {
        val root = createTempDirectory("sdd-generic-traversal")
        val source = root.resolve("input.txt").also { it.writeText("alpha\n") }
        val invalid = executionPackage(source, source).copy(
            context = listOf(
                ContextResource(source, Path.of("../outside.txt"), ArtifactHash("b6a98d9ce9a2d9149288fa3df42d377c3e42737afdcdaf714e33c0a100b51060"), "invalid path"),
            ),
        )

        val result = GenericExecutionExporter().export(root, invalid)

        val failure = (result as SddResult.Failure).failure
        assertEquals(FailureCode.IO_FAILURE, failure.code)
        assertEquals("Could not export execution: context path escapes context directory", failure.message)
        val executions = root.resolve(".sdd/runtime/executions")
        assertFalse(Files.exists(executions.resolve("exec-0001")))
        assertEquals(emptyList(), Files.list(executions).use { it.toList() })
    }

    @Test
    fun `rejects a context source symlink that escapes the repository root`() {
        val root = createTempDirectory("sdd-generic-symlink")
        val outside = createTempDirectory("sdd-generic-outside").resolve("outside.txt")
            .also { it.writeText("outside\n") }
        val linked = root.resolve("linked.txt")
        Files.createSymbolicLink(linked, outside)
        val invalid = executionPackage(linked, linked).copy(
            context = listOf(
                ContextResource(linked, Path.of("linked.txt"), ArtifactHash("b37e50cedcd3e3f1ff1848b375466573260ccbf27f5dd6f6674dbccfe3c5aeb7"), "linked source"),
            ),
        )

        val result = GenericExecutionExporter().export(root, invalid)

        val failure = (result as SddResult.Failure).failure
        assertEquals(FailureCode.IO_FAILURE, failure.code)
        assertEquals("Could not export execution: context source escapes repository root", failure.message)
    }

    @Test
    fun `rejects an invalid execution id before resolving an execution directory`() {
        val root = createTempDirectory("sdd-generic-export-invalid-id")
        val missingRepositoryRoot = root.resolve("missing-repository")
        val missingSource = root.resolve("missing-input.txt")
        val unsafe = executionPackage(missingSource, missingSource).copy(executionId = ExecutionId("../../outside"))

        val result = GenericExecutionExporter().export(missingRepositoryRoot, unsafe)

        assertEquals(FailureCode.INVALID_IDENTIFIER, (result as SddResult.Failure).failure.code)
        assertFalse(Files.exists(missingRepositoryRoot))
        assertFalse(Files.exists(missingSource))
    }

    @Test
    fun `does not create runtime directories through an escaping sdd symlink`() {
        val root = createTempDirectory("sdd-generic-export-runtime-symlink")
        val outside = createTempDirectory("sdd-generic-export-runtime-outside")
        Files.createSymbolicLink(root.resolve(".sdd"), outside)
        val source = root.resolve("input.txt").also { it.writeText("alpha\n") }

        val result = GenericExecutionExporter().export(root, executionPackage(source, source))

        assertEquals(FailureCode.EXECUTION_NOT_FOUND, (result as SddResult.Failure).failure.code)
        assertFalse(Files.exists(outside.resolve("runtime/executions")))
    }

    private fun executionPackage(alpha: Path, beta: Path): ExecutionPackage = ExecutionPackage(
        executionId = ExecutionId("exec-0001"),
        changeId = ChangeId("payment-limit"),
        workflowVersion = "1",
        role = RoleDefinition(
            id = RoleId("project-explorer"),
            version = "1",
            description = "Inspect project evidence",
            instructions = "Inspect the project.",
            contextPolicy = ContextPolicyId("project-exploration"),
            outputSchemaId = "project-context-v1",
            permissions = permissions,
        ),
        task = TaskDefinition("Explore project", "Inspect the project."),
        context = listOf(
            ContextResource(beta, Path.of("src/beta.txt"), ArtifactHash("f2c82decdd7181cf98945929a62598db7e6b477e11f6e0eb0ae97020eff151ad"), "related source"),
            ContextResource(alpha, Path.of("docs/alpha.txt"), ArtifactHash("b6a98d9ce9a2d9149288fa3df42d377c3e42737afdcdaf714e33c0a100b51060"), "approved design"),
        ),
        outputContract = OutputContract("project-context-v1", "{\"type\":\"object\"}\n"),
        permissions = permissions,
        revision = RepositoryRevision(
            commitId = "abc123",
            changedPaths = listOf("uncommitted.txt"),
            snapshotHash = "4af7f8e1a172b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c",
        ),
        createdAt = Instant.parse("2026-08-28T10:15:30Z"),
    )

    private val permissions = RolePermissions(
        repositoryRead = true,
        repositoryWriteScopes = emptyList(),
        openspecRead = true,
        openspecWrite = false,
        shellMode = ShellMode.SAFE_READ_ONLY,
        outputWriteScopes = listOf("project-context.json"),
    )
}

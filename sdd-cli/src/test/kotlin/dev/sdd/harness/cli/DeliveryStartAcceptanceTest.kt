package dev.sdd.harness.cli

import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.openspec.OpenSpecApplyInstructions
import dev.sdd.harness.openspec.OpenSpecApplyProgress
import dev.sdd.harness.openspec.OpenSpecApplyState
import dev.sdd.harness.openspec.OpenSpecApplyTask
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DeliveryStartAcceptanceTest {
    @Test
    fun `explicit start persists a versioned bound receipt without changing authoring projections`() {
        val fixture = readyForDeliveryFixture()
        val authoringNext = fixture.run("--format", "json", "next", "add-cache")
        val authoringStatus = fixture.run("--format", "json", "status", "add-cache")
        assertEquals("READY_FOR_DELIVERY", fixture.outcomeType(fixture.jsonResponse(authoringNext)))
        val beforeNotStarted = snapshot(fixture.root)

        val notStarted = fixture.jsonResponse(fixture.run("--format", "json", "delivery", "status", "add-cache"))

        assertEquals("DELIVERY_STATUS", fixture.outcomeType(notStarted))
        assertFalse(notStarted.outcomeBoolean("started"))
        assertEquals(beforeNotStarted, snapshot(fixture.root))

        val started = fixture.jsonResponse(fixture.run("--format", "json", "delivery", "start", "add-cache"))

        assertEquals("DELIVERY_STARTED", fixture.outcomeType(started))
        assertFalse(started.outcomeBoolean("reused"))
        assertFalse(started.outcomeBoolean("recovered"))
        assertEquals("EXECUTE_TASK", started.outcomeObject("next").getValue("type").jsonPrimitive.content)
        assertEquals("1", started.outcomeObject("next").getValue("task").jsonObject.getValue("id").jsonPrimitive.content)
        val receipt = started.outcomeObject("receipt")
        val state = started.outcomeObject("state")
        assertEquals(1, receipt.getValue("formatVersion").jsonPrimitive.content.toInt())
        assertEquals(1, state.getValue("formatVersion").jsonPrimitive.content.toInt())
        assertEquals(sha256(Files.readAllBytes(receiptFile(fixture.root))), state.getValue("receiptHash").jsonPrimitive.content)
        assertEquals(listOf("proposal-approved", "planning-approved", "tasks-approved"),
            receipt.getValue("approvals").jsonArray.map { it.jsonObject.getValue("checkpointId").jsonPrimitive.content })
        assertEquals(listOf("1", "2"), receipt.getValue("approvedTasks").jsonArray.map {
            it.jsonObject.getValue("id").jsonPrimitive.content
        })
        assertEquals(listOf("Write tests", "Implement"), receipt.getValue("approvedTasks").jsonArray.map {
            it.jsonObject.getValue("description").jsonPrimitive.content
        })
        val taskBinding = receipt.getValue("approvedTaskBindings").jsonArray.single().jsonObject
        assertEquals("openspec/changes/add-cache/tasks.md", taskBinding.getValue("path").jsonPrimitive.content)
        assertEquals(sha256(Files.readAllBytes(fixture.root.resolve("openspec/changes/add-cache/tasks.md"))),
            taskBinding.getValue("hash").jsonPrimitive.content)
        assertTrue(receipt.getValue("schemaGraphHash").jsonPrimitive.content.matches(HASH))
        assertEquals(fixture.project.headCommit,
            receipt.getValue("repository").jsonObject.getValue("commitId").jsonPrimitive.content)
        assertTrue(receipt.getValue("repository").jsonObject.getValue("snapshotHash").jsonPrimitive.content.matches(HASH))
        assertEquals(authoringNext.output, fixture.run("--format", "json", "next", "add-cache").output)
        assertEquals(authoringStatus.output, fixture.run("--format", "json", "status", "add-cache").output)
    }

    @Test
    fun `identical retry reuses state and receipt without repository mutation`() {
        val fixture = readyForDeliveryFixture()
        assertEquals(0, fixture.run("delivery", "start", "add-cache").exitCode)
        val before = snapshot(fixture.root)

        val retry = fixture.jsonResponse(fixture.run("--format", "json", "delivery", "start", "add-cache"))

        assertTrue(retry.outcomeBoolean("reused"))
        assertFalse(retry.outcomeBoolean("recovered"))
        assertEquals(before, snapshot(fixture.root))
    }

    @Test
    fun `stale repository input blocks retry and read-only status`() {
        val fixture = readyForDeliveryFixture()
        assertEquals(0, fixture.run("delivery", "start", "add-cache").exitCode)
        Files.writeString(fixture.root.resolve("tracked.txt"), "changed after delivery start\n")

        val status = fixture.run("--format", "json", "delivery", "status", "add-cache")
        val retry = fixture.run("--format", "json", "delivery", "start", "add-cache")

        assertEquals(1, status.exitCode)
        assertEquals("APPROVAL_STALE", failureCode(status))
        assertEquals(1, retry.exitCode)
        assertEquals("APPROVAL_STALE", failureCode(retry))
    }

    @Test
    fun `changed approved task identities block delivery status`() {
        val fixture = readyForDeliveryFixture()
        assertEquals(0, fixture.run("delivery", "start", "add-cache").exitCode)
        fixture.openSpec.applyResult = applyInstructions().copy(
            tasks = listOf(
                OpenSpecApplyTask("1", "Changed task", false),
                OpenSpecApplyTask("2", "Implement", false),
            ),
        )

        val status = fixture.run("--format", "json", "delivery", "status", "add-cache")

        assertEquals(1, status.exitCode)
        assertEquals("APPROVAL_STALE", failureCode(status))
    }

    @Test
    fun `changed schema blocks delivery start and status`() {
        val fixture = readyForDeliveryFixture()
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml"), "schema: other\n")

        val beforeStart = fixture.run("--format", "json", "delivery", "start", "add-cache")
        assertEquals(1, beforeStart.exitCode)
        assertEquals("STALE_CONFIGURATION", failureCode(beforeStart))

        val fresh = readyForDeliveryFixture()
        assertEquals(0, fresh.run("delivery", "start", "add-cache").exitCode)
        Files.writeString(fresh.root.resolve("openspec/changes/add-cache/.openspec.yaml"), "schema: other\n")

        val status = fresh.run("--format", "json", "delivery", "status", "add-cache")
        assertEquals(1, status.exitCode)
        assertEquals("STALE_CONFIGURATION", failureCode(status))
    }

    @Test
    fun `missing delivery state is recovered from its durable receipt`() {
        val fixture = readyForDeliveryFixture()
        assertEquals(0, fixture.run("delivery", "start", "add-cache").exitCode)
        val stateFile = stateFile(fixture.root)
        val originalState = Files.readAllBytes(stateFile)
        val originalReceipt = Files.readAllBytes(receiptFile(fixture.root))
        Files.delete(stateFile)

        val recovered = fixture.jsonResponse(fixture.run("--format", "json", "delivery", "start", "add-cache"))

        assertFalse(recovered.outcomeBoolean("reused"))
        assertTrue(recovered.outcomeBoolean("recovered"))
        assertTrue(originalState.contentEquals(Files.readAllBytes(stateFile)))
        assertTrue(originalReceipt.contentEquals(Files.readAllBytes(receiptFile(fixture.root))))
    }

    @Test
    fun `delivery status does not mutate repository runtime OpenSpec or Git metadata`() {
        val fixture = readyForDeliveryFixture()
        assertEquals(0, fixture.run("delivery", "start", "add-cache").exitCode)
        val before = snapshot(fixture.root)

        val result = fixture.run("--format", "json", "delivery", "status", "add-cache")

        assertEquals(0, result.exitCode, result.output + result.error)
        val status = fixture.jsonResponse(result)
        assertEquals("DELIVERY_STATUS", fixture.outcomeType(status))
        assertTrue(status.outcomeBoolean("started"))
        assertEquals("EXECUTE_TASK", status.outcomeObject("next").getValue("type").jsonPrimitive.content)
        assertEquals(before, snapshot(fixture.root))
    }

    private fun readyForDeliveryFixture(): AuthoringCliTestFixture {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(execution.resolve("candidate"))
        Files.writeString(
            execution.resolve("candidate/tasks.md"),
            "## 1. Cache\n\n- [ ] 1.1 Write tests\n- [ ] 1.2 Implement\n",
        )
        val result = execution.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["tasks"],"operations":[{"type":"WRITE","path":"tasks.md","candidate":"candidate/tasks.md"}],"questions":[],"summary":"Tasks"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        assertEquals(0, fixture.run("approve", "add-cache", "tasks-approved").exitCode)
        fixture.openSpec.applyResult = applyInstructions()
        return fixture
    }

    private fun applyInstructions() = OpenSpecApplyInstructions(
        changeId = ChangeId("add-cache"),
        schemaName = "spec-driven",
        state = OpenSpecApplyState.READY,
        progress = OpenSpecApplyProgress(total = 2, complete = 0, remaining = 2),
        tasks = listOf(
            OpenSpecApplyTask("1", "Write tests", false),
            OpenSpecApplyTask("2", "Implement", false),
        ),
        contextFiles = emptyMap(),
        missingArtifacts = emptyList(),
        missingPrerequisites = emptyList(),
        taskTrackingConfigured = true,
        instruction = "Work through pending tasks",
    )

    private fun stateFile(root: Path) = root.resolve(".sdd/runtime/delivery/state/add-cache.json")
    private fun receiptFile(root: Path) = root.resolve(".sdd/runtime/delivery/receipts/add-cache.json")

    private fun JsonObject.outcomeObject(name: String) = getValue("outcome").jsonObject.getValue(name).jsonObject
    private fun JsonObject.outcomeBoolean(name: String) = getValue("outcome").jsonObject.getValue(name).jsonPrimitive.content.toBoolean()

    private fun failureCode(result: CliRun): String = Json.parseToJsonElement(result.output).jsonObject
        .getValue("failure").jsonObject.getValue("code").jsonPrimitive.content

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun snapshot(root: Path): List<RepositoryEntry> {
        if (!Files.exists(root, NOFOLLOW_LINKS)) return emptyList()
        return Files.walk(root).use { paths ->
            paths.filter { it != root }.map { path ->
                val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                RepositoryEntry(
                    path = root.relativize(path).toString(),
                    kind = when {
                        attributes.isSymbolicLink -> "SYMLINK"
                        attributes.isDirectory -> "DIRECTORY"
                        attributes.isRegularFile -> "REGULAR"
                        else -> "OTHER"
                    },
                    bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                    modified = attributes.lastModifiedTime().toMillis(),
                )
            }.toList().sortedBy(RepositoryEntry::path)
        }
    }

    private data class RepositoryEntry(
        val path: String,
        val kind: String,
        val bytes: List<Byte>?,
        val modified: Long,
    )

    private companion object {
        val HASH = Regex("[0-9a-f]{64}")
    }
}

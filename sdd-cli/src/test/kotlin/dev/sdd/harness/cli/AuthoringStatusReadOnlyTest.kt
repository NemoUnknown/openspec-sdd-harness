package dev.sdd.harness.cli

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AuthoringStatusReadOnlyTest {
    @Test
    fun `status reports manual task edit without changing authoring state or timestamps`() {
        val fixture = approvedPlanningFixture()
        val ready = fixture.nextJson("add-cache")
        val id = fixture.outcomeString(ready, "executionId")
        val execution = fixture.root.resolve(".sdd/runtime/executions/$id")
        Files.createDirectories(execution.resolve("candidate"))
        Files.writeString(execution.resolve("candidate/tasks.md"), "Original tasks\n")
        val result = execution.resolve("submitted.json")
        Files.writeString(result, """{"formatVersion":1,"executionId":"$id","status":"COMPLETED","artifactIds":["tasks"],"operations":[{"type":"WRITE","path":"tasks.md","candidate":"candidate/tasks.md"}],"questions":[],"summary":"Tasks"}""")
        assertEquals(0, fixture.run("submit", id, fixture.root.relativize(result).toString()).exitCode)
        val stateFile = fixture.root.resolve(".sdd/changes/add-cache/authoring-state.json")
        Files.writeString(fixture.root.resolve("openspec/changes/add-cache/tasks.md"), "Changed manually\n")
        val before = Files.readAllBytes(stateFile)
        val modified = Files.getLastModifiedTime(stateFile)
        val trees = listOf(fixture.root.resolve(".sdd"), fixture.root.resolve("openspec"))
        val entriesBefore = trees.flatMap { tree -> Files.walk(tree).use { it.toList() } }
            .associate { path -> path to (Files.getLastModifiedTime(path) to
                if (Files.isRegularFile(path)) Files.readAllBytes(path) else null) }
        val status = fixture.run("--format", "json", "status", "add-cache")
        assertEquals(0, status.exitCode, status.output)
        val next = fixture.jsonResponse(status).getValue("outcome").jsonObject.getValue("next").jsonObject
        assertEquals("EXTERNAL_EDIT_REVIEW_REQUIRED", next.getValue("type").jsonPrimitive.content)
        assertTrue(before.contentEquals(Files.readAllBytes(stateFile)))
        assertEquals(modified, Files.getLastModifiedTime(stateFile))
        val entriesAfter = trees.flatMap { tree -> Files.walk(tree).use { it.toList() } }.toSet()
        assertEquals(entriesBefore.keys, entriesAfter)
        entriesBefore.forEach { (path, snapshot) ->
            assertEquals(snapshot.first, Files.getLastModifiedTime(path), path.toString())
            snapshot.second?.let { assertTrue(it.contentEquals(Files.readAllBytes(path)), path.toString()) }
        }
    }
}

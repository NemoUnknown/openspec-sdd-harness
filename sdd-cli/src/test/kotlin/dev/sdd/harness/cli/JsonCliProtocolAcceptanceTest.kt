package dev.sdd.harness.cli

import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.local.SddFeatureContract
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class JsonCliProtocolAcceptanceTest {
    @Test
    fun `JSON next reports a portable ready execution without creating its result candidate`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"READY","changeId":"sample-change","executionId":"exec-0001","roleId":"project-explorer","executionDirectory":".sdd/runtime/executions/exec-0001","resultCandidate":".sdd/runtime/outbox/exec-0001.json","reused":false}}
                """,
            ),
            response,
        )
        assertFalse(fixture.root.resolve(".sdd/runtime/outbox/exec-0001.json").exists())
    }

    @Test
    fun `JSON status is a complete read-only workflow snapshot`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "status", fixture.changeId.value).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"status","ok":true,"outcome":{"type":"STATUS","changeId":"sample-change","workflowId":"feature","workflowVersion":"1","stageId":"project-exploration","activeExecutionId":null,"lastExecutionId":null,"gate":null,"next":{"type":"READY","roleId":"project-explorer"}}}
                """,
            ),
            response,
        )
        assertEquals(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON submit reports a satisfied gate with a complete accepted outcome`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        val resultFile = writeResult(fixture, RoleResultStatus.COMPLETED)

        val response = fixture.run(
            "--format",
            "json",
            "submit",
            "exec-0001",
            fixture.root.relativize(resultFile).toString(),
        ).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":true,"outcome":{"type":"ACCEPTED","executionId":"exec-0001","resultHash":"${sha256(Files.readAllBytes(resultFile))}","gate":{"id":"project-context-valid","decision":"SATISFIED","reasons":[]}}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON submit reports blocked reasons in their stable enum order`() {
        val fixture = CliTestFixture.create()
        fixture.root.resolve("tracked.txt").writeText("before\n")
        assertEquals(0, fixture.run("next", fixture.changeId.value).exitCode)
        fixture.root.resolve("tracked.txt").writeText("after\n")
        val resultFile = writeResult(fixture, RoleResultStatus.BLOCKED, listOf("Need a decision"))

        val response = fixture.run(
            "--format",
            "json",
            "submit",
            "exec-0001",
            fixture.root.relativize(resultFile).toString(),
        ).jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":true,"outcome":{"type":"ACCEPTED","executionId":"exec-0001","resultHash":"${sha256(Files.readAllBytes(resultFile))}","gate":{"id":"project-context-valid","decision":"BLOCKED","reasons":["ROLE_NOT_COMPLETED","STALE_REPOSITORY","UNRESOLVED_USER_INTENT"]}}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON doctor reports only portable stable integration diagnostics without mutation`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val before = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "doctor").jsonResponse()

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"doctor","ok":true,"outcome":{"type":"DOCTOR","integrationFormatVersion":1,"generatorVersion":"1","harnessCommandStatus":"MISSING_FROM_PATH","providers":[{"id":"claude-code","configured":true,"detectionStatus":"AVAILABLE","version":"1.2.3"},{"id":"qwen-code","configured":true,"detectionStatus":"AVAILABLE","version":"1.2.3"}],"drift":[],"correctiveCommand":"sdd init --check"}}
                """,
            ),
            response,
        )
        assertFalse(response.toString().contains(fixture.root.toString()))
        assertEquals(before, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON doctor excludes raw successful probe output from provider diagnostics`() {
        val executablePathMarker = "/private/agent-bin/fixture"
        val secretMarker = "token=not-for-diagnostics"
        val rawProbeOutput = """
            fixture 1.2.3
            $executablePathMarker
            provider startup noise
            $secretMarker
        """.trimIndent() + "\n"
        val fixture = CliTestFixture.create(detectedAgentVersionOutput = rawProbeOutput)
        assertEquals(0, fixture.run("init").exitCode)

        val response = fixture.run("--format", "json", "doctor").jsonResponse()
        val providers = response.getValue("outcome") as JsonObject
        val version = ((providers.getValue("providers") as kotlinx.serialization.json.JsonArray)[0] as JsonObject)
            .getValue("version")
            .toString()

        assertEquals("\"1.2.3\"", version)
        assertFalse(response.toString().contains("fixture"), response.toString())
        assertFalse(response.toString().contains(executablePathMarker), response.toString())
        assertFalse(response.toString().contains(secretMarker), response.toString())
    }

    @Test
    fun `JSON doctor reports a blank manifest provider id as one portable data failure without mutation`() {
        val fixture = CliTestFixture.create()
        assertEquals(0, fixture.run("init").exitCode)
        val manifest = fixture.root.resolve(".sdd/agent-integration.json")
        Files.writeString(
            manifest,
            Files.readString(manifest).replace("\"id\": \"claude-code\"", "\"id\": \"   \""),
        )
        val beforeDoctor = snapshotRepository(fixture.root)

        val response = fixture.run("--format", "json", "doctor").jsonResponse(expectedExitCode = 1)

        assertEquals(1, response.getValue("formatVersion").toString().toInt())
        assertEquals("\"doctor\"", response.getValue("command").toString())
        assertEquals("false", response.getValue("ok").toString())
        val failure = response.getValue("failure") as JsonObject
        assertEquals("\"INTEGRATION_DATA_INVALID\"", failure.getValue("code").toString())
        assertFalse(response.toString().contains("   "))
        assertFalse(response.toString().contains("Exception"))
        assertEquals(beforeDoctor, snapshotRepository(fixture.root))
    }

    @Test
    fun `JSON doctor redacts raw invalid manifest paths from data failures`() {
        val marker = "credential-marker-should-not-escape"
        listOf(
            "./$marker/skill.md",
            ".sdd/skills/../../$marker/skill.md",
        ).forEach { rawPath ->
            val fixture = CliTestFixture.create()
            assertEquals(0, fixture.run("init").exitCode)
            val manifest = fixture.root.resolve(".sdd/agent-integration.json")
            Files.writeString(
                manifest,
                Files.readString(manifest).replaceFirst(".sdd/skills/sdd-feature.md", rawPath),
            )
            val beforeDoctor = snapshotRepository(fixture.root)

            val response = fixture.run("--format", "json", "doctor").jsonResponse(expectedExitCode = 1)

            val failure = response.getValue("failure") as JsonObject
            assertEquals("\"INTEGRATION_DATA_INVALID\"", failure.getValue("code").toString())
            assertFalse(response.toString().contains(rawPath), response.toString())
            assertFalse(response.toString().contains(marker), response.toString())
            assertFalse(response.toString().contains(fixture.root.toString()), response.toString())
            assertFalse(response.toString().contains("Exception"), response.toString())
            assertFalse(Regex("""\bat\s+\S+\(""").containsMatchIn(response.toString()), response.toString())
            assertEquals(beforeDoctor, snapshotRepository(fixture.root))
        }
    }

    @Test
    fun `JSON next serializes a missing OpenSpec change as a domain failure`() {
        val fixture = CliTestFixture.create()
        fixture.proposal.deleteExisting()
        fixture.proposal.parent.deleteExisting()

        val response = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse(expectedExitCode = 1)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"next","ok":false,"failure":{"code":"CHANGE_NOT_FOUND","message":"OpenSpec change 'sample-change' was not found"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON submit serializes an invalid execution identifier as a domain failure`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "submit", "../../outside", "result.json")
            .jsonResponse(expectedExitCode = 1)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"submit","ok":false,"failure":{"code":"INVALID_IDENTIFIER","message":"Invalid runtime identifier: ../../outside"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON status usage is a machine-readable usage failure`() {
        val fixture = CliTestFixture.create()

        val response = fixture.run("--format", "json", "status").jsonResponse(expectedExitCode = 2)

        assertEquals(
            jsonObject(
                """
                {"formatVersion":1,"command":"status","ok":false,"failure":{"code":"USAGE_ERROR","message":"Usage: sdd status <change-id>"}}
                """,
            ),
            response,
        )
    }

    @Test
    fun `JSON init variants are rejected as non-protocol usage without mutation`() {
        listOf(
            listOf("init"),
            listOf("init", "--check"),
            listOf("init", "--force"),
        ).forEach { initArguments ->
            val fixture = CliTestFixture.create()
            val before = snapshotRepository(fixture.root)

            val response = fixture.run("--format", "json", *initArguments.toTypedArray())
                .jsonResponse(expectedExitCode = 2)

            assertEquals("1", response.getValue("formatVersion").toString())
            assertEquals("\"init\"", response.getValue("command").toString())
            assertEquals("false", response.getValue("ok").toString())
            val failure = response.getValue("failure") as JsonObject
            assertEquals("\"USAGE_ERROR\"", failure.getValue("code").toString())
            assertTrue(failure.getValue("message").toString().contains("--format json"))
            assertEquals(before, snapshotRepository(fixture.root))
        }
    }

    @Test
    fun `unsupported output formats retain the existing human usage route`() {
        val fixture = CliTestFixture.create()

        val result = fixture.run("--format", "yaml", "status", fixture.changeId.value)

        assertEquals(2, result.exitCode)
        assertEquals("", result.output)
        assertEquals(
            "Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>\n",
            result.error,
        )
    }

    @Test
    fun `generated native skill requires rejection of unknown JSON response versions`() {
        val contract = SddFeatureContract.render().content.decodeToString()

        assertTrue(contract.contains("- An unsupported response format version."), contract)
    }

    private fun CliRun.jsonResponse(expectedExitCode: Int = 0): JsonObject {
        assertEquals(expectedExitCode, exitCode)
        assertEquals("", error)
        assertTrue(output.endsWith("\n"), "JSON response must terminate with one newline: $output")
        assertFalse(output.endsWith("\n\n"), "JSON response must have exactly one trailing newline: $output")
        assertFalse(output.endsWith("\r\n"), "JSON response must use a normalized newline: $output")
        return assertNotNull(
            runCatching { Json.parseToJsonElement(output.dropLast(1)) as? JsonObject }.getOrNull(),
            "stdout must contain one JSON object: $output",
        )
    }

    private fun jsonObject(source: String): JsonObject =
        Json.parseToJsonElement(source.trim()) as JsonObject

    private fun writeResult(
        fixture: CliTestFixture,
        status: RoleResultStatus,
        userIntentGaps: List<String> = emptyList(),
    ): Path {
        val gaps = userIntentGaps.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val result = fixture.root.resolve(".sdd/runtime/executions/exec-0001/submitted.json")
        result.parent.createDirectories()
        result.writeText(
            """{"executionId":"exec-0001","status":"${status.name}","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":$gaps}""",
        )
        return result
    }

    private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun snapshotRepository(root: Path): List<RepositoryEntry> {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        return Files.walk(root).use { entries ->
            entries
                .filter { it != root }
                .map { path ->
                    val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    RepositoryEntry(
                        relativePath = root.relativize(path).toString(),
                        kind = when {
                            attributes.isSymbolicLink -> "SYMLINK"
                            attributes.isDirectory -> "DIRECTORY"
                            attributes.isRegularFile -> "REGULAR"
                            else -> "OTHER"
                        },
                        bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                        symlinkTarget = if (attributes.isSymbolicLink) Files.readSymbolicLink(path).toString() else null,
                        modifiedMillis = attributes.lastModifiedTime().toMillis(),
                    )
                }
                .toList()
                .sortedBy(RepositoryEntry::relativePath)
        }
    }

    private data class RepositoryEntry(
        val relativePath: String,
        val kind: String,
        val bytes: List<Byte>?,
        val symlinkTarget: String?,
        val modifiedMillis: Long,
    )
}

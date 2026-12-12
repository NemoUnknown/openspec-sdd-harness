package dev.sdd.harness.openspec

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProcessOpenSpecCliTest {
    private val root = createTempDirectory("openspec-cli")
    private val change = ChangeId("add-cache")
    private val proposal = AuthoringArtifactId("proposal")
    private val statusJson = """{"changeName":"add-cache","schemaName":"spec-driven","artifacts":[{"id":"proposal","status":"done","requires":[]},{"id":"specs","status":"ready","requires":["proposal"]}]}"""
    private val schemasJson = """[{"name":"spec-driven","description":"fixture","artifacts":["proposal","specs"]}]"""
    private val instructionsJson = """{"changeName":"add-cache","schemaName":"spec-driven","artifactId":"proposal","changeDir":"openspec/changes/add-cache","outputPath":"specs/**/*.md","instruction":"Write a proposal","template":"# Why","dependencies":[{"id":"specs","path":"specs/auth/spec.md","done":true}]}"""

    private fun applyJson(state: String = "ready", done: Boolean = false): String =
        """{"changeName":"add-cache","changeDir":"$root/openspec/changes/add-cache","schemaName":"spec-driven","contextFiles":{"proposal":["$root/openspec/changes/add-cache/proposal.md"]},"progress":{"total":2,"complete":${if (done) 2 else 0},"remaining":${if (done) 0 else 2}},"tasks":[{"id":"1","description":"1.1 Add test","done":$done},{"id":"2","description":"1.2 Implement","done":$done}],"taskTrackingConfigured":true,"state":"$state","missingArtifacts":[],"missingPrerequisites":[],"instruction":"Work through pending tasks"}"""

    @Test fun `apply instructions return ordered normalized tasks with contained context`() {
        val changeRoot = root.resolve("openspec/changes/add-cache").createDirectories()
        Files.writeString(changeRoot.resolve("proposal.md"), "# Proposal\n")
        val runner = RecordingRunner.completed(0, applyJson())

        val result = success(ProcessOpenSpecCli(runner).applyInstructions(root, change))

        assertEquals(listOf("instructions", "apply", "--change", "add-cache", "--json"), runner.arguments.single())
        assertEquals(change, result.changeId)
        assertEquals("spec-driven", result.schemaName)
        assertEquals(OpenSpecApplyState.READY, result.state)
        assertEquals(OpenSpecApplyProgress(2, 0, 2), result.progress)
        assertEquals(listOf("1", "2"), result.tasks.map { it.id })
        assertEquals(listOf("1.1 Add test", "1.2 Implement"), result.tasks.map { it.description })
        assertEquals(listOf(Path.of("proposal.md")), result.contextFiles.getValue(proposal))
        assertTrue(result.taskTrackingConfigured)
    }

    @Test fun `apply instructions distinguish blocked and all done`() {
        val blocked = """{"changeName":"add-cache","changeDir":"$root/openspec/changes/add-cache","schemaName":"spec-driven","contextFiles":{},"progress":{"total":0,"complete":0,"remaining":0},"tasks":[],"taskTrackingConfigured":true,"state":"blocked","missingArtifacts":["tasks"],"missingPrerequisites":["proposal","specs","design","tasks"],"instruction":"Missing tasks"}"""
        val blockedResult = success(ProcessOpenSpecCli(RecordingRunner.completed(0, blocked)).applyInstructions(root, change))
        assertEquals(OpenSpecApplyState.BLOCKED, blockedResult.state)
        assertEquals(listOf(AuthoringArtifactId("tasks")), blockedResult.missingArtifacts)
        assertEquals(listOf("proposal", "specs", "design", "tasks"), blockedResult.missingPrerequisites.map { it.value })

        val changeRoot = root.resolve("openspec/changes/add-cache").createDirectories()
        Files.writeString(changeRoot.resolve("proposal.md"), "# Proposal\n")
        val finished = success(ProcessOpenSpecCli(RecordingRunner.completed(0, applyJson("all_done", true))).applyInstructions(root, change))
        assertEquals(OpenSpecApplyState.ALL_DONE, finished.state)
        assertEquals(OpenSpecApplyProgress(2, 2, 0), finished.progress)
        assertTrue(finished.tasks.all { it.done })
        val withoutMissingFields = applyJson().replace(",\"missingArtifacts\":[],\"missingPrerequisites\":[]", "")
        assertEquals(OpenSpecApplyState.READY,
            success(ProcessOpenSpecCli(RecordingRunner.completed(0, withoutMissingFields)).applyInstructions(root, change)).state)
    }

    @Test fun `apply instructions reject malformed task progress state and paths`() {
        val changeRoot = root.resolve("openspec/changes/add-cache").createDirectories()
        Files.writeString(changeRoot.resolve("proposal.md"), "# Proposal\n")
        val valid = applyJson()
        val invalid = listOf(
            valid.replace("\"changeName\":\"add-cache\"", "\"changeName\":\"other\""),
            valid.replace("\"schemaName\":\"spec-driven\"", "\"schemaName\":\"../bad\""),
            valid.replace("\"id\":\"2\"", "\"id\":\"1\""),
            valid.replace("\"complete\":0", "\"complete\":1"),
            valid.replace("\"remaining\":2", "\"remaining\":1"),
            valid.replace("\"done\":false", "\"done\":\"false\""),
            valid.replace("\"state\":\"ready\"", "\"state\":\"all_done\""),
            valid.replace("\"description\":\"1.1 Add test\"", "\"description\":\"\""),
            valid.replace("\"taskTrackingConfigured\":true", "\"taskTrackingConfigured\":\"true\""),
            valid.replace("proposal.md", "../proposal.md"),
            valid.replace("\"state\":\"ready\"", "\"state\":\"unknown\""),
            valid.replace("\"changeName\":", "\"changeName\":\"add-cache\",\"changeName\":"),
            valid.dropLast(1),
        )
        invalid.forEach { assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(RecordingRunner.completed(0, it)).applyInstructions(root, change)) }
        val outside = createTempDirectory("openspec-apply-outside")
        Files.delete(changeRoot.resolve("proposal.md"))
        Files.createSymbolicLink(changeRoot.resolve("proposal.md"), Files.writeString(outside.resolve("secret.md"), "outside"))
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(RecordingRunner.completed(0, valid)).applyInstructions(root, change))
    }

    @Test fun `apply instructions reject invalid input and failed commands without leaking output`() {
        val runner = RecordingRunner(emptyList())
        assertCode(FailureCode.INVALID_IDENTIFIER, ProcessOpenSpecCli(runner).applyInstructions(root, ChangeId("../bad")))
        assertTrue(runner.arguments.isEmpty())
        val failure = ProcessOpenSpecCli(RecordingRunner.completed(1, "secret data")).applyInstructions(root, change) as SddResult.Failure
        assertEquals(FailureCode.OPENSPEC_COMMAND_FAILED, failure.failure.code)
        assertFalse(failure.failure.message.contains("secret data"))
    }

    @Test fun `apply instructions reject a change root symlink outside the repository`() {
        val outside = createTempDirectory("openspec-apply-external-change")
        Files.writeString(outside.resolve("proposal.md"), "# Outside\n")
        root.resolve("openspec/changes").createDirectories()
        Files.createSymbolicLink(root.resolve("openspec/changes/add-cache"), outside)

        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(RecordingRunner.completed(0, applyJson())).applyInstructions(root, change))
    }

    // Break: changing vectors, cwd normalization, graph decoding or enum mapping.
    @Test fun `status decodes one bounded JSON document without a shell`() {
        val runner = RecordingRunner.completed(0, statusJson)
        val status = success(ProcessOpenSpecCli(runner).status(root.resolve("."), change))
        assertEquals(listOf("status", "--change", "add-cache", "--json"), runner.arguments.single())
        assertEquals(root.toAbsolutePath().normalize(), runner.roots.single())
        assertEquals(listOf("proposal", "specs"), status.artifacts.map { it.id.value })
        assertEquals(OpenSpecArtifactState.COMPLETE, status.artifacts[0].state)
        assertEquals(OpenSpecArtifactState.READY, status.artifacts[1].state)
        assertEquals(setOf(proposal), status.artifacts[1].requires)
        assertEquals(change, status.changeId)
        assertEquals("spec-driven", status.schemaName)
    }

    // Break: executing the wrong create vector or persisting an absolute returned root.
    @Test fun `new change normalizes a contained absolute root`() {
        val runner = RecordingRunner.completed(0, """{"changeName":"add-cache","schemaName":"spec-driven","changeDir":"$root/openspec/changes/add-cache"}""")
        val created = success(ProcessOpenSpecCli(runner).createChange(root, change, "spec-driven"))
        assertEquals(listOf("new", "change", "add-cache", "--schema", "spec-driven", "--json"), runner.arguments.single())
        assertEquals(CreatedOpenSpecChange(change, "spec-driven", Path.of("openspec/changes/add-cache")), created)
    }

    // Break: losing generated glob semantics or dependency files.
    @Test fun `instructions normalize targets and dependency inputs`() {
        val runner = RecordingRunner.completed(0, instructionsJson)
        val result = success(ProcessOpenSpecCli(runner).instructions(root, change, proposal))
        assertEquals(listOf("instructions", "proposal", "--change", "add-cache", "--json"), runner.arguments.single())
        assertEquals(listOf(GeneratedTarget("specs/**/*.md", true)), result.generatedTargets)
        assertEquals(listOf(Path.of("specs/auth/spec.md")), result.dependencyFiles)
        assertEquals("Write a proposal", result.instruction)
        assertEquals("# Why", result.template)
        assertEquals(proposal, result.artifactId)
    }

    // Break: accepting schema records without artifact identities.
    @Test fun `schemas discovers artifact identifiers`() {
        val runner = RecordingRunner.completed(0, schemasJson)
        assertEquals(listOf(OpenSpecSchema("spec-driven", listOf(proposal, AuthoringArtifactId("specs")))), success(ProcessOpenSpecCli(runner).schemas(root)))
        assertEquals(listOf("schemas", "--json"), runner.arguments.single())
    }

    // Break: running broad validation or discarding structured invalid results.
    @Test fun `validation is targeted strict and preserves structured issues`() {
        val runner = RecordingRunner.completed(0, """{"valid":false,"issues":[{"severity":"ERROR","path":"proposal.md","message":"Missing Why"}]}""")
        val result = success(ProcessOpenSpecCli(runner).validate(root, change))
        assertEquals(listOf("validate", "add-cache", "--type", "change", "--strict", "--json"), runner.arguments.single())
        assertFalse(result.valid)
        assertEquals(listOf(OpenSpecIssue("ERROR", "proposal.md", "Missing Why")), result.issues)
    }

    // Break: creating changes during capability probes or failing to require every flag.
    @Test fun `capabilities only probes schemas and read only help`() {
        val runner = RecordingRunner(listOf(schemasJson, "--schema --json", "--change --json", "--change --json", "--type --strict --json"))
        assertEquals(setOf("schemas", "new change", "status", "instructions", "validate"), success(ProcessOpenSpecCli(runner).capabilities(root)).commands)
        assertEquals(listOf(listOf("schemas", "--json"), listOf("new", "change", "--help"), listOf("status", "--help"), listOf("instructions", "--help"), listOf("validate", "--help")), runner.arguments)
        assertEquals(1, runner.deadlines.distinct().size)
        assertFalse(Files.exists(root.resolve("openspec")))
    }

    @Test fun `capabilities rejects missing flags and flag prefixes`() {
        for (help in listOf("--schema", "--schema --json-extra")) {
            assertCode(FailureCode.OPENSPEC_CLI_INCOMPATIBLE, ProcessOpenSpecCli(RecordingRunner(listOf(schemasJson, help))).capabilities(root))
        }
    }

    // Break: silently coercing malformed, duplicate or inconsistent graph data.
    @Test fun `status rejects invalid required fields duplicates identities states and graphs`() {
        val invalid = listOf(
            "{}", statusJson + statusJson, statusJson.dropLast(1),
            statusJson.replace("\"changeName\":", "\"changeName\":\"add-cache\",\"changeName\":"),
            statusJson.replace("\"changeName\":", "\"change\\u004eame\":\"add-cache\",\"changeName\":"),
            statusJson.replace("add-cache", "wrong-change"),
            statusJson.replace("spec-driven", "../schema"),
            statusJson.replace("\"done\"", "\"unknown\""),
            statusJson.replace("\"requires\":[]", "\"requires\":null"),
            statusJson.replace("\"id\":\"specs\"", "\"id\":\"proposal\""),
            statusJson.replace("[\"proposal\"]", "[\"absent\"]"),
            statusJson.replace("[\"proposal\"]", "[\"proposal\",\"proposal\"]"),
            statusJson.replace("\"requires\":[]", "\"requires\":[\"specs\"]"),
            statusJson.replace("\"done\"", "true"),
            statusJson.replace("\"proposal\"", "\"\\ud800\""),
            statusJson.replace("\"requires\":[]", "\"requires\":[],\"future\":{\"x\":1,\"x\":2}"),
        )
        invalid.forEach { assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, it)).status(root, change)) }
    }

    @Test fun `status tolerates unknown fields and maps remaining valid states`() {
        val json = statusJson.replace("\"done\"", "\"skipped\"").replace("\"ready\"", "\"blocked\"").replace("\"requires\":[]", "\"requires\":[],\"future\":{\"nested\":[1,true,null]}")
        assertEquals(listOf(OpenSpecArtifactState.SKIPPED, OpenSpecArtifactState.BLOCKED), success(ProcessOpenSpecCli(RecordingRunner.completed(0, json)).status(root, change)).artifacts.map { it.state })
    }

    // Break: responses redirecting to another change, schema or artifact.
    @Test fun `returned roots and identities cannot select another change`() {
        for (path in listOf("/tmp/outside", "../outside", "openspec/changes/other")) {
            val json = """{"changeName":"add-cache","schemaName":"spec-driven","changeDir":"$path"}"""
            assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, json)).createChange(root, change, "spec-driven"))
        }
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, instructionsJson.replace("\"artifactId\":\"proposal\"", "\"artifactId\":\"specs\""))).instructions(root, change, proposal))
        assertCode(
            FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(
                RecordingRunner.completed(
                    0,
                    """{"changeName":"add-cache","schemaName":"other","changeDir":"openspec/changes/add-cache"}""",
                ),
            ).createChange(root, change, "spec-driven"),
        )
    }

    // Break: normalizing an untrusted change root with `..` before checking containment.
    @Test fun `returned change roots reject lexical traversal even when it resolves to the expected path`() {
        val traversing = "openspec/changes/add-cache/../add-cache"
        val created = """{"changeName":"add-cache","schemaName":"spec-driven","changeDir":"$traversing"}"""
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(RecordingRunner.completed(0, created)).createChange(root, change, "spec-driven"))
        val instructions = instructionsJson.replace("openspec/changes/add-cache", traversing)
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID,
            ProcessOpenSpecCli(RecordingRunner.completed(0, instructions)).instructions(root, change, proposal))
    }

    // Break: accepting traversal, alternate roots, hidden runtime or symlink targets.
    @Test fun `instructions rejects escaping generated and dependency paths`() {
        for (path in listOf("../outside.md", "/tmp/outside.md", "specs/../../outside.md", "C:/outside.md", "specs\\\\outside.md", ".sdd/runtime/x", "specs/.hidden/x")) {
            for (json in listOf(instructionsJson.replace("specs/**/*.md", path), instructionsJson.replace("specs/auth/spec.md", path))) {
                assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, json)).instructions(root, change, proposal))
            }
        }
        val changeRoot = root.resolve("openspec/changes/add-cache").createDirectories()
        Files.createSymbolicLink(changeRoot.resolve("specs"), createTempDirectory("openspec-outside"))
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, instructionsJson)).instructions(root, change, proposal))
    }

    @Test fun `schemas rejects duplicates and incomplete schema records`() {
        for (json in listOf("{}", "[{}]", schemasJson.replace("\"proposal\",\"specs\"", "\"proposal\",\"proposal\""), "[" + schemasJson.drop(1).dropLast(1) + "," + schemasJson.drop(1).dropLast(1) + "]")) {
            assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, json)).schemas(root))
        }
    }

    @Test fun `validation rejects missing fields invalid severity and escaping issue paths`() {
        for (json in listOf("{}", """{"valid":"true","issues":[]}""", """{"valid":true,"issues":[{"severity":"UNKNOWN","message":"x"}]}""", """{"valid":false,"issues":[{"severity":"ERROR","path":"../secret","message":"x"}]}""")) {
            assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, ProcessOpenSpecCli(RecordingRunner.completed(0, json)).validate(root, change))
        }
    }

    // Break: allowing caller identifiers to become options or paths before executing.
    @Test fun `invalid caller identities never launch a process`() {
        val runner = RecordingRunner(emptyList())
        val cli = ProcessOpenSpecCli(runner)
        assertCode(FailureCode.INVALID_IDENTIFIER, cli.status(root, ChangeId("../outside")))
        assertCode(FailureCode.INVALID_IDENTIFIER, cli.createChange(root, change, "--schema"))
        assertCode(FailureCode.INVALID_IDENTIFIER, cli.instructions(root, change, AuthoringArtifactId("--help")))
        assertTrue(runner.arguments.isEmpty())
    }

    // Break: throwing or disclosing local paths on lookup failure.
    @Test fun `missing executable returns a redacted typed failure`() {
        assertCode(FailureCode.OPENSPEC_CLI_NOT_FOUND, ProcessOpenSpecCli(BoundedOpenSpecRunner(path = "")).status(root, change))
    }

    // Break: bypassing the real process boundary or decoding invalid UTF-8 permissively.
    @Test fun `real process returns decoded status`() {
        assertEquals(change, success(real("json", statusJson).status(root, change)).changeId)
    }

    @Test fun `real process rejects invalid utf8 on either stream`() {
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, real("invalid-utf8").status(root, change))
        assertCode(FailureCode.OPENSPEC_OUTPUT_INVALID, real("invalid-stderr", statusJson).status(root, change))
    }

    @Test fun `real nonzero exit does not expose process content`() {
        val failure = real("nonzero").status(root, change) as SddResult.Failure
        assertEquals(FailureCode.OPENSPEC_COMMAND_FAILED, failure.failure.code)
        for (secret in listOf("SECRET", "/private", "TOKEN", root.toString(), System.getProperty("java.home"))) assertFalse(failure.failure.message.contains(secret))
    }

    // Break: truncating as success, deadlocking full pipes or applying a shared stream cap.
    @Test fun `each real stream rejects the byte above one MiB`() {
        for (mode in listOf("stdout-limit", "stderr-limit", "both-limit")) {
            assertCode(FailureCode.OPENSPEC_OUTPUT_TOO_LARGE, real(mode, "1048577").status(root, change))
        }
    }

    @Test fun `one MiB per real stream is allowed`() {
        val output = success(realRunner("both-limit", "1048576").run(root, listOf("schemas", "--json"), System.nanoTime() + 10_000_000_000L))
        assertEquals(1048576, output.stdout.size)
        assertEquals(1048576, output.stderr.size)
    }

    // Break: resetting deadlines after parent exit or leaving descendants alive.
    @Test fun `ten second deadline kills a running process and descendants`() = assertTimeout("sleep")
    @Test fun `descendant held output uses the same ten second deadline`() = assertTimeout("held-output")

    private fun assertTimeout(mode: String) {
        val parentPid = root.resolve("parent.pid")
        val childPid = root.resolve("child.pid")
        val start = System.nanoTime()
        try {
            assertCode(FailureCode.OPENSPEC_COMMAND_TIMEOUT, real(mode, parentPid.toString(), childPid.toString()).status(root, change))
            val elapsed = (System.nanoTime() - start) / 1_000_000
            assertTrue(elapsed in 9_000..13_000, "elapsed milliseconds: $elapsed")
            for (file in listOf(parentPid, childPid)) {
                val pid = file.readText().toLong()
                val deadline = System.nanoTime() + 1_000_000_000
                while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false) && System.nanoTime() < deadline) Thread.sleep(10)
                assertFalse(ProcessHandle.of(pid).map { it.isAlive }.orElse(false), "fixture process remained alive")
            }
        } finally {
            for (file in listOf(parentPid, childPid)) if (Files.exists(file)) ProcessHandle.of(file.readText().toLong()).ifPresent { it.destroyForcibly() }
        }
    }

    private fun real(vararg fixtureArgs: String) = ProcessOpenSpecCli(realRunner(*fixtureArgs))
    private fun realRunner(vararg fixtureArgs: String) = BoundedOpenSpecRunner(
        launch = { _, directory, _ -> ProcessBuilder(OpenSpecFixtureMain.javaCommand() + fixtureArgs).directory(directory.toFile()).start() },
    )

    private fun <T> success(result: SddResult<T>): T = (result as SddResult.Success).value
    private fun assertCode(expected: FailureCode, result: SddResult<*>) = assertEquals(expected, (result as SddResult.Failure).failure.code)
}

/** Substitutes only the unavailable CLI, recording adapter-built vectors and deadlines. */
private class RecordingRunner(private val responses: List<String>, private val exit: Int = 0) : OpenSpecProcessRunner {
    val arguments = mutableListOf<List<String>>()
    val roots = mutableListOf<Path>()
    val deadlines = mutableListOf<Long>()
    override fun run(root: Path, arguments: List<String>, deadlineNanos: Long): SddResult<OpenSpecProcessOutput> {
        this.arguments += arguments
        roots += listOf(root)
        deadlines += deadlineNanos
        return SddResult.Success(OpenSpecProcessOutput(exit, responses[this.arguments.lastIndex].toByteArray(), byteArrayOf()))
    }
    companion object {
        fun completed(exit: Int, stdout: String) = RecordingRunner(listOf(stdout), exit)
    }
}

package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.AuthoringExecutionContract
import dev.sdd.harness.agent.AuthoringExecutionKind
import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.ArtifactHash
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ExecutionId
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class AuthoringResultValidatorTest {
    @Test
    fun `accepts a contained write and decodes a typed result without changing candidates`() {
        val directory = fixture()
        val result = validator(directory).validate(envelope())
        val validated = (result as SddResult.Success).value
        assertEquals(ExecutionId("exec-1"), validated.executionId)
        assertEquals(RoleResultStatus.COMPLETED, validated.status)
        val parsed = (validator(directory).decode(envelope()) as SddResult.Success).value
        assertEquals(Path.of("proposal.md"), parsed.operations.single().target)
        assertEquals(Path.of("candidate/proposal.md"), parsed.operations.single().candidate)
        assertEquals("proposal", parsed.artifactIds.single().value)
        assertEquals("proposal\n", Files.readString(directory.resolve("candidate/proposal.md")))
    }

    @Test
    fun `rejects unsupported envelopes and mismatched identity`() {
        val directory = fixture()
        listOf(
            envelope().decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":2"),
            envelope().decodeToString().replace("\"formatVersion\":1", "\"formatVersion\":\"1\""),
            envelope().decodeToString().replace("exec-1", "other"),
            envelope().decodeToString().replace("[\"proposal\"]", "[\"design\"]"),
            envelope().decodeToString().replace("COMPLETED", "DONE"),
            envelope().decodeToString().replace("\"summary\":\"done\"", "\"summary\":\"done\",\"extra\":true"),
            envelope().decodeToString().replace("\"path\":\"proposal.md\"", "\"path\":\"proposal.md\",\"extra\":true"),
        ).forEach { assertInvalid(validator(directory).validate(it.encodeToByteArray())) }
    }

    @Test
    fun `rejects traversal absolute paths duplicate targets missing candidates and undeclared writes`() {
        val directory = fixture()
        listOf(
            write("../proposal.md"), write("/proposal.md"), write("C:/proposal.md"),
            write("proposal.md", "../outside.md"), write("proposal.md", "candidate/../proposal.md"),
            write("proposal.md", "candidate/missing.md"), write("design.md"),
            "${write()},${write()}",
            "{\"type\":\"DELETE\",\"path\":\"proposal.md\"}",
            "{\"type\":\"DELETE\",\"path\":\"proposal.md\",\"candidate\":\"candidate/proposal.md\"}",
        ).forEach { assertInvalid(validator(directory).validate(envelope(operations = it))) }
    }

    @Test
    fun `accepts only previously owned deletes and declared glob writes`() {
        val directory = fixture()
        val delete = "{\"type\":\"DELETE\",\"path\":\"proposal.md\"}"
        assertEquals(true, validator(directory, setOf("proposal.md")).validate(envelope(operations = delete)) is SddResult.Success)
        directory.resolve("candidate/specs/auth").createDirectories().resolve("spec.md").writeText("spec")
        val contract = contract.copy(targets = listOf(GeneratedTarget("specs/**/spec.md", true)))
        val validator = AuthoringResultValidator(ExecutionId("exec-1"), contract, directory)
        assertEquals(true, validator.validate(envelope(operations = write("specs/auth/spec.md", "candidate/specs/auth/spec.md"))) is SddResult.Success)
        assertInvalid(validator.validate(envelope(operations = write("specs/auth/design.md", "candidate/specs/auth/spec.md"))))
    }

    @Test
    fun `rejects symlink candidates including links to contained files`() {
        listOf(false, true).forEach { ancestor ->
            val directory = fixture()
            val outside = createTempDirectory("sdd-authoring-outside").resolve("proposal.md").also { it.writeText("outside") }
            val candidate = if (ancestor) {
                Files.createSymbolicLink(directory.resolve("candidate/link"), outside.parent)
                "candidate/link/proposal.md"
            } else {
                Files.createSymbolicLink(directory.resolve("candidate/link.md"), directory.resolve("candidate/proposal.md"))
                "candidate/link.md"
            }
            assertInvalid(validator(directory).validate(envelope(operations = write(candidate = candidate))))
        }
    }

    @Test
    fun `enforces file aggregate and operation limits`() {
        val directory = fixture()
        Files.write(directory.resolve("candidate/proposal.md"), ByteArray(1_048_577))
        assertInvalid(validator(directory).validate(envelope()))
        val files = (1..5).map { index ->
            directory.resolve("candidate/$index.md").also { Files.write(it, ByteArray(1_048_576)) }
            write("$index.md", "candidate/$index.md")
        }
        val validator = AuthoringResultValidator(ExecutionId("exec-1"), contract.copy(targets = listOf(GeneratedTarget("*.md", true))), directory)
        assertInvalid(validator.validate(envelope(operations = files.joinToString(","))))
        assertInvalid(validator.validate(envelope(operations = List(129) { write("$it.md", "candidate/1.md") }.joinToString(","))))
    }

    @Test
    fun `questions require unique typed IDs a user input status and at most 32 entries`() {
        val directory = fixture()
        val question = """{"id":"q1","text":"Which mode?","rationale":"Changes behavior","options":["A","B"],"allowsFreeForm":false}"""
        val valid = envelope(status = "NEEDS_USER_INPUT", operations = "", questions = question)
        assertEquals(true, validator(directory).validate(valid) is SddResult.Success)
        assertEquals("q1", (validator(directory).decode(valid) as SddResult.Success).value.questions.single().id)
        listOf(
            envelope(questions = question),
            envelope(status = "NEEDS_USER_INPUT", operations = ""),
            envelope(status = "NEEDS_USER_INPUT", operations = "", questions = "$question,$question"),
            envelope(status = "NEEDS_USER_INPUT", operations = "", questions = List(33) { question.replace("q1", "q$it") }.joinToString(",")),
            envelope(status = "NEEDS_USER_INPUT", operations = "", questions = question.replace("false", "\"false\"")),
        ).forEach { assertInvalid(validator(directory).validate(it)) }
    }

    @Test
    fun `project explorer validator preserves existing structure and gap semantics`() {
        val validator = ProjectExplorerResultValidator()
        val bytes = """{"executionId":"exec-1","status":"COMPLETED","project":{},"dependencies":[],"conventions":[],"analogousImplementations":[],"reuseCandidates":[],"userIntentGaps":["gap"]}""".encodeToByteArray()
        assertEquals(mapOf("userIntentGapCount" to "1"), (validator.validate(bytes) as SddResult.Success).value.attributes)
        assertInvalid(validator.validate(bytes.decodeToString().replace("\"project\":{}", "\"project\":[]").encodeToByteArray()))
        assertInvalid(validator.validate(bytes.decodeToString().replace("COMPLETED", "DONE").encodeToByteArray()))
    }

    private fun fixture(): Path = createTempDirectory("sdd-authoring-result").also {
        it.resolve("candidate").createDirectories().resolve("proposal.md").writeText("proposal\n")
    }

    private fun validator(directory: Path, previous: Set<String> = emptySet()) =
        AuthoringResultValidator(ExecutionId("exec-1"), contract, directory, previous)

    private fun envelope(status: String = "COMPLETED", operations: String = write(), questions: String = ""): ByteArray =
        """{"formatVersion":1,"executionId":"exec-1","status":"$status","artifactIds":["proposal"],"operations":[$operations],"questions":[$questions],"summary":"done"}""".encodeToByteArray()

    private fun write(path: String = "proposal.md", candidate: String = "candidate/proposal.md") =
        """{"type":"WRITE","path":"$path","candidate":"$candidate"}"""

    private fun assertInvalid(result: SddResult<*>) =
        assertEquals(FailureCode.ROLE_OUTPUT_INVALID, (result as SddResult.Failure).failure.code)

    private val contract = AuthoringExecutionContract(AuthoringExecutionKind.ARTIFACT,
        listOf(AuthoringArtifactId("proposal")), 1, ArtifactHash("a".repeat(64)), ArtifactHash("b".repeat(64)),
        listOf(GeneratedTarget("proposal.md", false)))
}

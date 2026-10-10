package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.AuthoringExecutionContract
import dev.sdd.harness.agent.AuthoringExecutionKind
import dev.sdd.harness.agent.RoleResultStatus
import dev.sdd.harness.agent.RoleResultValidator
import dev.sdd.harness.agent.ValidatedRoleResult
import dev.sdd.harness.cli.runtime.AuthoringQuestionJson
import dev.sdd.harness.core.authoring.AuthoringQuestion
import dev.sdd.harness.core.error.FailureCode
import dev.sdd.harness.core.error.SddFailure
import dev.sdd.harness.core.error.SddResult
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ExecutionId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

internal enum class CandidateOperationType { WRITE, DELETE }
internal data class CandidateOperation(val type: CandidateOperationType, val target: Path, val candidate: Path?)
internal data class ParsedAuthoringResult(
    val executionId: ExecutionId,
    val status: RoleResultStatus,
    val artifactIds: List<AuthoringArtifactId>,
    val operations: List<CandidateOperation>,
    val questions: List<AuthoringQuestion>,
    val summary: String,
)

internal class AuthoringResultValidator(
    private val executionId: ExecutionId,
    private val contract: AuthoringExecutionContract,
    private val executionDirectory: Path,
    private val previousPaths: Set<String> = emptySet(),
) : RoleResultValidator {
    override fun validate(bytes: ByteArray): SddResult<ValidatedRoleResult> = when (val result = decode(bytes)) {
        is SddResult.Failure -> result
        is SddResult.Success -> SddResult.Success(ValidatedRoleResult(result.value.executionId, result.value.status,
            sortedMapOf("operationCount" to result.value.operations.size.toString(), "questionCount" to result.value.questions.size.toString())))
    }

    fun decode(bytes: ByteArray): SddResult<ParsedAuthoringResult> = try {
        require(bytes.size <= 1_048_576)
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        val shape = Json.parseToJsonElement(text) as JsonObject
        val version = shape.getValue("formatVersion") as JsonPrimitive
        require(!version.isString && version.intOrNull == 1)
        listOf("executionId", "status", "summary").forEach { shape.string(it) }
        (shape.getValue("artifactIds") as JsonArray).forEach { require((it as JsonPrimitive).isString) }
        (shape.getValue("questions") as JsonArray).forEach { element ->
            val question = element as JsonObject
            listOf("id", "text", "rationale").forEach { question.string(it) }
            (question.getValue("options") as JsonArray).forEach { require((it as JsonPrimitive).isString) }
            val allowsFreeForm = question.getValue("allowsFreeForm") as JsonPrimitive
            require(!allowsFreeForm.isString && allowsFreeForm.booleanOrNull != null)
        }
        val envelope = Json.decodeFromString<AuthoringResultJson>(text)
        require(envelope.formatVersion == 1 && envelope.executionId == executionId.value)
        val status = RoleResultStatus.valueOf(envelope.status)
        require(envelope.artifactIds.isNotEmpty() && envelope.artifactIds.distinct().size == envelope.artifactIds.size)
        require(envelope.artifactIds.toSet() == contract.artifactIds.map { it.value }.toSet())
        require(envelope.operations.size <= 128 && envelope.questions.size <= 32)
        require(envelope.summary.toByteArray().size <= 65_536)

        var aggregateBytes = 0L
        val operations = envelope.operations.map { operation ->
            val type = CandidateOperationType.valueOf(operation.string("type"))
            require(operation.keys == if (type == CandidateOperationType.WRITE) setOf("type", "path", "candidate") else setOf("type", "path"))
            val target = relativePath(operation.string("path"))
            require(contract.targets.any {
                if (it.glob) FileSystems.getDefault().getPathMatcher("glob:${it.pattern}").matches(target)
                else it.pattern == target.joinToString("/")
            })
            val candidate = if (type == CandidateOperationType.WRITE) {
                val relative = relativePath(operation.string("candidate"))
                require(relative.nameCount > 1 && relative.getName(0).toString() == "candidate")
                val directory = executionDirectory.toAbsolutePath().normalize()
                val candidate = directory.resolve(relative)
                var component = directory
                relative.forEach { segment ->
                    component = component.resolve(segment)
                    require(!Files.isSymbolicLink(component))
                }
                require(candidate.toRealPath().startsWith(directory.toRealPath()))
                require(Files.isRegularFile(candidate, NOFOLLOW_LINKS))
                val size = Files.size(candidate)
                require(size <= 1_048_576)
                aggregateBytes += size
                require(aggregateBytes <= 4_194_304)
                relative
            } else {
                require(target.joinToString("/") in previousPaths)
                null
            }
            CandidateOperation(type, target, candidate)
        }
        require(operations.map { it.target }.distinct().size == operations.size)
        val questions = envelope.questions.map {
            require(RuntimeIdentifierPolicy.isValid(it.id) && it.text.isNotBlank() && it.rationale.isNotBlank())
            require(it.options.distinct().size == it.options.size && it.options.all(String::isNotBlank))
            require(it.allowsFreeForm || it.options.size >= 2)
            AuthoringQuestion(it.id, it.text, it.rationale, it.options, it.allowsFreeForm)
        }
        require(questions.map { it.id }.distinct().size == questions.size)
        require((status == RoleResultStatus.NEEDS_USER_INPUT) == questions.isNotEmpty())
        if (status != RoleResultStatus.COMPLETED || contract.kind == AuthoringExecutionKind.QUESTION_REVIEW) {
            require(operations.isEmpty())
        } else {
            require(operations.isNotEmpty())
        }
        SddResult.Success(ParsedAuthoringResult(executionId, status,
            envelope.artifactIds.sorted().map(::AuthoringArtifactId), operations, questions, envelope.summary))
    } catch (_: Exception) {
        SddResult.Failure(SddFailure(FailureCode.ROLE_OUTPUT_INVALID, "Authoring output is invalid; check identity, declared targets, candidates and questions"))
    }

    private fun relativePath(value: String): Path {
        require(value.isNotBlank() && '\\' !in value && !Regex("^[A-Za-z]:").containsMatchIn(value))
        val path = Path.of(value)
        require(!path.isAbsolute && path.none { it.toString().startsWith(".") || it.toString().any { char -> char in "*?[]{}" } })
        require(path.normalize().joinToString("/") == value)
        return path
    }

    private fun JsonObject.string(key: String): String =
        (getValue(key) as JsonPrimitive).also { require(it.isString) }.content
}

@Serializable
private data class AuthoringResultJson(
    val formatVersion: Int,
    val executionId: String,
    val status: String,
    val artifactIds: List<String>,
    val operations: List<JsonObject>,
    val questions: List<AuthoringQuestionJson>,
    val summary: String,
)

package dev.sdd.harness.openspec

import dev.sdd.harness.core.authoring.GeneratedTarget
import dev.sdd.harness.core.id.AuthoringArtifactId
import dev.sdd.harness.core.id.ChangeId
import dev.sdd.harness.core.id.RuntimeIdentifierPolicy
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

internal object OpenSpecCliJson {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    fun schemas(document: String): List<OpenSpecSchema> {
        val records = parse(document).array()
        val names = linkedSetOf<String>()
        return records.map { element ->
            val record = element.obj()
            val name = record.requiredIdentifier("name")
            requireValid(names.add(name))
            val ids = record.requiredArray("artifacts").map { it.identifier() }
            requireValid(ids.isNotEmpty() && ids.distinct().size == ids.size)
            OpenSpecSchema(name, ids.map(::AuthoringArtifactId))
        }
    }

    fun created(
        document: String,
        root: Path,
        expectedChange: ChangeId,
        expectedSchema: String,
    ): CreatedOpenSpecChange {
        val record = parse(document).obj()
        val change = (record["change"] as? JsonObject) ?: record
        val name = if (change === record) change.requiredString("changeName") else change.requiredString("id")
        val schema = if (change === record) change.requiredString("schemaName") else change.requiredString("schema")
        requireValid(name == expectedChange.value)
        requireValid(schema == expectedSchema)
        requireValid(RuntimeIdentifierPolicy.isValid(expectedSchema))
        val expectedRelative = Path.of("openspec", "changes", expectedChange.value)
        val returned = path(if (change === record) change.requiredString("changeDir") else change.requiredString("path"))
        requireValid(returned.none { it.toString() == "." || it.toString() == ".." })
        val lexicalRoot = root.toAbsolutePath().normalize()
        val physicalRoot = root.toRealPath()
        val returnedAbsolute = if (returned.isAbsolute) returned.normalize() else lexicalRoot.resolve(returned).normalize()
        requireValid(returnedAbsolute == lexicalRoot.resolve(expectedRelative) ||
            returnedAbsolute == physicalRoot.resolve(expectedRelative))
        if (change !== record) {
            requireValid(path(change.requiredString("metadataPath")) == returnedAbsolute.resolve(".openspec.yaml"))
            requireValid(path(record.requiredObject("root").requiredString("path")) in setOf(lexicalRoot, physicalRoot))
        }
        return CreatedOpenSpecChange(expectedChange, expectedSchema, expectedRelative)
    }

    fun status(document: String, expectedChange: ChangeId): OpenSpecChangeStatus {
        val record = parse(document).obj()
        requireValid(record.requiredString("changeName") == expectedChange.value)
        val schema = record.requiredIdentifier("schemaName")
        val artifacts = record.requiredArray("artifacts").map { artifactElement ->
            val artifact = artifactElement.obj()
            val id = AuthoringArtifactId(artifact.requiredIdentifier("id"))
            val state = when (artifact.requiredString("status")) {
                "done" -> OpenSpecArtifactState.COMPLETE
                "ready" -> OpenSpecArtifactState.READY
                "blocked" -> OpenSpecArtifactState.BLOCKED
                "skipped" -> OpenSpecArtifactState.SKIPPED
                else -> invalid()
            }
            val requires = artifact.requiredArray("requires").map { AuthoringArtifactId(it.identifier()) }
            requireValid(requires.distinct().size == requires.size)
            OpenSpecArtifactStatus(id, state, requires.toCollection(linkedSetOf()))
        }
        val ids = artifacts.map { it.id }
        requireValid(ids.distinct().size == ids.size)
        val known = ids.toSet()
        requireValid(artifacts.all { known.containsAll(it.requires) })
        requireAcyclic(artifacts)
        return OpenSpecChangeStatus(expectedChange, schema, artifacts)
    }

    fun instructions(
        document: String,
        root: Path,
        expectedChange: ChangeId,
        expectedArtifact: AuthoringArtifactId,
    ): OpenSpecInstructions {
        val record = parse(document).obj()
        requireValid(record.requiredString("changeName") == expectedChange.value)
        record.requiredIdentifier("schemaName")
        requireValid(record.requiredString("artifactId") == expectedArtifact.value)
        val expectedChangePath = Path.of("openspec", "changes", expectedChange.value)
        val changeDir = path(record.requiredString("changeDir"))
        requireValid(changeDir.none { it.toString() == "." || it.toString() == ".." })
        val changeRoot = root.toRealPath().resolve(expectedChangePath).normalize()
        requireValid(changeDir.normalize() == expectedChangePath || changeDir.normalize() == changeRoot)
        val target = safeChangePath(
            changeRoot,
            record.requiredString("outputPath"),
            allowGlob = true,
        )
        val dependencies = record.requiredArray("dependencies").map { dependencyElement ->
            val dependency = dependencyElement.obj()
            dependency.requiredIdentifier("id")
            dependency.requiredBoolean("done")
            safeChangePath(changeRoot, dependency.requiredString("path"), allowGlob = true)
        }
        requireValid(dependencies.distinct().size == dependencies.size)
        val targetText = target.joinToString("/")
        return OpenSpecInstructions(
            artifactId = expectedArtifact,
            instruction = record.requiredString("instruction"),
            template = record.requiredString("template"),
            generatedTargets = listOf(GeneratedTarget(targetText, targetText.any { it in "*?[" })),
            dependencyFiles = dependencies,
        )
    }

    fun validation(document: String, expectedChange: ChangeId? = null): OpenSpecValidation {
        val record = parse(document).obj()
        val item = if (record.containsKey("items")) {
            val items = record.requiredArray("items")
            requireValid(items.size == 1 && expectedChange != null)
            items.single().obj().also {
                requireValid(it.requiredString("id") == expectedChange?.value)
                requireValid(it.requiredString("type") == "change")
            }
        } else record
        val valid = item.requiredBoolean("valid")
        val issues = item.requiredArray("issues").map { issueElement ->
            val issue = issueElement.obj()
            val severity = issue.requiredString(if (item === record) "severity" else "level")
            requireValid(severity in setOf("ERROR", "WARNING", "INFO"))
            val issuePath = issue.optionalString("path")?.let { safeRelativePath(it, allowGlob = false) }
            OpenSpecIssue(severity, issuePath?.joinToString("/"), issue.requiredString("message"))
        }
        return OpenSpecValidation(valid, issues)
    }

    fun applyInstructions(document: String, root: Path, expectedChange: ChangeId): OpenSpecApplyInstructions {
        val record = parse(document).obj()
        requireValid(record.requiredString("changeName") == expectedChange.value)
        val schema = record.requiredIdentifier("schemaName")
        val relativeRoot = Path.of("openspec", "changes", expectedChange.value)
        val lexicalRoot = root.toAbsolutePath().normalize().resolve(relativeRoot)
        val physicalRoot = root.toRealPath().resolve(relativeRoot)
        if (Files.exists(physicalRoot)) requireValid(physicalRoot.toRealPath() == physicalRoot)
        val changeDir = path(record.requiredString("changeDir"))
        requireValid(changeDir.none { it.toString() == "." || it.toString() == ".." })
        requireValid(changeDir.normalize() in setOf(relativeRoot, lexicalRoot, physicalRoot))

        val contexts = linkedMapOf<AuthoringArtifactId, List<Path>>()
        record.requiredObject("contextFiles").forEach { (name, files) ->
            requireValid(RuntimeIdentifierPolicy.isValid(name))
            val paths = files.array().map { entry ->
                val value = entry.string()
                requireValid('\\' !in value && !WINDOWS_DRIVE.containsMatchIn(value))
                val returned = path(value)
                requireValid(returned.none { it.toString() == "." || it.toString() == ".." })
                val relative = if (returned.isAbsolute) {
                    val base = listOf(lexicalRoot, physicalRoot).firstOrNull(returned::startsWith) ?: invalid()
                    base.relativize(returned)
                } else returned
                val safe = safeRelativePath(relative.toString(), allowGlob = false)
                val candidate = physicalRoot.resolve(safe)
                requireValid(Files.isRegularFile(candidate) && candidate.toRealPath().startsWith(physicalRoot.toRealPath()))
                safe
            }
            requireValid(paths.distinct().size == paths.size)
            contexts[AuthoringArtifactId(name)] = paths
        }

        val progressRecord = record.requiredObject("progress")
        val total = progressRecord.requiredNonnegativeInt("total")
        val complete = progressRecord.requiredNonnegativeInt("complete")
        val remaining = progressRecord.requiredNonnegativeInt("remaining")
        val tasks = record.requiredArray("tasks").map { element ->
            val task = element.obj()
            val id = task.requiredIdentifier("id")
            val description = task.requiredString("description")
            requireValid(description.isNotBlank())
            OpenSpecApplyTask(id, description, task.requiredBoolean("done"))
        }
        requireValid(tasks.map(OpenSpecApplyTask::id).distinct().size == tasks.size)
        requireValid(total == tasks.size && complete == tasks.count(OpenSpecApplyTask::done) &&
            remaining == total - complete)
        val configured = record.requiredBoolean("taskTrackingConfigured")
        val missingArtifacts = (record["missingArtifacts"]?.array() ?: JsonArray(emptyList()))
            .map { AuthoringArtifactId(it.identifier()) }
        val missingPrerequisites = (record["missingPrerequisites"]?.array() ?: JsonArray(emptyList()))
            .map { AuthoringArtifactId(it.identifier()) }
        requireValid(missingArtifacts.distinct().size == missingArtifacts.size &&
            missingPrerequisites.distinct().size == missingPrerequisites.size)
        val state = when (record.requiredString("state")) {
            "blocked" -> OpenSpecApplyState.BLOCKED
            "ready" -> OpenSpecApplyState.READY
            "all_done" -> OpenSpecApplyState.ALL_DONE
            else -> invalid()
        }
        when (state) {
            OpenSpecApplyState.BLOCKED -> requireValid(missingArtifacts.isNotEmpty() ||
                missingPrerequisites.isNotEmpty() || !configured)
            OpenSpecApplyState.READY -> requireValid(configured && remaining > 0 &&
                missingArtifacts.isEmpty() && missingPrerequisites.isEmpty())
            OpenSpecApplyState.ALL_DONE -> requireValid(configured && total > 0 && remaining == 0 &&
                missingArtifacts.isEmpty() && missingPrerequisites.isEmpty())
        }
        return OpenSpecApplyInstructions(
            changeId = expectedChange,
            schemaName = schema,
            state = state,
            progress = OpenSpecApplyProgress(total, complete, remaining),
            tasks = tasks,
            contextFiles = contexts,
            missingArtifacts = missingArtifacts,
            missingPrerequisites = missingPrerequisites,
            taskTrackingConfigured = configured,
            instruction = record.requiredString("instruction"),
        )
    }

    private fun parse(document: String): JsonElement {
        DuplicateKeyScanner(document).scan()
        return json.parseToJsonElement(document)
    }

    private fun requireAcyclic(artifacts: List<OpenSpecArtifactStatus>) {
        val dependencies = artifacts.associate { it.id to it.requires }
        val visiting = mutableSetOf<AuthoringArtifactId>()
        val visited = mutableSetOf<AuthoringArtifactId>()
        fun visit(id: AuthoringArtifactId) {
            if (id in visited) return
            requireValid(visiting.add(id))
            dependencies.getValue(id).forEach(::visit)
            visiting.remove(id)
            visited.add(id)
        }
        artifacts.forEach { visit(it.id) }
    }

    private fun safeChangePath(changeRoot: Path, value: String, allowGlob: Boolean): Path {
        val relative = safeRelativePath(value, allowGlob)
        val boundary = if (Files.exists(changeRoot)) changeRoot.toRealPath() else changeRoot
        var candidate = changeRoot
        for (segment in relative) {
            val text = segment.toString()
            if (text.any { it in "*?[" }) break
            candidate = candidate.resolve(text)
            if (Files.exists(candidate)) {
                requireValid(candidate.toRealPath().startsWith(boundary))
            }
        }
        return relative
    }

    private fun safeRelativePath(value: String, allowGlob: Boolean): Path {
        requireValid(value.isNotBlank())
        requireValid('\\' !in value && !WINDOWS_DRIVE.containsMatchIn(value))
        val result = path(value)
        requireValid(!result.isAbsolute)
        val segments = result.map { it.toString() }
        requireValid(segments.isNotEmpty())
        requireValid(segments.none { it == "." || it == ".." || it.startsWith(".") })
        if (!allowGlob) requireValid(segments.none { segment -> segment.any { it in "*?[" } })
        val normalized = result.normalize()
        requireValid(!normalized.startsWith(".."))
        return normalized
    }

    private fun path(value: String): Path = runCatching { Path.of(value) }.getOrElse { invalid() }

    private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: invalid()
    private fun JsonElement.array(): JsonArray = this as? JsonArray ?: invalid()
    private fun JsonElement.string(): String =
        (this as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: invalid()
    private fun JsonElement.identifier(): String {
        val value = (this as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: invalid()
        requireValid(RuntimeIdentifierPolicy.isValid(value))
        return value
    }

    private fun JsonObject.requiredString(name: String): String =
        (this[name] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: invalid()

    private fun JsonObject.optionalString(name: String): String? {
        val value = this[name] ?: return null
        if (value === JsonNull) return null
        return (value as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: invalid()
    }

    private fun JsonObject.requiredIdentifier(name: String): String =
        get(name)?.identifier() ?: invalid()

    private fun JsonObject.requiredArray(name: String): JsonArray = get(name)?.array() ?: invalid()
    private fun JsonObject.requiredObject(name: String): JsonObject = get(name)?.obj() ?: invalid()
    private fun JsonObject.requiredNonnegativeInt(name: String): Int {
        val primitive = (this[name] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString) ?: invalid()
        val value = primitive.intOrNull ?: invalid()
        requireValid(value >= 0)
        return value
    }
    private fun JsonObject.requiredBoolean(name: String): Boolean {
        val primitive = (this[name] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString) ?: invalid()
        return primitive.booleanOrNull ?: invalid()
    }

    private fun requireValid(condition: Boolean) {
        if (!condition) invalid()
    }

    private fun invalid(): Nothing = throw IllegalArgumentException("Invalid OpenSpec JSON response")

    private val WINDOWS_DRIVE = Regex("^[A-Za-z]:[/\\\\]")
}

private class DuplicateKeyScanner(private val input: String) {
    private var index: Int = 0

    fun scan() {
        whitespace()
        value()
        whitespace()
        require(index == input.length)
    }

    private fun value() {
        whitespace()
        require(index < input.length)
        when (input[index]) {
            '{' -> obj()
            '[' -> array()
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            '-', in '0'..'9' -> number()
            else -> error("invalid JSON")
        }
    }

    private fun obj() {
        expect('{')
        whitespace()
        if (consume('}')) return
        val keys = mutableSetOf<String>()
        while (true) {
            whitespace()
            require(keys.add(string()))
            whitespace()
            expect(':')
            value()
            whitespace()
            if (consume('}')) return
            expect(',')
        }
    }

    private fun array() {
        expect('[')
        whitespace()
        if (consume(']')) return
        while (true) {
            value()
            whitespace()
            if (consume(']')) return
            expect(',')
        }
    }

    private fun string(): String {
        expect('"')
        val result = StringBuilder()
        while (index < input.length) {
            val char = input[index++]
            when {
                char == '"' -> return result.toString()
                char == '\\' -> escaped(result)
                char.code < 0x20 || Character.isSurrogate(char) -> error("invalid JSON string")
                else -> result.append(char)
            }
        }
        error("unterminated JSON string")
    }

    private fun escaped(result: StringBuilder) {
        require(index < input.length)
        when (val escaped = input[index++]) {
            '"', '\\', '/' -> result.append(escaped)
            'b' -> result.append('\b')
            'f' -> result.append('\u000c')
            'n' -> result.append('\n')
            'r' -> result.append('\r')
            't' -> result.append('\t')
            'u' -> {
                val first = unicode()
                when {
                    Character.isHighSurrogate(first) -> {
                        require(index + 2 <= input.length && input[index] == '\\' && input[index + 1] == 'u')
                        index += 2
                        val second = unicode()
                        require(Character.isLowSurrogate(second))
                        result.append(first).append(second)
                    }
                    Character.isLowSurrogate(first) -> error("invalid surrogate")
                    else -> result.append(first)
                }
            }
            else -> error("invalid JSON escape")
        }
    }

    private fun unicode(): Char {
        require(index + 4 <= input.length)
        val value = input.substring(index, index + 4).toIntOrNull(16) ?: error("invalid unicode escape")
        index += 4
        return value.toChar()
    }

    private fun number() {
        val match = NUMBER.find(input, index) ?: error("invalid number")
        require(match.range.first == index)
        index = match.range.last + 1
    }

    private fun literal(expected: String) {
        require(input.startsWith(expected, index))
        index += expected.length
    }

    private fun whitespace() {
        while (index < input.length && input[index] in " \t\r\n") index++
    }

    private fun expect(expected: Char) {
        require(index < input.length && input[index] == expected)
        index++
    }

    private fun consume(expected: Char): Boolean {
        if (index >= input.length || input[index] != expected) return false
        index++
        return true
    }

    private companion object {
        val NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")
    }
}

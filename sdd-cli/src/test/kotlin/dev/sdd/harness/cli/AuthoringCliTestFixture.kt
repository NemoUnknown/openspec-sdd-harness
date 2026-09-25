package dev.sdd.harness.cli

import dev.sdd.harness.testkit.FixtureProject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal class AuthoringCliTestFixture(
    val project: FixtureProject = FixtureProject.gitRepository(),
    val openSpec: FakeOpenSpecCli = FakeOpenSpecCli(),
) {
    val root = project.root
    private val cli by lazy { CliTestFixture.createForStart(project, openSpec) }

    fun run(vararg args: String): CliRun = runWithInput("", *args)

    fun runWithInput(input: String, vararg args: String): CliRun = cli.runWithInput(input, *args)

    fun jsonResponse(result: CliRun): JsonObject = Json.parseToJsonElement(result.output).jsonObject
    fun nextJson(changeId: String): JsonObject = jsonResponse(run("--format", "json", "next", changeId))
    fun outcomeType(json: JsonObject): String = json.getValue("outcome").jsonObject.getValue("type").jsonPrimitive.content
    fun outcomeString(json: JsonObject, name: String): String = json.getValue("outcome").jsonObject.getValue(name).jsonPrimitive.content
    fun outcomeBindings(json: JsonObject): JsonObject = json.getValue("outcome").jsonObject
}

internal fun startFixture(): AuthoringCliTestFixture = AuthoringCliTestFixture()

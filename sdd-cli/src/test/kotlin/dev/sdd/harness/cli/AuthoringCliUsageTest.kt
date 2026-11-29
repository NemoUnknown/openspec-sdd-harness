package dev.sdd.harness.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AuthoringCliUsageTest {
    @Test
    fun `new command arity errors use JSON usage envelope and exit two`() {
        val fixture = startFixture()
        for (arguments in listOf(
            listOf("start", "add-cache"),
            listOf("answer", "add-cache"),
            listOf("approve", "add-cache"),
            listOf("reject", "add-cache", "proposal-approved"),
            listOf("doctor", "extra"),
        )) {
            val result = fixture.run("--format", "json", *arguments.toTypedArray())
            assertEquals(2, result.exitCode, result.output)
            val envelope = Json.parseToJsonElement(result.output).jsonObject
            assertEquals(false, envelope.getValue("ok").jsonPrimitive.content.toBoolean())
            assertEquals("USAGE_ERROR", envelope.getValue("failure").jsonObject.getValue("code").jsonPrimitive.content)
        }
    }

    @Test
    fun `neutral skill makes approval and delivery explicit stops`() {
        val text = dev.sdd.harness.agent.local.SddFeatureContract.render().content.decodeToString()
        assertTrue(text.contains("sdd --format json start"))
        assertTrue(text.contains("APPROVAL_REQUIRED"))
        assertTrue(text.contains("READY_FOR_DELIVERY"))
        assertTrue(text.contains("explicit answers"))
        assertTrue(text.contains("Do not run OpenSpec commands to write"))
        assertTrue(text.contains("Do not run apply"))
        assertTrue(text.contains("at most ten actions"))
    }
}

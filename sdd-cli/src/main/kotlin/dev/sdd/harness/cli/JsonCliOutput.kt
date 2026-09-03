package dev.sdd.harness.cli

import dev.sdd.harness.core.error.SddFailure
import java.io.PrintStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object JsonCliOutput {
    private val encoder = Json {
        encodeDefaults = true
    }

    fun success(command: String, outcome: JsonObject, out: PrintStream): Int {
        write(
            buildJsonObject {
                put("formatVersion", 1)
                put("command", command)
                put("ok", true)
                put("outcome", outcome)
            },
            out,
        )
        return 0
    }

    fun failure(command: String, failure: SddFailure, out: PrintStream): Int {
        write(
            buildJsonObject {
                put("formatVersion", 1)
                put("command", command)
                put("ok", false)
                put(
                    "failure",
                    buildJsonObject {
                        put("code", failure.code.name)
                        put("message", failure.message)
                    },
                )
            },
            out,
        )
        return 1
    }

    fun usage(command: String, message: String, out: PrintStream): Int {
        write(
            buildJsonObject {
                put("formatVersion", 1)
                put("command", command)
                put("ok", false)
                put(
                    "failure",
                    buildJsonObject {
                        put("code", "USAGE_ERROR")
                        put("message", message)
                    },
                )
            },
            out,
        )
        return 2
    }

    private fun write(response: JsonObject, out: PrintStream) {
        out.print(encoder.encodeToString(response))
        out.print('\n')
    }
}

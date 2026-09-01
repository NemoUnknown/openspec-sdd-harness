package dev.sdd.harness.agent.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class AgentIntegrationManifestJson(
    val formatVersion: Int = 1,
    val generatorVersion: String = "1",
    val command: String,
    val maxActionsPerInvocation: Int = 10,
    val contract: AgentIntegrationFileJson,
    val providers: List<AgentIntegrationProviderJson>,
)

@Serializable
internal data class AgentIntegrationProviderJson(
    val id: String,
    val projectionVersion: String = "1",
    val files: List<AgentIntegrationFileJson>,
)

@Serializable
internal data class AgentIntegrationFileJson(
    val path: String,
    val sha256: String,
)

internal object AgentIntegrationJson {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun encodeManifest(manifest: AgentIntegrationManifestJson): ByteArray =
        (json.encodeToString(manifest) + "\n").encodeToByteArray()

    fun decodeManifest(content: ByteArray): AgentIntegrationManifestJson =
        json.decodeFromString(content.decodeToString())
}

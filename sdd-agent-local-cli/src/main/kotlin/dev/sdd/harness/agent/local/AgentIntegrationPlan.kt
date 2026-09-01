package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import java.nio.file.Path
import java.security.MessageDigest

public class AgentIntegrationPlan private constructor(
    public val files: List<GeneratedAgentFile>,
    public val manifestBytes: ByteArray,
) {
    public companion object {
        public fun create(
            command: String,
            configuredProviders: List<AgentProjectIntegrationProvider>,
        ): AgentIntegrationPlan {
            val contractFile = SddFeatureContract.render()
            val contractHash = sha256(contractFile.content)
            val contract = AgentSkillContract(
                name = "sdd-feature",
                description = "Drive one OpenSpec SDD feature through the repository harness",
                relativePath = contractFile.relativePath,
                sha256 = contractHash,
            )
            val projections = configuredProviders
                .sortedBy { it.id.value }
                .map { provider ->
                    provider to provider.render(contract).sortedBy { portablePath(it.relativePath) }
                }
            val manifest = AgentIntegrationManifestJson(
                command = command,
                contract = AgentIntegrationFileJson(
                    path = portablePath(contractFile.relativePath),
                    sha256 = contractHash,
                ),
                providers = projections.map { (provider, files) ->
                    AgentIntegrationProviderJson(
                        id = provider.id.value,
                        files = files.map { file ->
                            AgentIntegrationFileJson(
                                path = portablePath(file.relativePath),
                                sha256 = sha256(file.content),
                            )
                        },
                    )
                },
            )
            val manifestBytes = AgentIntegrationJson.encodeManifest(manifest)
            val manifestFile = GeneratedAgentFile(
                relativePath = Path.of(".sdd/agent-integration.json"),
                content = manifestBytes,
            )
            return AgentIntegrationPlan(
                files = listOf(contractFile) + projections.flatMap { it.second } + manifestFile,
                manifestBytes = manifestBytes,
            )
        }

        private fun sha256(content: ByteArray): String = MessageDigest.getInstance("SHA-256")
            .digest(content)
            .joinToString("") { "%02x".format(it) }
    }
}

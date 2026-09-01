package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class AgentProjectIntegrationContractTest {
    @Test
    fun `provider renders deterministic repository relative files from a neutral contract`() {
        val provider = object : AgentProjectIntegrationProvider {
            override val id = AgentId("fixture")
            override val detection = AgentCliDetectionSpec(listOf("fixture"), listOf("--version"))
            override fun render(contract: AgentSkillContract) = listOf(
                GeneratedAgentFile(Path.of(".fixture/skills/sdd-feature/SKILL.md"), "fixture\n".encodeToByteArray()),
            )
        }
        val contract = AgentSkillContract(
            name = "sdd-feature",
            description = "Drive an SDD feature",
            relativePath = Path.of(".sdd/skills/sdd-feature.md"),
            sha256 = "0".repeat(64),
        )

        val generated = provider.render(contract).single()

        assertEquals(AgentId("fixture"), provider.id)
        assertEquals(listOf("fixture"), provider.detection.executableNames)
        assertEquals(Path.of(".fixture/skills/sdd-feature/SKILL.md"), generated.relativePath)
        assertContentEquals("fixture\n".encodeToByteArray(), generated.content)
    }
}

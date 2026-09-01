package dev.sdd.harness.agent.local

import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentIntegrationPlanTest {
    @Test
    fun `neutral contract is the exact bounded harness procedure`() {
        val file = SddFeatureContract.render()

        assertEquals(Path.of(".sdd/skills/sdd-feature.md"), file.relativePath)
        assertContentEquals(EXPECTED_CONTRACT.encodeToByteArray(), file.content)
        assertTrue(file.content.decodeToString().endsWith("\n"))
    }

    @Test
    fun `plan sorts configured providers and emits exact portable manifest bytes`() {
        val providersById = BuiltInAgentProviders.all().associateBy { it.id }
        val qwenProvider = requireNotNull(providersById[AgentId("qwen-code")])
        val claudeProvider = requireNotNull(providersById[AgentId("claude-code")])

        val plan = AgentIntegrationPlan.create(
            command = "sdd",
            configuredProviders = listOf(qwenProvider, claudeProvider),
        )

        assertEquals(
            listOf(
                Path.of(".sdd/skills/sdd-feature.md"),
                Path.of(".claude/skills/sdd-feature/SKILL.md"),
                Path.of(".qwen/skills/sdd-feature/SKILL.md"),
                Path.of(".sdd/agent-integration.json"),
            ),
            plan.files.map { it.relativePath },
        )
        assertContentEquals(EXPECTED_CONTRACT.encodeToByteArray(), plan.files[0].content)
        assertContentEquals(EXPECTED_CLAUDE_PROJECTION.encodeToByteArray(), plan.files[1].content)
        assertContentEquals(EXPECTED_QWEN_PROJECTION.encodeToByteArray(), plan.files[2].content)
        assertContentEquals(EXPECTED_MANIFEST.encodeToByteArray(), plan.manifestBytes)
        assertContentEquals(plan.manifestBytes, plan.files.last().content)
    }

    @Test
    fun `manifest DTO decodes sorted exact hashes and rejects machine-local fields`() {
        val plan = AgentIntegrationPlan.create(
            command = "sdd",
            configuredProviders = BuiltInAgentProviders.all().reversed(),
        )

        val manifest = AgentIntegrationJson.decodeManifest(plan.manifestBytes)
        val manifestText = plan.manifestBytes.decodeToString()

        assertEquals(1, manifest.formatVersion)
        assertEquals("1", manifest.generatorVersion)
        assertEquals("sdd", manifest.command)
        assertEquals(10, manifest.maxActionsPerInvocation)
        assertEquals(".sdd/skills/sdd-feature.md", manifest.contract.path)
        assertEquals(EXPECTED_CONTRACT_SHA256, manifest.contract.sha256)
        assertEquals(listOf("claude-code", "qwen-code"), manifest.providers.map { it.id })
        assertEquals(listOf(".claude/skills/sdd-feature/SKILL.md"), manifest.providers[0].files.map { it.path })
        assertEquals(EXPECTED_CLAUDE_SHA256, manifest.providers[0].files.single().sha256)
        assertEquals(listOf(".qwen/skills/sdd-feature/SKILL.md"), manifest.providers[1].files.map { it.path })
        assertEquals(EXPECTED_QWEN_SHA256, manifest.providers[1].files.single().sha256)
        assertTrue(manifestText.contains("\"formatVersion\": 1"))
        assertTrue(manifestText.contains("\"maxActionsPerInvocation\": 10"))
        assertTrue(manifestText.endsWith("\n"))
        assertFalse(manifestText.contains("executable", ignoreCase = true))
        assertFalse(manifestText.contains("versionArguments"))
        assertFalse(manifestText.contains("localVersion"))
        assertFalse(manifestText.contains("environment", ignoreCase = true))
        assertFalse(manifestText.contains("credential", ignoreCase = true))
        assertFalse(manifestText.contains("allowed-tools:"))
        assertFalse(manifestText.contains(System.getProperty("user.home")))
    }

    @Test
    fun `manifest decoder rejects unknown fields`() {
        val unknownFieldManifest = EXPECTED_MANIFEST.replace(
            "\"formatVersion\": 1,",
            "\"formatVersion\": 1,\n  \"unexpected\": true,",
        )

        assertFails { AgentIntegrationJson.decodeManifest(unknownFieldManifest.encodeToByteArray()) }
    }

    private companion object {
        val EXPECTED_CONTRACT = """
            # SDD Feature

            Drive one OpenSpec SDD feature through the repository harness.

            Invoke this skill as `/sdd-feature <change-id>`.

            ## Procedure

            1. Validate exactly one change-id.
            2. Run sdd --format json doctor.
            3. Run sdd --format json status <change-id>.
            4. Run sdd --format json next <change-id>.
            5. On READY, read only the returned execution package.
            6. Verify executionId, output schema, and manifest permissions.
            7. Perform the role under normal agent approvals.
            8. Write the result only to resultCandidate.
            9. Run sdd --format json submit <execution-id> <resultCandidate>.
            10. Ask the harness for the next action.

            Repeat steps 4 through 10 until a stop condition applies. An accepted-but-blocked submission is not workflow completion; ask the harness for the next action and obey the returned outcome.

            ## Action limit

            Keep a counter of outcomes returned by `next`. Process at most ten actions in one invocation. At the ten-action limit, stop cleanly and print `/sdd-feature <change-id>` as the exact continuation command.

            ## Stop conditions

            Stop without attempting a workaround when any of these conditions occurs:

            - `NEEDS_USER_INPUT`: present the questions and wait for the user's answer.
            - An approval action: present the subject and wait for explicit approval.
            - `SPEC_CONFLICT` or `DESIGN_CONFLICT`: explain the durable conflict.
            - `PERMISSION_ERROR`: report the denied scope.
            - Stale execution input, invalid JSON, corrupt runtime state, or an immutable-record conflict.
            - An unsupported response format version.
            - The ten-action invocation limit.
            - Workflow completion.

            ## Safety boundaries

            Do not directly modify `.sdd/agent-integration.json`, generated native skills, workflow definitions, runtime state, evidence, or OpenSpec artifacts unless an execution manifest explicitly grants that operation. Do not infer workflow advancement from model output. Do not run `sdd init --force`.
        """.trimIndent() + "\n"

        const val EXPECTED_CONTRACT_SHA256 =
            "e9a82f8a072d9d84210b120968b43f38db66bd3145e55493ce1966e321441253"
        const val EXPECTED_CLAUDE_SHA256 =
            "b428942a5cc15d010b7c083394bdb71cd398aaf36619ea8e7cd364f2533609e0"
        const val EXPECTED_QWEN_SHA256 =
            "6b581d0d8b38263488fcacc471c514b4b993d61ae38dbceba1ddd714c87882b3"

        val EXPECTED_CLAUDE_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=claude-code projection=1 contract-sha256=e9a82f8a072d9d84210b120968b43f38db66bd3145e55493ce1966e321441253 -->

            Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
            Treat the text supplied after `/sdd-feature` as the required `change-id`.
        """.trimIndent() + "\n"

        val EXPECTED_QWEN_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=qwen-code projection=1 contract-sha256=e9a82f8a072d9d84210b120968b43f38db66bd3145e55493ce1966e321441253 -->

            Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
            Treat the text supplied after `/sdd-feature` as the required `change-id`.
        """.trimIndent() + "\n"

        val EXPECTED_MANIFEST = """
            {
              "formatVersion": 1,
              "generatorVersion": "1",
              "command": "sdd",
              "maxActionsPerInvocation": 10,
              "contract": {
                "path": ".sdd/skills/sdd-feature.md",
                "sha256": "e9a82f8a072d9d84210b120968b43f38db66bd3145e55493ce1966e321441253"
              },
              "providers": [
                {
                  "id": "claude-code",
                  "projectionVersion": "1",
                  "files": [
                    {
                      "path": ".claude/skills/sdd-feature/SKILL.md",
                      "sha256": "b428942a5cc15d010b7c083394bdb71cd398aaf36619ea8e7cd364f2533609e0"
                    }
                  ]
                },
                {
                  "id": "qwen-code",
                  "projectionVersion": "1",
                  "files": [
                    {
                      "path": ".qwen/skills/sdd-feature/SKILL.md",
                      "sha256": "6b581d0d8b38263488fcacc471c514b4b993d61ae38dbceba1ddd714c87882b3"
                    }
                  ]
                }
              ]
            }
        """.trimIndent() + "\n"
    }
}

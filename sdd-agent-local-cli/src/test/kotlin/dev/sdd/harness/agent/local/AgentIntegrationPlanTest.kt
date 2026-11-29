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

            Invoke this skill as `/sdd-feature <change-id>`. If no change exists yet, ask the user to review a goal file and run `sdd --format json start <change-id> --goal-file <reviewed-goal-file>` before invoking this skill.

            ## Procedure

            1. Validate exactly one change-id and run `sdd --format json doctor`.
            2. Check the response format version, OpenSpec capability status, and agent integration status. Report failures without guessing a workaround.
            3. Run `sdd --format json status <change-id>`, then `sdd --format json next <change-id>`.
            4. On `READY`, read the returned execution package. Verify executionId, output schema, input bindings, and manifest permissions. Perform that role under normal agent approvals. Place candidate files only in the execution package's candidate area and write the result JSON only to `resultCandidate`. Run `sdd --format json submit <execution-id> <resultCandidate>`.
            5. On `NEEDS_USER_INPUT`, present every question. Wait for explicit answers. Create a version-1 answers file with the returned roundId, roundHash, and one answer per question. Call `sdd --format json answer <change-id> --file <answers-file>` only after explicit answers.
            6. On `APPROVAL_REQUIRED`, present the exact bindings and checkpoint. Wait for the user's explicit choice. Call the returned approve command only after approval; call the returned reject command only after the user supplies feedback in a file.
            7. On `READY_FOR_DELIVERY`, report the three approved checkpoint bindings and stop. Do not run apply or edit source files.
            8. On `BLOCKED`, a domain failure, invalid JSON, or an unsupported format version, stop and report the exact safe failure code.
            9. After an accepted result, answer, or decision, ask the harness for the next action. An accepted-but-blocked submission is not workflow completion.

            Repeat the `next` loop until a stop condition applies.

            ## Action limit

            Keep a counter of outcomes returned by `next`. Process at most ten actions in one invocation. At the ten-action limit, stop cleanly and print `/sdd-feature <change-id>` as the exact continuation command.

            ## Stop conditions

            Stop without attempting a workaround when any of these conditions occurs:

            - `NEEDS_USER_INPUT`: present the questions and wait for explicit answers.
            - `APPROVAL_REQUIRED`: present the bindings and wait for explicit approval or rejection.
            - `READY_FOR_DELIVERY`: report the checkpoint bindings and stop.
            - `SPEC_CONFLICT` or `DESIGN_CONFLICT`: explain the durable conflict.
            - `PERMISSION_ERROR`: report the denied scope.
            - Stale execution input, invalid JSON, corrupt runtime state, or an immutable-record conflict.
            - An unsupported response format version.
            - The ten-action invocation limit.
            - Workflow completion.

            ## Safety boundaries

            Do not run OpenSpec commands to write canonical change artifacts. Do not directly modify `.sdd/agent-integration.json`, generated native skills, workflow definitions, runtime state, evidence, or OpenSpec artifacts unless an execution manifest explicitly grants that operation. Do not infer workflow advancement from model output. Do not run apply or `sdd init --force`.
        """.trimIndent() + "\n"

        const val EXPECTED_CONTRACT_SHA256 =
            "702a07683e1028fb543764496cbe3da2e9d06def286162f2ade5f0fe998fb9ea"
        const val EXPECTED_CLAUDE_SHA256 =
            "729e5d2f9075a3870093ac877c2393d2574d6c440a679b44eace92f66ef2bfe8"
        const val EXPECTED_QWEN_SHA256 =
            "3170f4959e1a3d16e444951eb1af40a3fc856be6faf2c7972bd6a8d36cae677e"

        val EXPECTED_CLAUDE_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=claude-code projection=1 contract-sha256=702a07683e1028fb543764496cbe3da2e9d06def286162f2ade5f0fe998fb9ea -->

            Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
            Treat the text supplied after `/sdd-feature` as the required `change-id`.
        """.trimIndent() + "\n"

        val EXPECTED_QWEN_PROJECTION = """
            ---
            name: sdd-feature
            description: Drive one OpenSpec SDD feature through the repository harness
            disable-model-invocation: true
            ---
            <!-- sdd-generated provider=qwen-code projection=1 contract-sha256=702a07683e1028fb543764496cbe3da2e9d06def286162f2ade5f0fe998fb9ea -->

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
                "sha256": "702a07683e1028fb543764496cbe3da2e9d06def286162f2ade5f0fe998fb9ea"
              },
              "providers": [
                {
                  "id": "claude-code",
                  "projectionVersion": "1",
                  "files": [
                    {
                      "path": ".claude/skills/sdd-feature/SKILL.md",
                      "sha256": "729e5d2f9075a3870093ac877c2393d2574d6c440a679b44eace92f66ef2bfe8"
                    }
                  ]
                },
                {
                  "id": "qwen-code",
                  "projectionVersion": "1",
                  "files": [
                    {
                      "path": ".qwen/skills/sdd-feature/SKILL.md",
                      "sha256": "3170f4959e1a3d16e444951eb1af40a3fc856be6faf2c7972bd6a8d36cae677e"
                    }
                  ]
                }
              ]
            }
        """.trimIndent() + "\n"
    }
}

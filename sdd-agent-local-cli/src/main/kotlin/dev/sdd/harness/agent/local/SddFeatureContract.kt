package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.GeneratedAgentFile
import java.nio.file.Path

public object SddFeatureContract {
    public fun render(): GeneratedAgentFile = GeneratedAgentFile(
        relativePath = Path.of(".sdd/skills/sdd-feature.md"),
        content = CONTENT.encodeToByteArray(),
    )

    private val CONTENT: String = """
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
}

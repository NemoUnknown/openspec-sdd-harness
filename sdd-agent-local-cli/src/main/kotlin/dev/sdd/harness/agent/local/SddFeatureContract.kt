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
}

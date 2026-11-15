package dev.sdd.harness.cli.application

import dev.sdd.harness.agent.*
import dev.sdd.harness.core.id.ContextPolicyId
import dev.sdd.harness.core.id.RoleId

internal object AuthoringRoles {
    const val SCHEMA = """{"type":"object","required":["formatVersion","executionId","status","artifactIds","operations","questions","summary"]}"""
    val proposal = RoleDefinition(
        RoleId("proposal-author"), "1", "Draft an OpenSpec proposal",
        "Read the feature goal, project context, and OpenSpec instructions. Draft only the declared proposal target. " +
            "Write proposed bytes below candidate/ in this execution directory and return the structured result envelope. " +
            "Do not edit repository files, OpenSpec targets, authoring state, or approvals directly.",
        ContextPolicyId("proposal-authoring"), "authoring-result-v1",
        RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, listOf("candidate/**")),
    )
    val questionReviewer = RoleDefinition(
        RoleId("question-reviewer"), "1", "Review the approved proposal for unanswered decisions",
        "Inspect the approved proposal and project context. Return a structured question round when a decision is needed, " +
            "or COMPLETED with an empty questions list when no decision is needed. Do not write candidate or repository files.",
        ContextPolicyId("question-review"), "authoring-result-v1",
        RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, emptyList()),
    )
    val output = OutputContract("authoring-result-v1", SCHEMA)
}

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
    val artifactAuthor = RoleDefinition(
        RoleId("openspec-artifact-author"), "1", "Draft one OpenSpec planning artifact",
        "Follow the supplied OpenSpec instructions for the declared artifact. Write only its declared targets below candidate/ " +
            "and return the structured result envelope. Do not edit repository files or approvals directly.",
        ContextPolicyId("openspec-artifact-authoring"), "authoring-result-v1",
        RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, listOf("candidate/**")),
    )
    val planningReviser = RoleDefinition(
        RoleId("openspec-planning-reviser"), "1", "Revise the rejected planning bundle",
        "Use the planning approval subject and rejection feedback to revise only the declared planning targets. " +
            "Write changed bytes below candidate/ and return all declared artifact IDs in the structured result. " +
            "Do not edit repository files or approvals directly.",
        ContextPolicyId("openspec-planning-revision"), "authoring-result-v1",
        RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, listOf("candidate/**")),
    )
    val tasksAuthor = RoleDefinition(
        RoleId("openspec-tasks-author"), "1", "Draft or revise the OpenSpec task artifact",
        "Follow the supplied OpenSpec task instructions and approved planning bindings. Write only the declared task " +
            "targets below candidate/ and return the structured result envelope. Do not execute tasks, edit source files, " +
            "or change approvals directly.",
        ContextPolicyId("openspec-tasks-authoring"), "authoring-result-v1",
        RolePermissions(true, emptyList(), true, false, ShellMode.SAFE_READ_ONLY, listOf("candidate/**")),
    )
    val output = OutputContract("authoring-result-v1", SCHEMA)
}

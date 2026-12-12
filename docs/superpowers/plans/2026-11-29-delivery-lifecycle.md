# Delivery Lifecycle Implementation Plan

Status: active. Implement in small RED → GREEN slices from the [delivery design](../specs/2026-11-29-delivery-lifecycle-design.md). Do not expose delivery commands before their gates and recovery semantics are tested.

## Task 1: Read-only OpenSpec apply-task contract (implemented)

Files: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/{OpenSpecCli,OpenSpecCliJson,ProcessOpenSpecCli}.kt`, existing process/JSON/compatibility tests, `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/FakeOpenSpecCli.kt`.

1. Add minimal DTOs for apply state, task, progress, and contained context paths; extend `OpenSpecCli` with `applyInstructions(root, changeId)`. No delivery state or CLI command yet.
2. Write decoder/process tests for ordered ready tasks, blocked missing artifacts, all-done tasks, duplicate/invalid IDs, inconsistent counts/state, stringified booleans, path traversal/symlink escapes, malformed JSON, and nonzero command exit. Add a real-CLI opt-in test for 1.13.2. Run focused tests and record RED.
3. Implement by reusing the bounded process runner, duplicate-key scanner, strict primitives, and path containment helpers. Do not persist raw output or probe a new change.
4. Run `:sdd-openspec:test :sdd-openspec:openspecCompatibilityTest :sdd-cli:compileTestKotlin`, record GREEN and any real-version limit.

## Task 2: Approved delivery input and task selection (implemented and reviewed)

Kimi Code CLI may implement this task in the local worktree using the [development handoff](../../development/kimi-development-handoff.md). Codex owns independent review, verification, and acceptance. Kimi is not a harness runtime dependency or built-in provider.

Files: `sdd-core` delivery contracts/decider and tests; `sdd-cli` projection tests.

Define one `DeliveryInput` linked to all three current `ApprovalDecision` subjects, ordered normalized tasks, schema graph hash, and repository snapshot. The pure decision returns blocked/first pending/all-done-needs-final-gates, never implementation success from a checkbox. Tests first prove stale subjects, changed task identity/order, missing task tracking, and skip behavior. Compose from existing authoring stores and apply DTOs; do not duplicate approval persistence.

## Task 3: Durable delivery start and read-only status (implemented and reviewed)

The approved task baseline is now captured in a receipt after the freshness and retry tests were RED. Codex reviewed the result and removed a single-use store interface through a Kimi correction round.

Add an explicit delivery-start command and versioned state/receipt linked to approved bindings. Test identical retry, stale source, changed tasks/schema, missing runtime recovery, and no mutation from status. `next` keeps returning authoring `READY_FOR_DELIVERY` until this separate entry point is invoked. Keep old authoring JSON unchanged.

## Task 4: Contract/test-author and RED evidence

Next implementation handoff for Kimi. Keep source implementation, task checkbox mutation, review, and archive outside this slice.

Export a neutral per-task test-author package through the generic adapter. Test requested test paths/scopes and result validation before accepting a role output. Run only named commands from `ProjectProfile`; add bounded output/time limits and record command ID, exit/output digests, and source snapshot. Focused RED must distinguish genuine test failure from launch/timeout/environment errors; unresolved ambiguity pauses for user decision.

## Task 5: Implementation, GREEN, and task progress

Export implementation package only after current RED evidence. Validate changed paths against declared scopes, run the same named test command and required project checks, then record GREEN. A reviewer gate precedes a hash-checked checkbox update. Test stale evidence, external source writes, changed test command, task text drift, interrupted checkbox write, and identical retry.

## Task 6: Independent review and correction

Add a read-only reviewer role with structured findings bound to code/test diff and evidence. Clean review closes the task; findings schedule a bounded correction execution followed by fresh tests and review. Test missing/invalid findings, retry limit, changed source during review, and user pause.

## Task 7: Final verification and explicit archive

All task checkboxes, current named project tests, strict OpenSpec validation, full-change review, and explicit snapshot-bound user approval are required. Add opt-in real-CLI checks for apply/all-done and archive in an isolated repository. Archive must be a separate command with preflight, expected path/hash set, receipt/retry, and no automatic commit/push. Test interruption and external edits before claiming completion.

## Task 8: Agent projection, bilingual guide, full verification

Extend the neutral skill with a separate delivery invocation; preserve the authoring skill's stop at `READY_FOR_DELIVERY`. Document installation, permissions, test evidence, review, correction, final approval, archive, and recovery in English/Russian. Run affected tests, complete `clean check`, real OpenSpec compatibility tasks, dependency inspection, doc parity, staged-diff review, and the pre-push secret guard. Commit locally; push only on explicit request and after rechecking the exact outgoing objects.

## Verification discipline

For each task: define DTO/interfaces before behavior; add a failing test and capture its actual RED result; implement only enough for GREEN; run the narrow affected suite; record commands and limitations in `docs/development/red-green-log.md`. Broaden once at a completed slice or for a concrete regression. No new module, parser, LLM SDK, DI container, or database without evidence that the existing boundaries cannot serve the requirement.

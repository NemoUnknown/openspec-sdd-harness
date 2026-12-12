# Delivery Lifecycle Design

Status: implementation design for the phase after `READY_FOR_DELIVERY`. The first implementation slice is read-only OpenSpec apply-task discovery; later gates in this design are not current CLI capabilities.

## Goal and boundary

Carry one approved OpenSpec change through implementation, tests, independent review, correction, final verification, and an explicitly requested archive. Keep the workflow agent-neutral and resumable from repository files. The existing authoring command must continue to stop at `READY_FOR_DELIVERY` until a separate delivery entry point is implemented.

The input is the exact three approved authoring checkpoint subjects, the current OpenSpec schema/graph, the task artifact, and a fresh Git/OpenSpec snapshot. A changed subject or unreviewed source drift blocks delivery start. No role infers approval from prose, a checkbox, a model response, or a successful command alone.

## Existing code to reuse

- `AuthoringDecider`, `currentDeliveryDecisions`, and `AuthoringFreshnessStore` establish the approved boundary; avoid a second approval store.
- `OpenSpecCli` and `BoundedOpenSpecRunner` already provide contained, bounded, explicit-argument process calls and strict JSON decoding.
- `GenericExecutionExporter`, `GenericExecutionReader`, `GenericSubmissionService`, `RolePermissions`, `FileRuntimeStore`, and `ChangeLock` provide execution and recovery mechanics.
- `ProjectProfile.commands: Map<CommandId, NamedCommand>` is the existing named-command boundary. No workflow-authored shell script or new command DSL is needed.
- The current local-agent integration is a projection of a neutral repository skill. Delivery roles must not include Claude/Qwen-specific workflow logic.

## OpenSpec apply-task input

Use `openspec instructions apply --change <id> --json` as a **read-only** source for task order and progress. OpenSpec 1.13.2 returns `state` values `blocked`, `ready`, and `all_done`, ordered `tasks` with `id`, `description`, and `done`, plus `progress`, `contextFiles`, `missingArtifacts`, and `taskTrackingConfigured`. Normalize absolute context paths to contained paths under the current change root; never persist the executable path, raw CLI output, arbitrary absolute paths, or environment values. Duplicate task IDs, inconsistent counts, invalid booleans, path escapes, and contradictory states are typed output failures. The first slice adds only this adapter contract and a real 1.13.2 compatibility test.

Task IDs and descriptions are stable only while the approved task content is stable. The delivery state binds the original approved task hash, the ordered task ID/description list, and the three checkpoint subjects. Checkbox changes performed through delivery may change `tasks.md` bytes but must preserve task identities and descriptions. Any other task edit or schema-graph drift stops the workflow for reconciliation with the user.

## Delivery state and decision flow

Create a separate versioned delivery state under ignored `.sdd/runtime/`, keyed by change ID and linked to the immutable authoring checkpoint subjects. Write it atomically after evidence and decisions. A fresh clone can reconstruct the approved boundary from committed authoring files, then start a new execution without treating old runtime receipts as portable.

For each incomplete OpenSpec task, use this deterministic order:

1. Select the first pending task from the normalized OpenSpec list. If OpenSpec reports `blocked`, stop with the named missing artifacts; if it reports `all_done`, require final gates rather than claiming completion.
2. Export a contract/test-author execution package with repository read and narrowly scoped test-file writes. Its result identifies intended behavior, test paths, and the named test command.
3. Run the named test command under a bounded process runner. Record a genuine failing result, output digest, command ID, and repository snapshot. A launch error, timeout, missing tests, or unrelated environmental failure is not accepted as RED evidence; the user or a reviewer must resolve ambiguity.
4. Export implementation work with the approved task, contract, and RED evidence. Source writes occur under the agent client's normal permission prompts and declared scopes. The harness validates submitted paths and changed content against the execution manifest; it does not claim OS-level sandboxing.
5. Run the same named tests to GREEN, then any required project test commands. Store exit code and output digests with the source snapshot; do not treat a stale test result as current evidence.
6. Export a read-only reviewer role with the approved spec/design, source/test diff, and evidence. Structured findings route back to correction; a clean review and re-run tests close the task. Limit retries and stop for user input when the loop cannot converge.
7. Mark the task complete only after evidence and review gates. Update its checkbox through a receipt-backed, hash-checked write to `tasks.md`; do not rewrite other task text. A retry observes the recorded receipt and does not duplicate progress.

Keep each role contract limited to its input/job/output. The engine owns transitions and does not accept a role's claim that it may skip tests, review, or approval.

## Final gates and archive

After all tasks are complete, require current named project tests, strict OpenSpec change validation, a read-only final review of the complete change, and an explicit user decision bound to the final Git/OpenSpec snapshot. `openspec instructions apply` reporting `all_done` is necessary but insufficient. A skipped or unavailable check is not a pass.

Archive is a separate user-invoked command after final approval. `openspec archive` mutates `openspec/specs/` and moves the change, so the harness must preflight its capabilities, record the expected paths and hashes, lock the change, and use an interruption-safe receipt before invoking it. Never run archive automatically from `next` or from a skill. No automatic commit, push, pull request, or external publication is part of delivery.

## Invalidation and recovery

Every execution and test result binds the approved authoring subjects, schema graph, task identity/list, Git revision/snapshot, and relevant OpenSpec files. An unrelated source edit, changed task text, changed test command, or changed schema invalidates dependent evidence. Existing valid work remains visible as history; the next action is recalculated rather than silently reused. Read-only `status` must never write Git index, runtime files, or OpenSpec files.

Use the existing per-change lock for mutations. Persist an operation receipt before source/task/archive writes, then evidence, then state last. On interruption, retry the identical command and verify original request identity and on-disk bytes before resuming. External edits are never overwritten by recovery.

## First slice acceptance

The first slice is complete when `OpenSpecCli.applyInstructions` returns a small normalized DTO for `blocked`, `ready`, and `all_done`; the fake and process adapters implement it; malformed/malicious JSON is rejected; and an opt-in test passes against the installed OpenSpec 1.13.2 CLI. It makes no repository mutation and exposes no implementation command. Later slices follow the implementation plan.

## Explicit limits

OpenSpec 1.9.x and other versions are not yet certified. The existing generic adapter's permissions are logical contracts, not a filesystem sandbox. Named test execution and archive require their own bounded, recoverable implementation before this design is advertised as a complete delivery workflow.

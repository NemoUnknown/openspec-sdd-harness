# Continuation Guide

## Prerequisites

- JDK 21
- Git
- Network access to Maven Central on the first build

Use the checked-in Gradle wrapper. IntelliJ IDEA is optional; no step depends on an IDE or chat history.

## Start a fresh session

1. Read the architecture, ADR, current artifact/evidence/gate state design, and implementation plan linked from `README.md`.
2. Run `git status --short --branch` and preserve unrelated changes.
3. Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check`.
4. Use `docs/development/red-green-log.md` as the durable TDD record. Continue the approved authoring plan at the boundary below; a new spec is needed only for scope outside that plan.

Repository-owned files override remembered chat context.

## Modules

- `sdd-core`: IDs, failures, workflow decisions, revision contracts.
- `sdd-agent-api`: role, permission, execution-package, and adapter contracts.
- `sdd-agent-generic`: atomic package export and structured submission.
- `sdd-agent-local-cli`: compiled Claude Code/Qwen Code detection, deterministic repository integration projections, ownership verification, and diagnostics.
- `sdd-openspec`: safe OpenSpec change-file boundary.
- `sdd-vcs-git`: Git revision and changed-path evidence.
- `sdd-profile-api`: profile and discovery contracts.
- `sdd-profile-java-spring`: deterministic Java/Spring evidence discovery.
- `sdd-cli`: argument routing and concrete composition.
- `sdd-testkit`: real repository fixtures and deterministic test support.

The local CLI integration dependency direction is `sdd-cli -> sdd-agent-local-cli -> sdd-agent-api -> sdd-core`. Core, workflows, OpenSpec, and VCS modules remain unaware of Claude Code, Qwen Code, native skill locations, and detection.

## Repository-local CLI agent integration

`sdd init` detects only compiled built-in providers: `claude --version` for Claude Code and `qwen --version` for Qwen Code. Lookup follows `PATH` with explicit argument lists; it does not invoke a shell. Probes are bounded to five seconds and 64 KiB of combined output. Generated/committed integration files must not contain credentials, environment values, absolute executable paths, local CLI versions, or pre-approved tools.

The committed layout is provider-dependent:

```text
.sdd/
  agent-integration.json
  skills/sdd-feature.md
.claude/skills/sdd-feature/SKILL.md
.qwen/skills/sdd-feature/SKILL.md
```

The manifest is version `1` and records generator version `1`, the neutral contract hash, and only the generated ownership plan. `.sdd/skills/sdd-feature.md` is the complete neutral procedure; native `SKILL.md` files are generated provider projections that load it. `sdd init --check` and `sdd doctor` are read-only. A valid manifest permits safe regeneration of recorded generated files; drift is typed and non-mutating. `sdd init --force` is limited to the valid recorded ownership plan, rejects path/symlink escapes, preserves sibling files, and never deletes integration files.

The agent-facing JSON protocol emits one UTF-8 object on stdout with `formatVersion: 1`; `doctor`, `status`, `next`, and `submit` have success/domain-failure/usage envelopes and preserve exit codes `0`/`1`/`2`. The generated skill processes at most ten `next` outcomes per invocation. It stops for user input, approval actions, specification/design conflicts, permission errors, stale/invalid/corrupt/immutable inputs, unsupported response versions, completion, and the ten-action limit. It retains normal client permission prompts and follows manifest permissions; it does not directly edit generated integration or harness state.

## Runtime layout

```text
.sdd/runtime/
  executions/<execution-id>/
    task.md
    manifest.json
    output.schema.json
    context/
    result.json
    submission.json
  artifacts/<artifact-id>.json
  evidence/<evidence-id>.json
  state/<change-id>.json
  locks/<change-id>.lock
```

Runtime content is ignored by Git. State files use a JSON envelope with `formatVersion: 1`; unknown versions and malformed content fail without migration or mutation. State replacement uses a temporary sibling followed by an atomic move. Artifact and evidence metadata are immutable create-new records: identical bytes are idempotent and different content under the same deterministic ID is a conflict.

## Workflow and gate rules

The legacy built-in workflow is `feature` version `1`, with stage `project-exploration`, action `ExecuteRole(project-explorer)`, and gate `project-context-valid`. Started authoring changes additionally follow the proposal and question-review paths described below. `next` reuses an active execution only when its workflow, role, schema, repository, and complete sorted OpenSpec fingerprint still match; changed inputs supersede it and preserve attempt history.

A submission is structurally accepted before gate evaluation. Only status `COMPLETED`, matching workflow and output schema, a fresh repository snapshot, an unchanged OpenSpec path/hash set, and an empty `userIntentGaps` list can satisfy the gate. Any valid non-`COMPLETED` status or freshness mismatch persists an artifact and a blocked evaluation but creates no positive evidence and does not complete the action.

Accepted-but-blocked `submit` is command success with exit code `0`. It means the submitted result was durably processed, not that the workflow advanced. Because the action remains incomplete, the role is normally `Ready`: the following `next` creates a new attempt and returns exit code `0`. Exit code `1` is reserved for genuine `Blocked` or `NoActionAvailable` decisions. `status` explains the persisted state without taking the mutation lock or changing runtime bytes.

## Recovery ordering

While holding the per-change lock, submission recovery proceeds in this order:

1. Create or verify `submission.json`, then create or repair the immutable `result.json`.
2. Create or verify immutable artifact metadata.
3. Recapture Git and OpenSpec inputs and evaluate the gate.
4. Create or verify positive evidence only for a satisfied gate.
5. Atomically replace the per-change state snapshot last.

An identical retry resumes at the first missing durable record, preserves the receipt's original `acceptedAt`, and does not duplicate immutable records. Different content for an existing immutable ID is rejected. The command prints success only after the final state write succeeds.

## Current authoring boundary (Tasks 9–10)

For a started change, `next` dispatches project exploration, proposal authoring, then `question-reviewer` after the proposal is approved. The reviewer can confirm an empty question list with `COMPLETED`, or return 1–32 typed questions with `NEEDS_USER_INPUT`. The latter persists a question round and makes `next` return its ID, SHA-256 hash, ordered questions, answer schema version, and file-based command. `answer <change-id> --file <answers-file>` accepts exactly one answer for every current question. The answer file uses `{ "formatVersion": 1, "roundId": "…", "roundHash": "…", "answers": [{ "questionId": "…", "value": "…" }] }`; it must be at most 64 KiB. Put it outside the repository or under ignored `.sdd/runtime/` so it does not change the tracked source snapshot while answering. An identical answer retry is safe; changed answers, stale hashes, source drift, and incomplete or invalid sets are rejected. The typed question set, rather than prose in a model summary, controls the pause.

The core decider selects mapped requirements before mapped design, then other task ancestors; it chooses the first ready artifact within each group by ID. Task 11 added the neutral `openspec-artifact-author` and `openspec-planning-reviser` roles, planning approval and rejection, and follow-up question resumption through the CLI. The Task 10 plan's illustrative `specs-author` role name was superseded by the compiled neutral role with the actual artifact ID in its execution contract.

## Acceptance evidence map

1. No new module or dependency: Task 9 `:sdd-core:dependencies`, `:sdd-agent-generic:dependencies`, and `:sdd-cli:dependencies` reports, plus the complete `clean check`.
2. Core dependency neutrality: the Task 9 `:sdd-core:dependencies` report and `ProjectContextGateEvaluatorTest`/`WorkflowStateUpdaterTest`, which exercise core contracts without adapter fixtures.
3. Immutable result artifact: `SubmissionWorkflowAcceptanceTest.fresh completed submission persists artifact evidence and completed workflow state` and `FileRuntimeStoreTest.saves identical artifact and evidence idempotently but rejects conflicts`.
4. Fresh completed gap-free evidence only: `ProjectContextGateEvaluatorTest` and the status/freshness/gap cases in `SubmissionWorkflowAcceptanceTest`.
5. Reproducible evidence binding: `SubmissionWorkflowAcceptanceTest.fresh completed submission persists artifact evidence and completed workflow state` asserts literal artifact linkage plus workflow, schema, commit, snapshot, and OpenSpec bindings.
6. Versioned atomic workflow state: `FileRuntimeStoreTest.round trips active and blocked attempts with version one`, `rejects unknown state version without changing bytes`, and `rejects malformed state without changing bytes` protect versioning and non-mutating rejection. Atomic replacement is source-inspected in `FileRuntimeStore.writeReplacing`, which writes a complete temporary sibling and calls `Files.move` with `ATOMIC_MOVE` and `REPLACE_EXISTING`; the current suite does not claim to behaviorally prove the operating-system atomicity guarantee.
7. State-aware idempotent `next`: `NextWorkflowAcceptanceTest.first next creates one active execution and persists feature state`, `unchanged repeated next reuses active execution without allocating another package`, both changed-input cases, and the completed follow-up in the fresh-submission test.
8. Blocked submit succeeds without advancement: `SubmissionWorkflowAcceptanceTest.every non completed role status is accepted as artifact but blocks completion` and its stale/gap cases assert exit code `0`, no evidence, and no completed action.
9. Read-only explanatory status: all projections in `StatusCommandAcceptanceTest` compare complete runtime entry/byte snapshots before and after the command.
10. Idempotency and conflicts: `GenericSubmissionServiceTest.identical resubmission is idempotent and conflicting content is rejected`, `FileRuntimeStoreTest.saves identical artifact and evidence idempotently but rejects conflicts`, and the retry/current-target cases in `SubmissionWorkflowAcceptanceTest`.
11. Traversal, symlink, corrupt state, and concurrency: named containment tests in `FileOpenSpecChangeSourceTest`, `GenericExecutionExporterTest`, `GenericExecutionReaderTest`, and `FileRuntimeStoreTest`; corrupt-state tests in `FileRuntimeStoreTest`; `ChangeLockTest.serializes same change within one JVM` asserts two successful protected entries execute serially.
12. Confirmed RED/GREEN and clean build: the per-task cycles in `docs/development/red-green-log.md` and the Task 9 complete `clean check`.

## Verification

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test \
  :sdd-agent-generic:test \
  :sdd-cli:test \
  :sdd-openspec:test \
  :sdd-vcs-git:test

GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check
git diff --check
git status --short
```

## Current authoring boundary and next task

Tasks 1–12 of the approved [authoring lifecycle plan](../superpowers/plans/2026-09-12-openspec-authoring-lifecycle.md) are implemented on `codex/openspec-authoring-continue`. The [design](../superpowers/specs/2026-09-11-openspec-authoring-lifecycle-design.md) remains the authority. `sdd start` provides recoverable intake; execution packages carry optional authoring contracts and a `candidate/` directory. Generic submission delegates role-specific parsing to a caller-supplied validator. Legacy project-explorer receipts remain readable.

The CLI-layer authoring validator checks versioned envelopes, artifact identities, operation ownership, target containment, candidate symlinks, byte/count limits, and typed questions. Started changes dispatch `proposal-author` after a satisfied project context. `submit` publishes its validated candidate and records an immutable proposal artifact/evidence pair before the durable authoring revision. `next` presents `proposal-approved` with exact file hashes; `approve` and `reject --feedback-file` record explicit decisions. Rejection schedules revision 2 and refuses a byte-identical replacement. An approved proposal leads to structured question review, then neutral authoring of requirements, design and any additional task ancestors. Planning rejection runs one bundle reviser; changed artifact bindings receive new revisions, while unchanged artifacts retain theirs. Questions from an artifact or bundle revision pause execution and resume the same requested revision after answers. Unstarted changes retain the original completion behavior.

The Task 8 publication service validates an isolated OpenSpec mirror, freezes candidate/backup bytes, and persists a version-1 receipt under `.sdd/runtime/promotions/`. It publishes per-file atomic moves/deletes only after checking every old-or-new state. Unexpected bytes, symlinks, changed requests, or damaged snapshots are conflicts. Unchanged files from the previous revision remain in the binding set and are rechecked. Complete temporary payloads are installed without replacing an existing winner; interrupted preparation stays in ignored runtime rather than poisoning a deterministic slot. This requires hard-link support on the repository filesystem and same-filesystem payload installation; it is process-interruption recovery, not a power-loss durability guarantee.

Continue with **Task 13: manual-edit and configuration-drift reconciliation**. Task 12 added `openspec-tasks-author`, task revisions, `tasks-approved`, and a read-only `READY_FOR_DELIVERY` projection in `next` and `status` with all three checkpoint subjects. The terminal projection starts no implementation action and does not change task checkboxes. Preserve the same lock, freshness, and state-last publication ordering. The [OpenSpec 1.13.2 compatibility evidence](openspec-1.13.2-compatibility.md) supplies the adapter/start baseline; real mirror validation and the full authoring flow have not yet been exercised against that CLI, and 1.9.x support is not established. A runtime freshness record captures the post-publication repository/OpenSpec snapshot before durable state replacement. Direct approval refuses later drift; `next` supersedes the published proposal and repeats project exploration. Durable `authoring-state.json` is excluded from Git source snapshots, while the committed intake still participates. A fresh clone without the runtime freshness record conservatively requires re-exploration; preserve this behavior until a portable baseline is designed.

Deferred non-blocking Task 7 test additions: exact positive boundaries at 128 operations, 32 questions, and 4 MiB aggregate candidate bytes. A completed empty question review and ordinary rejection/acceptance cases are covered. A separate delivery-lifecycle design is still required for source implementation, review, correction loops, and final gates.

Deferred Task 8 review minor: failed cleanup after durable `COMPLETE` remains non-fatal and preserves unexpected entries, but does not yet emit a bounded diagnostic. Add a path-safe warning when composing the next CLI slice; do not turn successful publication into a failure.

Recovery uses the original `PromotionRequest`, including the previous revision's bindings. After a state-last interruption, reconstruct that original identity from execution/history rather than substituting the newly persisted revision as `previousBindings`.

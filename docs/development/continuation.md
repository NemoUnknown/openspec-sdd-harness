# Continuation Guide

## Prerequisites

- JDK 21
- Git
- Node.js 20.19.0+ and OpenSpec CLI 1.13.2 for the last verified authoring and opt-in real compatibility checks. OpenSpec 2.x npm installation needs Node.js 22.20.0+; see the [version note](openspec-version-and-project-findings.md) before upgrading.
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
- `sdd-openspec`: contained change-file boundary and bounded OpenSpec CLI adapter.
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

The agent-facing JSON protocol emits one UTF-8 object on stdout with `formatVersion: 1`; `start`, `doctor`, `status`, `next`, `submit`, `answer`, `approve`, and `reject` preserve exit codes `0`/`1`/`2` for success/domain failure/usage. Doctor reports OpenSpec capability status without recording executable details. The neutral skill processes at most ten `next` outcomes per invocation, pauses for explicit user answers and decisions, and stops at `READY_FOR_DELIVERY`. It retains normal client permission prompts and follows manifest permissions; it does not directly edit generated integration, harness state, canonical OpenSpec files, or repository sources.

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

## Current authoring lifecycle

The completed authoring flow is documented in the [English](../guides/feature-lifecycle.md) and [Russian](../guides/feature-lifecycle.ru.md) guides. A started change passes project exploration, proposal authoring and `proposal-approved`, typed question review and explicit answers, requirements and design authoring with `planning-approved`, tasks authoring with `tasks-approved`, then `READY_FOR_DELIVERY`. Artifact ordering follows the current OpenSpec schema graph; the built-in spec-driven schema selects specs before design. Rejection schedules a changed revision, and a question from an artifact or planning reviser pauses and resumes the same requested revision.

Authoring candidates are written only below the execution's `candidate/` directory and submitted through the version-1 structured result envelope. Publication uses a contained mirror, a durable promotion receipt, immutable artifact/evidence records, and state-last replacement. OpenSpec 1.13.2 validates a complete change once specs exist. Before that, its single expected missing-delta finding is allowed only while the schema's specs artifact remains incomplete; every other finding blocks publication. The real opt-in CLI lifecycle test covers proposal, question review, specs, design, tasks, all three decisions, and the terminal boundary.

`status` is read-only and projects current authoring roles, questions, approvals, external-edit reconciliation, and delivery readiness. Valid manual edits to declared OpenSpec targets are recorded as external revisions by `next` or a decision command. Unrelated repository edits, invalid targets, graph drift, and stale approval subjects are rejected or require fresh exploration. A fresh clone without runtime freshness data may require exploration again. Unstarted changes retain the original project-exploration behavior.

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

## Current boundary and next task

Tasks 1–15 of the approved [authoring lifecycle plan](../superpowers/plans/2026-09-12-openspec-authoring-lifecycle.md) are implemented on `codex/openspec-authoring-continue`. The [design](../superpowers/specs/2026-09-11-openspec-authoring-lifecycle-design.md) and [RED/GREEN record](red-green-log.md) remain durable project memory. The real adapter/start evidence is in [OpenSpec 1.13.2 compatibility](openspec-1.13.2-compatibility.md); the opt-in full lifecycle test extends that evidence to the terminal authoring state. Compatibility with OpenSpec 1.9.x or other versions is unverified.

`READY_FOR_DELIVERY` is a planning handoff, not implementation completion. The [delivery design](../superpowers/specs/2026-11-29-delivery-lifecycle-design.md) and [implementation plan](../superpowers/plans/2026-11-29-delivery-lifecycle.md) define the remaining gates. Tasks 1–3 add read-only OpenSpec apply instructions, a pure approved-input decision, and separate `sdd delivery start <change-id>` / `sdd delivery status <change-id>` commands. Start stores a versioned receipt and state under ignored `.sdd/runtime/delivery/`; status reads without writing. Authoring `next` and `status` still stop at `READY_FOR_DELIVERY`. No harness command performs source implementation, automated feature review, OpenSpec apply, or archive. Task 4 (contract/test-author and RED evidence) is next. Preserve the approval hashes and task checkboxes until later delivery gates are implemented.

Kimi Code CLI is the requested implementation executor for subsequent delivery tasks. Codex remains responsible for review and acceptance; see the [local development handoff](kimi-development-handoff.md). This does not register Kimi as a built-in `sdd init` provider. Only Claude Code and Qwen Code are currently built in.

Deferred non-blocking coverage: exact positive boundaries at 128 operations, 32 questions, and 4 MiB aggregate candidate bytes. Promotion cleanup failures after durable `COMPLETE` remain non-fatal without a bounded diagnostic. The agent CLI descendant-output test now checks the bounded deadline and accepts either a timeout or successful completion if the reader reaches EOF early; see the latest RED/GREEN entry. Earlier failures and the separate OpenSpec process-timing cases remain recorded in the historical log.

Recovery of a state-last interrupted publication uses the original `PromotionRequest`, including the previous revision's bindings. Reconstruct that original identity from execution/history rather than substituting newly persisted bindings. Never manually edit runtime receipts to recover.

Before Task 4 or an OpenSpec upgrade, review the [current version and cross-chat findings](openspec-version-and-project-findings.md). The design-only increments discussed in other project chats are not evidence of implemented code.

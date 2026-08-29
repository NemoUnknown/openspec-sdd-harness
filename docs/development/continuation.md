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
4. Use `docs/development/red-green-log.md` as the durable TDD record. Create a new approved spec before extending the continuation boundary below.

Repository-owned files override remembered chat context.

## Modules

- `sdd-core`: IDs, failures, workflow decisions, revision contracts.
- `sdd-agent-api`: role, permission, execution-package, and adapter contracts.
- `sdd-agent-generic`: atomic package export and structured submission.
- `sdd-openspec`: safe OpenSpec change-file boundary.
- `sdd-vcs-git`: Git revision and changed-path evidence.
- `sdd-profile-api`: profile and discovery contracts.
- `sdd-profile-java-spring`: deterministic Java/Spring evidence discovery.
- `sdd-cli`: argument routing and concrete composition.
- `sdd-testkit`: real repository fixtures and deterministic test support.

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

The built-in workflow is `feature` version `1`, with stage `project-exploration`, action `ExecuteRole(project-explorer)`, and gate `project-context-valid`. `next` reuses an active execution only when its workflow, role, schema, repository, and complete sorted OpenSpec fingerprint still match; changed inputs supersede it and preserve attempt history.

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
  :sdd-agent-generic:test \
  :sdd-cli:test \
  :sdd-openspec:test \
  :sdd-vcs-git:test

GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check
git diff --check
git status --short
```

## Next design boundary

The next increment needs a new approved design for roles after `project-explorer`, repository-defined workflow loading, or a full gate invalidation graph. This increment deliberately does not migrate persisted workflow state, add a universal workflow DSL, or generalize the CLI-owned store and application services before a second production consumer exists.

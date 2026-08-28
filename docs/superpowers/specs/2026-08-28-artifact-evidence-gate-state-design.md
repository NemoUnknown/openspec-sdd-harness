# Artifact, Evidence, Gate, and Workflow State Design

## Status

Approved in the design conversation on 2026-08-28. This document defines the second vertical increment of the agent-agnostic OpenSpec SDD Harness and is the repository-owned review point before implementation planning.

## Context

The first increment proves that `sdd next <change>` can export a reproducible `project-explorer` execution package and that `sdd submit <execution-id> <result.json>` can validate and save a structured result. It also defines neutral workflow contracts and a deterministic `NextActionDecider`.

The current implementation stops at `result.json`. It does not register the result as a domain artifact, bind deterministic evidence to the execution inputs, evaluate `project-context-valid`, persist change workflow state, or use that state to drive later `next` calls. This increment closes that gap without introducing a complete workflow language or another infrastructure module.

## Goal

Prove this vertical path:

```text
sdd next <change>
  -> load persisted change state
  -> decide the next workflow action
  -> reuse or create a reproducible project-explorer execution

sdd submit <execution-id> <result.json>
  -> save the structurally valid role result
  -> register an immutable project-context artifact
  -> compare current inputs with the execution manifest
  -> evaluate project-context-valid
  -> create positive evidence when the gate is satisfied
  -> atomically persist the new workflow state

sdd status <change>
  -> report the current execution, gate decision, blocking reasons,
     and next workflow action without mutating runtime data
```

The CLI remains the workflow authority. A role result is an artifact; it never becomes gate evidence merely because an agent labels it complete.

## Non-goals

- A complete feature lifecycle or roles after `project-explorer`.
- Repository-defined workflow YAML or a universal workflow parser.
- A universal JSON Schema implementation.
- OpenSpec CLI version compatibility.
- Event sourcing, state migrations beyond rejecting unknown versions, or runtime cleanup.
- New agent adapters, direct model calls, or operating-system sandboxing.
- A new application or file-storage Gradle module before there is a second consumer.
- Treating negative gate evaluations as evidence that satisfies another gate.

## Alternatives

### Chosen: per-change snapshot without new modules

Core owns neutral evidence, gate, and state decisions. The CLI module owns an internal application layer and repository-local file adapters. Immutable artifact and evidence metadata are written before a single atomic per-change state snapshot.

This gives the current CLI one deterministic source of state without adding modules or dependencies for hypothetical clients. Application and storage code may be extracted later only when another consumer creates evidence for a stable boundary.

### Add application and storage modules now

Dedicated `sdd-application` and `sdd-storage-file` modules would create cleaner packaging immediately, but both would have one consumer and introduce public boundaries that current behavior does not require.

### Append-only event log

An event log would maximize auditability and allow state replay. It would also require event versioning, reducers, recovery rules, and compaction decisions that do not help prove the current gate.

## Module Responsibilities

### `sdd-core`

Core adds neutral immutable contracts for:

- evidence binding;
- gate decisions and stable block reasons;
- the persisted state value used by workflow decisions;
- the input to the pure `ProjectContextGateEvaluator`.

The evaluator receives already-normalized booleans and hashes. In particular, it receives whether the role outcome represents completion rather than depending on `RoleResultStatus` from `sdd-agent-api`. Core therefore retains its existing dependency direction and knows no JSON, files, Git, OpenSpec, agent type, or CLI command.

Representative concepts are:

```kotlin
enum class GateDecision { SATISFIED, BLOCKED }

enum class GateBlockReason {
    ROLE_NOT_COMPLETED,
    STALE_REPOSITORY,
    STALE_OPENSPEC,
    WORKFLOW_VERSION_MISMATCH,
    OUTPUT_SCHEMA_MISMATCH,
    UNRESOLVED_USER_INTENT,
}

data class GateEvaluation(
    val gateId: GateId,
    val decision: GateDecision,
    val artifactId: ArtifactId,
    val evidenceId: EvidenceId?,
    val reasons: Set<GateBlockReason>,
)
```

A satisfied evaluation has one evidence ID and no reasons. A blocked evaluation has no evidence ID and at least one reason. The evaluator reports every applicable reason in deterministic enum order rather than stopping at the first failure.

Positive `Evidence` binds:

- its evidence and gate IDs;
- the source artifact ID and content hash;
- the producing execution ID;
- workflow and output schema identities;
- repository snapshot hash;
- the complete sorted OpenSpec input path/hash set;
- creation time for audit only.

Timestamps do not participate in freshness or deterministic IDs.

The persisted domain state contains the change and workflow identity, completed actions, satisfied gates, active execution when one exists, attempt summaries, and the most recent gate evaluation. File format metadata is owned by the file adapter, not by the domain value.

### `sdd-agent-generic`

`GenericSubmissionService` continues to enforce the generic submission boundary. It validates and atomically stores a submitted result, then returns a typed receipt containing the execution ID, content hash, result location, and normalized role status.

The receipt persisted in `submission.json` also fixes `acceptedAt` on the first accepted write. The service atomically creates that receipt, including the submitted content hash, before moving the immutable `result.json` into place. It returns success only when both files exist and agree. If a process stops between those writes, an identical retry reads the original receipt and completes the missing result write; different content conflicts with the recorded hash.

It does not evaluate gates, capture repository state, read OpenSpec, choose the next action, or persist workflow state. Identical repeated content remains idempotent; different content for the same completed execution remains a conflict.

### `sdd-vcs-git`

`RepositoryRevision` gains a deterministic `snapshotHash`. Commit ID plus changed path names are insufficient: editing the contents of an already dirty path can leave both unchanged.

The Git adapter calculates the snapshot from a canonical sequence containing:

- the current commit ID;
- Git status for each changed entry;
- normalized path names, including both sides of renames and copies;
- a content hash for each existing changed worktree entry;
- an explicit marker for deleted entries.

The canonical records are sorted before the aggregate SHA-256 is calculated. Ignored runtime content under `.sdd/runtime` is not included. The existing sorted `changedPaths` remain available as human-readable evidence.

### `sdd-cli`

Command parsing and rendering remain thin. Internal application services coordinate existing interfaces and the runtime file adapters:

- `NextWorkflow` loads state, invokes `NextActionDecider`, and reuses or creates an execution;
- `SubmissionWorkflow` registers the accepted result, recaptures inputs, evaluates the gate, creates evidence when allowed, and saves state;
- `StatusQuery` reads state and computes the next action without mutation;
- runtime repositories store artifacts, evidence, and state under `.sdd/runtime`.

These are internal implementation boundaries, not new public framework abstractions. A concrete service is preferred unless a current production collaborator or contract test requires an interface.

## Workflow Definition and State Semantics

This increment uses a built-in workflow version `1` with one stage:

```text
stage: project-exploration
action 0: ExecuteRole(project-explorer)
gate: project-context-valid
```

An absent state file represents the empty initial state; it is not an error. `NextActionDecider` selects the project-explorer action from that state.

The state tracks an active execution and previous attempt summaries separately from completed actions:

- exporting a package makes its execution active but does not complete the action;
- accepting a blocked submission closes that attempt, records the latest blocked evaluation, and leaves the action incomplete;
- a satisfied evaluation completes action `0` and adds `project-context-valid` to the satisfied gates;
- once action and gate are satisfied, `NextActionDecider` returns `Complete` for this one-stage workflow.

The evaluator does not select another action or stage. It only determines whether evidence may be issued for the named gate.

## Input Fingerprint

An execution fingerprint contains:

- workflow ID and version;
- role ID and version;
- output schema ID and hash;
- repository commit ID and snapshot hash;
- the complete sorted OpenSpec context path/hash set.

`sdd next` reuses an unsubmitted active execution only when its stored fingerprint exactly matches the current fingerprint. Otherwise it creates a new execution and retains the old one as an inert historical attempt. An execution package successfully exported before a process failure but never referenced by state may remain as an inert orphan; runtime cleanup is outside this increment.

At submission time, current Git and OpenSpec inputs are captured again. An added, removed, renamed, or content-changed OpenSpec artifact makes the OpenSpec binding stale. A deleted change directory is treated as `STALE_OPENSPEC` for the accepted submission rather than discarding the submitted result.

## Gate Rules

Every structurally valid standard role status is accepted and saved. Only `COMPLETED` maps to `roleCompleted = true` for the core evaluator.

`project-context-valid` is satisfied only if all of the following are true:

1. The submitted execution ID matches the existing execution.
2. The role status is `COMPLETED`.
3. Workflow identity and version match the current built-in workflow.
4. Output schema identity and hash match the expected contract.
5. The current repository snapshot hash matches the manifest.
6. The current OpenSpec path/hash set matches the manifest.
7. `userIntentGaps` is empty.

Execution identity and structural output failures are submission errors and do not produce an artifact. The remaining failed conditions produce a registered artifact plus a blocked gate evaluation. Only a satisfied evaluation creates positive evidence and advances workflow state.

## Write Order, Idempotency, and Recovery

`SubmissionWorkflow` writes in this order while holding the change lock:

1. submission receipt followed by raw `result.json` in the execution directory, treated as one recoverable submission step;
2. immutable artifact metadata;
3. current input capture and gate evaluation;
4. immutable positive evidence, if satisfied;
5. the per-change state snapshot last.

Artifact and evidence IDs are deterministic functions of the execution and their semantic kind. Repeating an identical write is success. Existing content with a different canonical hash is `RUNTIME_CONFLICT`.

Artifact and evidence audit timestamps use the receipt's stable `acceptedAt`; a retry never generates a new timestamp for the same semantic record. This keeps canonical immutable bytes reproducible during recovery.

If the process stops after saving the result, artifact, or evidence but before state replacement, resubmitting the same content resumes the sequence and reconstructs the missing state without duplicating immutable records. No success response is printed until the final state write succeeds.

State is written to a temporary sibling and replaced with an atomic move. The JSON envelope contains `formatVersion: 1`. Unknown versions or structurally corrupt state are rejected; the CLI does not guess, migrate, delete, or rewrite them.

## Runtime Layout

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

Artifact metadata points to the accepted execution result instead of copying its content. Evidence metadata points to the artifact. State points to IDs and contains attempt summaries; it does not embed raw role output.

## Concurrency

Mutating commands acquire an exclusive repository-local file lock for the affected change before reading state and hold it through the final state write. This serializes `next` and `submit` transitions for one change while allowing unrelated changes to proceed independently.

Immutable records use create-new semantics. A byte-equivalent existing canonical record is idempotent; a different record with the same ID is a conflict. `status` relies on atomic state replacement, stays read-only, and does not acquire the exclusive mutation lock.

## Path Safety and Identifiers

Every user-supplied or derived identifier used as a path segment must match one bounded slug grammar before filesystem access:

```text
[A-Za-z0-9][A-Za-z0-9._-]{0,127}
```

This applies to change, execution, artifact, evidence, and gate IDs at the repository runtime boundary. Paths are normalized, must remain beneath their declared root, and are rejected if an existing symlink component escapes that root. Validation occurs before lock or data-file resolution. This closes the current possibility of escaping `.sdd/runtime/executions` with a crafted execution ID.

OpenSpec context paths remain relative multi-segment paths and continue to use the existing dedicated containment and symlink checks rather than the identifier grammar.

## CLI Behavior

### `sdd next <change>`

- `Ready`: reuse a fresh pending execution or export a new one and print its submission instruction.
- `Complete`: print that the current workflow is complete and create no execution.
- `Blocked` or `NoActionAvailable`: print the stable reason and return the existing expected-domain failure exit status.

### `sdd submit <execution-id> <result-file>`

A processed submission returns exit code `0` whether its gate is satisfied or blocked. Output includes the accepted execution and result hash followed by either:

```text
Gate project-context-valid: SATISFIED
```

or a deterministic list such as:

```text
Gate project-context-valid: BLOCKED (STALE_REPOSITORY, UNRESOLVED_USER_INTENT)
```

The accepted-but-blocked exit code reflects that the requested submission operation succeeded; it does not claim that the workflow advanced.

### `sdd status <change>`

The command reports workflow ID/version, current stage, active or last execution, gate decision, block reasons, and the result of `NextActionDecider`. It returns `0` for an absent state by showing the initial ready action. Missing OpenSpec change data, corrupt runtime data, or an unexpected I/O failure uses the standard nonzero domain-error path.

CLI usage errors remain exit code `2`, expected domain failures remain `1`, and successful commands remain `0`.

## Error Model

Existing submission errors retain their meanings:

- `ROLE_OUTPUT_INVALID` for malformed or structurally invalid result JSON;
- `EXECUTION_ID_MISMATCH` when the content names another execution;
- `EXECUTION_ALREADY_COMPLETED` for different content submitted to a completed execution;
- `EXECUTION_NOT_FOUND` when no contained execution exists;
- `IO_FAILURE` for Git and filesystem failures.

This increment adds:

- `INVALID_IDENTIFIER` for an identifier that cannot be used as one safe path segment;
- `RUNTIME_DATA_INVALID` for malformed runtime metadata or an unsupported format version;
- `RUNTIME_CONFLICT` when an immutable runtime ID already names different content.

Gate block reasons are domain data, not failure codes:

- `ROLE_NOT_COMPLETED`;
- `STALE_REPOSITORY`;
- `STALE_OPENSPEC`;
- `WORKFLOW_VERSION_MISMATCH`;
- `OUTPUT_SCHEMA_MISMATCH`;
- `UNRESOLVED_USER_INTENT`.

An accepted submission can carry several block reasons. Their serialized and rendered order is stable.

## Contract-First and TDD Sequence

Implementation follows focused, observed RED/GREEN cycles:

1. Introduce only the core DTOs and identifiers consumed by the evaluator and persisted state.
2. Add focused evaluator tests, confirm RED from missing behavior, then implement the pure evaluator.
3. Extend the neutral repository revision contract, add Git snapshot behavior tests, confirm RED, then implement canonical content hashing.
4. Extend the submission receipt with normalized status and close the execution-ID containment gap under focused generic-adapter tests.
5. Add runtime serialization and storage tests before their file implementations.
6. Add application workflow and CLI acceptance tests before wiring `next`, `submit`, and `status` to persisted state.
7. Record each confirmed RED and subsequent GREEN in `docs/development/red-green-log.md`.
8. Run focused module suites after every behavior, affected-module tests after integration, and the complete clean check before completion.

No production helper is added solely for tests. Real temporary repositories and files are preferred through `sdd-testkit`; a fake is used only where a public contract is the subject of the test.

## Required Test Behaviors

### Core

- Fresh, matching, completed project context with no gaps satisfies the gate.
- Each block reason is produced from its own condition.
- Multiple reasons are returned in deterministic order.
- A blocked evaluation has no evidence ID.
- Only a satisfied evaluation completes the action and satisfies the gate.

### Git adapter

- Editing the contents of an already dirty path changes `snapshotHash` even when `changedPaths` does not change.
- Rename, deletion, copy when supported by Git status, and untracked content affect the hash deterministically.
- Identical repository state produces the same hash.
- Ignored `.sdd/runtime` writes do not affect the hash.

### Runtime storage

- State round-trips with format version `1`.
- Unknown version and malformed state fail without mutation.
- Immutable writes are idempotent for identical content and conflict for different content.
- Path and symlink escape attempts fail before external access.
- Two concurrent mutations of one change are serialized by the lock.

### CLI acceptance

- Repeated `next` reuses a fresh unsubmitted execution.
- Changed inputs cause `next` to create a new execution.
- A fresh `COMPLETED` submission creates artifact and evidence metadata, satisfies the gate, and makes the following `next` report `Complete`.
- Every non-`COMPLETED` standard status is accepted but blocks with `ROLE_NOT_COMPLETED`.
- Git changes after package creation block with `STALE_REPOSITORY`.
- OpenSpec addition, removal, rename, or content change blocks with `STALE_OPENSPEC`.
- Non-empty `userIntentGaps` blocks with `UNRESOLVED_USER_INTENT`.
- An identical resubmission repairs missing state and does not duplicate artifact or evidence.
- `status` reports the initial ready state, an active execution, a blocked attempt, and completion.
- Unsafe IDs and corrupt state return stable nonzero failures without unintended writes.
- Existing mismatch, structural validation, size-limit, and conflicting-resubmission behavior continues to pass.

## Acceptance Criteria

1. No new Gradle module, framework, database, or dependency is introduced.
2. Core remains independent of agent, Git, OpenSpec, CLI, JSON, and filesystem implementations.
3. A submitted role result is represented by immutable artifact metadata.
4. Only a fresh, matching, completed, gap-free project context creates positive gate evidence.
5. Evidence contains enough hashes and identities to re-evaluate freshness without chat history.
6. Workflow state is repository-local, versioned, atomically replaced, and sufficient for `NextActionDecider`.
7. `sdd next` is state-aware, reuses a matching pending execution, and reports completion after a satisfied gate.
8. `sdd submit` accepts valid blocked results without claiming workflow advancement.
9. `sdd status` is read-only and explains the current gate and next action.
10. Repeated identical operations are idempotent; conflicting immutable content is rejected.
11. Runtime path traversal, symlink escape, corrupt state, and same-change concurrent writes have behavior tests.
12. Confirmed RED and GREEN evidence is recorded, and the complete Gradle `clean check` passes.

## Continuation Boundary

This increment ends when the one-stage project-exploration workflow can deterministically progress from an empty state to `Complete` through artifact registration and positive evidence, while blocked or stale submissions remain explainable and retryable. The next role, a full gate invalidation graph, and repository-defined workflow loading require a later approved design.

# OpenSpec Authoring Lifecycle Design

- Status: Approved in design conversation; pending repository review
- Date: 2026-09-11
- Scope: second lifecycle increment, from durable feature intake to approved tasks

## Context

The harness currently implements one deterministic vertical slice: an existing OpenSpec change can run the `project-explorer` role, submit a structured result, satisfy `project-context-valid`, persist evidence, and report completion. Repository-local Claude Code and Qwen Code skills drive the same versioned JSON protocol without placing either vendor in core or workflow code.

That slice deliberately does not create an OpenSpec change or author its planning artifacts. A user must already have `openspec/changes/<change-id>/`, and the harness stops after project exploration. The next increment must make the planning half of feature development operational while preserving the existing authority boundaries:

- OpenSpec owns schemas, artifact dependencies, templates, instructions, and structural validation;
- the harness owns role execution, input freshness, questions, approvals, evidence, invalidation, and workflow advancement;
- the CLI agent remains the controlling process and never becomes workflow authority;
- durable project decisions must survive chat history, agent replacement, and a fresh local session.

The public OpenSpec CLI already provides the machine-readable boundary needed by this design: `new change --json`, `status --json`, `instructions --json`, schemas and templates discovery, and `validate --json`. The harness uses that boundary instead of importing OpenSpec internals or implementing a second `schema.yaml` interpreter.

References:

- [OpenSpec CLI](https://openspec.dev/docs/cli)
- [OpenSpec schema format](https://openspec.dev/docs/schemas/schema-yaml)
- [OpenSpec spec-driven workflow](https://openspec.dev/docs/schemas/spec-driven)

## Goals

- Add a durable `sdd start` entry point for a new feature goal.
- Run project exploration before authoring a proposal.
- Author proposal, requirements/specs, design, and tasks through agent-neutral execution packages.
- Require explicit human approval after proposal, after the requirements/design bundle, and after tasks.
- Make blocking questions and answers structured, durable, and independent of a particular agent conversation.
- Use the installed OpenSpec CLI as the required authority for custom schema graphs, instructions, templates, and validation.
- Support custom schemas through explicit semantic checkpoint mapping without allowing configuration to inject commands or paths.
- Permit ordinary manual edits to OpenSpec Markdown while invalidating stale approvals and dependent artifacts deterministically.
- Publish multi-file agent output safely, recover after interruption, and never overwrite an unexpected external edit.
- End in a typed `READY_FOR_DELIVERY` state without starting implementation.
- Document the executable English and Russian workflow from installation through approved tasks.

## Non-Goals

- Implementing OpenSpec apply, source-code implementation, test execution, code review, correction loops, archive, or final delivery gates.
- Launching, supervising, or resuming an agent process.
- Adding an LLM SDK, vendor-specific workflow branch, MCP server, DI container, database, or background service.
- Parsing or executing `schema.yaml` inside the harness.
- Allowing repository configuration to define executable commands.
- Git branch, commit, push, pull-request, or archive automation.
- Migrating an active authoring change after its OpenSpec schema or SDD semantic mapping changes.
- Authenticating or recording an inferred identity for the person who approves a checkpoint.
- Installing OpenSpec or Node automatically.
- Adding new CLI-agent providers or a repository-defined provider plugin model.

## Approved User Journey

The default semantic flow is:

```text
intake
  -> project-exploration
  -> proposal
  -> proposal approval
  -> questions and answers
  -> requirements/specs
  -> design
  -> requirements/design approval
  -> tasks
  -> tasks approval
  -> READY_FOR_DELIVERY
```

The OpenSpec dependency graph remains authoritative within that policy. For the built-in `spec-driven` schema, requirements/specs are mandatory in this increment even though OpenSpec itself can be configured to skip them. A change declaring `skip_specs: true` is therefore incompatible with this authoring policy and is rejected at start with a typed mapping error.

The initial commands are:

```text
sdd start <change-id> --goal-file <path> [--schema <name>]
sdd start <change-id> --goal-stdin [--schema <name>]
sdd next <change-id>
sdd submit <execution-id> <result-file>
sdd answer <change-id> --file <answers-file>
sdd approve <change-id> <checkpoint>
sdd reject <change-id> <checkpoint> --feedback-file <path>
sdd status <change-id>
```

Exactly one goal source is accepted. A long goal is never passed as an OpenSpec process argument. The harness calls `openspec new change ... --json` without embedding the goal in the child-process argument list and stores the goal in its own committed intake file.

`/sdd-feature <change-id>` continues to call the JSON protocol in a bounded loop. It stops for `NEEDS_USER_INPUT` or `APPROVAL_REQUIRED`, presents the exact harness-provided subject to the user, invokes `answer`, `approve`, or `reject` only from explicit user input, and then continues through `next`. It never interprets ordinary model prose as an answer or approval.

## Architectural Decision

Use hybrid orchestration. Do not add a module.

```text
CLI agent
   |
   | versioned JSON commands
   v
sdd-cli --------------------------+
   |                               |
   | application orchestration     | execution export/submission
   v                               v
sdd-openspec                 sdd-agent-generic
   |                               |
   | explicit argv + JSON          v
   v                         sdd-agent-api
OpenSpec CLI                       |
                                   v
                                sdd-core
```

Responsibilities are divided as follows.

### `sdd-core`

Owns only agent- and OpenSpec-neutral contracts and decisions:

- authoring artifact and revision identities;
- semantic checkpoints;
- structured question rounds and answers;
- approval/rejection records bound to subject hashes;
- invalidation decisions;
- authoring lifecycle outcomes.

Core does not know OpenSpec paths, process commands, Markdown formats, JSON serialization, filesystems, Git implementations, Claude, or Qwen.

### `sdd-openspec`

Owns the public OpenSpec CLI boundary:

- capability probing;
- new-change creation;
- status and artifact graph discovery;
- artifact instructions and declared output resolution;
- targeted validation;
- normalization of supported JSON responses into neutral adapter DTOs.

Every invocation uses an executable plus an explicit argument list. It has bounded execution time and bounded stdout/stderr. It never invokes a shell and never evaluates text returned by OpenSpec as a command.

### `sdd-agent-api` and `sdd-agent-generic`

Extend the existing execution-package boundary with a generic authoring result envelope. The adapter exports instructions, dependency content, permitted candidate paths or patterns, output limits, schema identity, permissions, and the complete execution fingerprint. The agent writes candidates only below its execution directory.

The generic adapter validates the envelope and containment. Domain application code interprets the validated authoring result and performs publication; the adapter does not decide gates or mutate OpenSpec state.

### `sdd-cli`

Owns application orchestration and concrete composition:

- `start`, `answer`, `approve`, and `reject` command routing;
- assembly of the authoring plan from OpenSpec status plus SDD mapping;
- per-change locking;
- execution freshness checks;
- candidate validation and transactional publication;
- durable state projection and JSON/human presentation.

Concrete application services are preferred. A new interface is introduced only when a current production collaborator or contract suite consumes it.

### `sdd-agent-local-cli`

Updates the single neutral skill procedure and its deterministic Claude/Qwen projections. It adds no authoring decisions and receives no OpenSpec-specific provider logic.

## OpenSpec CLI Contract

OpenSpec is a required runtime dependency for `start` and every authoring transition. `sdd doctor` verifies executable discovery and the required JSON capabilities. It does not accept a successful `--version` probe as sufficient evidence.

The required capability set is:

- create a named change with JSON output;
- report one change's artifact graph and readiness as JSON;
- return instructions, templates, dependency inputs, and generated targets for a named artifact as JSON;
- discover the selected schema as JSON;
- validate a selected change in a non-interactive machine-readable mode.

The adapter rejects missing fields, unknown response shapes, duplicate artifact IDs, absolute or escaping generated paths, invalid dependency references, and inconsistent schema identities. Expected command failure remains a typed domain failure; stderr is diagnostic data and is size-limited.

The committed authoring state does not store the local executable path, environment, or OpenSpec version string. Reproducibility is bound instead to normalized schema identity, artifact graph, mapping hash, instruction/input hashes, and candidate content. A different OpenSpec binary that produces the same supported contract does not invalidate a change merely because its display version differs.

## Semantic Mapping

OpenSpec defines artifact dependency mechanics. The harness adds human-governance semantics. `.sdd/authoring.json` maps those semantics for custom schemas:

```json
{
  "formatVersion": 1,
  "schemas": {
    "architecture-led": {
      "proposal": "intent",
      "requirements": ["behavior-contract"],
      "design": ["architecture", "risk-analysis"],
      "tasks": "implementation-plan"
    }
  }
}
```

The mapping contains artifact IDs only. It cannot contain filesystem paths, templates, commands, executable names, environment expressions, or agent identifiers.

For `spec-driven`, the built-in mapping is:

```text
proposal     -> proposal
requirements -> specs
design       -> design
tasks        -> tasks
```

The project file may be absent when only that exact built-in mapping is used. `sdd start` resolves and snapshots the effective mapping hash in the per-change authoring state.

A mapping is accepted only if:

- every mapped ID exists exactly once in the OpenSpec graph;
- proposal and tasks each map to exactly one artifact;
- requirements and design are non-empty disjoint sets;
- no artifact belongs to two semantic groups;
- the graph can place proposal before all remaining mapped groups;
- requirements and design can complete before tasks;
- tasks transitively depends on the planning artifacts required by the schema;
- all mapped generated paths are contained by the change root;
- the schema does not skip a mapped requirements artifact.

Unmapped custom artifacts remain ordinary OpenSpec artifacts. They are executed according to the OpenSpec dependency graph. Any unmapped artifact in the transitive dependency closure of tasks becomes part of the requirements/design approval subject, so an extra planning artifact cannot bypass human review.

## Authoring Plan and Core Decisions

The harness does not compile OpenSpec into a second persistent workflow language. On every read or transition it constructs a neutral `AuthoringPlan` from normalized OpenSpec status and the effective semantic mapping. The stored graph identity must match before a mutation proceeds.

Representative contracts define responsibilities; exact file placement may be refined by the implementation plan:

```kotlin
data class AuthoringPlan(
    val schema: SchemaIdentity,
    val artifacts: List<AuthoringArtifactNode>,
    val checkpoints: List<ApprovalCheckpoint>,
)

data class AuthoringArtifactNode(
    val id: AuthoringArtifactId,
    val requires: Set<AuthoringArtifactId>,
    val generatedTargets: List<GeneratedTarget>,
)

data class ArtifactRevision(
    val artifactId: AuthoringArtifactId,
    val revision: Int,
    val files: List<ContentBinding>,
    val producer: RevisionProducer,
)

data class QuestionRound(
    val id: QuestionRoundId,
    val boundInputs: List<ContentBinding>,
    val questions: List<AuthoringQuestion>,
    val answers: List<AuthoringAnswer>,
)

data class ApprovalDecision(
    val checkpoint: ApprovalId,
    val subject: List<ContentBinding>,
    val decision: Decision,
    val feedback: String?,
)
```

Content bindings use normalized repository-relative paths and SHA-256 hashes. Set/list ordering is canonical before hashing or JSON serialization.

The authoring decider can return:

- `ReadyToExecute` with one role and artifact subject;
- `NeedsUserInput` with one current question round;
- `ApprovalRequired` with the exact checkpoint and content bindings;
- `Blocked` with typed reasons and a safe corrective action;
- `ReadyForDelivery`.

The existing project-exploration workflow remains a prerequisite and preserves its current role and gate contracts. Authoring begins only after `project-context-valid` is satisfied for the current repository/OpenSpec fingerprint.

## Durable and Runtime Storage

Committed project memory is:

```text
.sdd/
  authoring.json                 # optional for the built-in spec-driven mapping
  changes/<change-id>/
    intake.md
    authoring-state.json

openspec/changes/<change-id>/
  .openspec.yaml
  <schema-owned artifacts>
```

`.sdd/changes/<change-id>/authoring-state.json` is a versioned, harness-owned document. It records:

- change and schema identity;
- effective semantic mapping hash;
- normalized graph identity;
- artifact revisions and their content bindings;
- question rounds and answers;
- approval and rejection history, including feedback;
- supersession links and the current lifecycle projection.

New revisions append logically to the document; rewriting the current snapshot never discards prior revision, question, or decision records. Complete bytes are written to a temporary sibling and atomically replace the previous snapshot. Time values are supplied by an injected clock and are audit metadata, never identity or ordering authority.

Runtime-only data remains under the ignored `.sdd/runtime/` layout:

```text
.sdd/runtime/
  executions/
  artifacts/
  evidence/
  state/
  locks/
  promotions/
  validation/
```

Execution candidates, locks, validation mirrors, and recoverable promotion receipts are operational data. After a fresh clone, `sdd status` can reconstruct the current authoring projection from committed OpenSpec artifacts and `authoring-state.json`; an unfinished execution is not portable and is safely created again.

The committed files never contain implicit Git identity, absolute local paths, CLI paths or versions, environment values, or credentials. The installation guide explicitly warns that intake, answers, feedback, and authored documents are intended for version control and must not contain secrets.

## Start and Recovery

`sdd start` validates the change ID, repository containment, goal size, OpenSpec capabilities, and requested schema existence first. Before changing the canonical OpenSpec tree, it creates a disposable contained preflight root below `.sdd/runtime/`, invokes `openspec new change` there, reads the resulting status/instructions, and validates the complete schema graph plus semantic mapping. It then:

1. acquires the per-change lock;
2. creates a start receipt containing the requested change ID, schema, and goal hash;
3. calls `openspec new change <id> --schema <schema> --json`;
4. verifies the returned root and change path are the expected contained locations;
5. re-reads the canonical graph and requires it to match the validated preflight identity;
6. writes `intake.md` and initial `authoring-state.json` atomically;
7. marks the start receipt complete last.

If the process stops after OpenSpec creates the directory, an identical retry resumes from the receipt. If configuration changed between preflight and canonical creation, recovery either completes against the original compatible graph or removes only an unchanged scaffold proven by the receipt to have been created by this invocation; it never deletes a pre-existing or externally modified change. An existing change without a matching receipt or authoring state is not silently adopted or overwritten in this increment. Identical completed `start` is idempotent; different goal or schema input is a conflict.

## Role Execution and Candidate Contract

OpenSpec instructions are data included in an execution package, not commands for the harness to evaluate. An authoring package contains:

- workflow, change, role, schema, artifact, and revision identities;
- normalized OpenSpec graph and instruction hashes;
- goal, project-context, dependency-artifact, question/answer, and rejection-feedback inputs with inclusion reasons and hashes;
- exact generated target declarations returned by OpenSpec;
- candidate root and result candidate paths below the execution directory;
- repository revision and relevant working-tree snapshot;
- logical read/write permissions and content limits.

The agent can read repository and OpenSpec inputs allowed by the manifest but writes only inside the execution candidate root. It cannot edit `.sdd/authoring.json`, durable state, evidence, approvals, OpenSpec targets, workflow definitions, or generated integration files directly.

An authoring result envelope contains:

- matching execution ID and artifact/role identity;
- one existing `RoleResultStatus` value;
- declared candidate operations;
- optional typed questions when the status requires user input;
- a short structured summary for audit and status output.

Candidate operations are `WRITE` or `DELETE`. A write path must match a declared OpenSpec generated target. A delete is allowed only for a path that both matches the current artifact's generated target and belongs to that artifact's immediately preceding harness-recorded revision. This permits a revised multi-file specs artifact to retire an obsolete generated file without granting arbitrary deletion. Every deletion is backed up in the promotion receipt and is recoverable until the transaction completes.

## Questions and Answers

After proposal approval, a dedicated question-review role examines the approved proposal, project context, current OpenSpec inputs, and known decisions. It emits a typed question round or a confirmed empty round.

Each question has:

- a stable ID unique within the round;
- text;
- a concise reason the answer affects authoring;
- optional mutually exclusive choices;
- whether free-form input is permitted.

`sdd answer` accepts exactly the current unanswered IDs, rejects duplicates and unknown IDs, enforces size limits, and binds the answer set to the question-round hash. An identical retry is idempotent. Partial answer sets and changes to an already accepted round are rejected; a new round is created when later revision requires new input.

Any authoring role may also stop with typed follow-up questions when its current inputs reveal a genuine ambiguity. The same answer contract resumes that role; free-form model prose alone never becomes a recorded answer.

Changing the proposal supersedes all question rounds bound to the prior proposal. Rejections and later revisions retain the old questions and answers for audit but cannot consume them as current input unless their complete bindings still match.

## Approval and Rejection

There are exactly three semantic checkpoints:

1. `proposal-approved`;
2. `planning-approved` for the requirements/design bundle;
3. `tasks-approved`.

The requirements/design approval subject includes every current requirement and design revision plus every unmapped planning artifact in the transitive dependency closure of tasks. The tasks approval subject includes the current tasks artifact and the already-approved planning-bundle identity.

`sdd approve` and `sdd reject` succeed only for the currently expected checkpoint and exact current subject. They do not infer an approver identity. A repeated byte-identical decision is idempotent; a conflicting decision for the same current subject is rejected.

Rejection feedback is required, size-limited, and stored in the durable history. Proposal rejection schedules a new proposal revision. Requirements/design rejection schedules a bundle revision that may replace a safe subset of the checkpoint's artifacts. Tasks rejection schedules a new tasks revision. Later artifacts and approvals are superseded before the revision role becomes ready.

## Manual Edits and Invalidation

OpenSpec artifacts remain ordinary reviewable project files. The harness never silently restores or overwrites a manual edit.

Before `next`, `submit`, `answer`, `approve`, or `reject`, the harness compares current contained paths and hashes with the recorded revision. A changed, added, or deleted file within a schema-owned generated target is classified as an external revision only after OpenSpec successfully reports and validates the current change. Its producer is `EXTERNAL_EDIT`.

Invalidation follows content dependencies, not timestamps:

- proposal change supersedes proposal approval, every question round, requirements, design, tasks, and their approvals;
- a requirements, design, or other planning-input change supersedes the requirements/design approval, tasks, and tasks approval;
- a tasks change supersedes tasks approval only;
- answer changes occur only through a new question round and supersede all artifacts that consumed the old answer set;
- removal or invalid content blocks progression without rewriting the user's bytes.

Changing the effective `.sdd/authoring.json` mapping, normalized OpenSpec graph identity, or schema identity moves the change to `STALE_CONFIGURATION`. This increment provides diagnosis only; it does not automatically migrate or reinterpret prior approvals.

## Transactional Validation and Publication

Submission publication is recoverable and preserves unexpected external bytes.

While holding the per-change lock, the harness:

1. verifies execution identity, current target, repository revision, OpenSpec input hashes, graph identity, instruction hash, permissions, and candidate containment;
2. constructs a private validation mirror below `.sdd/runtime/validation/<execution-id>/` containing the required OpenSpec configuration, schemas/specs, current change, and proposed candidate operations;
3. invokes targeted strict OpenSpec validation against the mirror;
4. rejects validation failure without changing canonical OpenSpec files or durable authoring state;
5. creates an immutable promotion receipt containing every target's expected old state, requested operation, new hash or tombstone, and recoverable backup reference;
6. prepares complete temporary sibling files and performs atomic per-file moves or recorded deletions;
7. creates or verifies immutable artifact/evidence metadata;
8. atomically replaces durable authoring state last;
9. marks the receipt complete and removes only disposable validation data.

A filesystem cannot atomically replace a multi-file artifact as one unit. The receipt supplies the missing transaction boundary. After interruption, an identical retry or the next mutating command resumes only when every canonical target matches its recorded old or new state. A third hash, unexpected new file, or symlink produces `PROMOTION_CONFLICT`; no user byte is overwritten. Cleanup failure after durable completion is diagnostic and does not turn completed publication into failure.

## JSON and Human CLI Protocol

The existing `formatVersion: 1` success/domain-failure/usage envelopes remain stable. New commands use the same envelope and exit-code policy:

- `0`: requested command was durably processed, including `READY`, `NEEDS_USER_INPUT`, `APPROVAL_REQUIRED`, `READY_FOR_DELIVERY`, an accepted answer, approval, rejection, or an accepted-but-blocked submission;
- `1`: expected domain, validation, stale-input, or blocked/no-action failure;
- `2`: CLI usage error.

`next` and `status` add typed projections for:

- `READY`;
- `NEEDS_USER_INPUT`;
- `APPROVAL_REQUIRED`;
- `BLOCKED`;
- `READY_FOR_DELIVERY`.

`NEEDS_USER_INPUT` includes round ID, questions, answer-file schema, and the exact continuation command. `APPROVAL_REQUIRED` includes checkpoint ID, artifact paths/hashes, readable summaries, and exact approve/reject commands. `READY_FOR_DELIVERY` reports the three satisfied checkpoint bindings and does not expose an implementation action.

Human output is rendered from the same domain projection as JSON. Existing command meanings and the current project-exploration behavior remain compatible.

## Error Model

The new stable failure codes are:

- `OPENSPEC_CLI_NOT_FOUND`;
- `OPENSPEC_CLI_INCOMPATIBLE`;
- `OPENSPEC_COMMAND_TIMEOUT`;
- `OPENSPEC_OUTPUT_TOO_LARGE`;
- `OPENSPEC_OUTPUT_INVALID`;
- `OPENSPEC_COMMAND_FAILED`;
- `SCHEMA_MAPPING_INVALID`;
- `AUTHORING_CHANGE_ALREADY_EXISTS`;
- `AUTHORING_START_CONFLICT`;
- `ARTIFACT_VALIDATION_FAILED`;
- `ARTIFACT_DRIFT`;
- `ANSWER_SET_MISMATCH`;
- `APPROVAL_NOT_EXPECTED`;
- `APPROVAL_STALE`;
- `PROMOTION_CONFLICT`;
- `STALE_CONFIGURATION`.

Each failure identifies the affected change/artifact/checkpoint when available and gives one safe corrective action. It never prints candidate content, environment values, command environments, absolute executable paths, or unbounded child-process output.

## Security Boundaries

- External processes use explicit argument lists and never a shell.
- Process timeout, stdout, stderr, file count, individual file size, aggregate candidate size, question count, answer size, and feedback size are bounded by tested constants.
- OpenSpec JSON is untrusted input and receives structural, identity, containment, and duplicate checks.
- Generated paths are normalized beneath the expected change root; absolute paths, `..`, alternate roots, and symlink escapes are rejected.
- Agent output remains below the execution candidate root until validation and publication.
- A role can change only the exact current artifact target set granted by its manifest.
- Configuration supplies artifact IDs only and cannot expand executable or filesystem authority.
- Repository snapshots and complete relevant OpenSpec input hashes bind every execution and approval.
- The pre-push secret guard remains mandatory before every push. Documentation tells users that committed intake, answers, feedback, and OpenSpec artifacts must not contain secrets.

## Contract-First and TDD Strategy

Production behavior is implemented only after a focused test demonstrates RED for the missing behavior. Every RED/GREEN cycle is recorded in `docs/development/red-green-log.md`.

Implementation slices are ordered as follows:

1. Core authoring IDs, DTOs, decisions, and invalidation rules.
2. `sdd-openspec` contracts and a fake-executable contract suite for new/status/instructions/schema/validate.
3. Durable, idempotent, recoverable `sdd start`.
4. Generic authoring execution and result envelopes without a `project-explorer` special case in the generic boundary.
5. Proposal authoring and proposal approval.
6. Structured question rounds, answers, and resumption.
7. Requirements/specs and design authoring with the combined approval subject.
8. Tasks authoring and transition to `READY_FOR_DELIVERY`.
9. External-edit invalidation, multi-file promotion, deletion constraints, and crash recovery.
10. Human/JSON command acceptance, neutral skill update, documentation, compatibility, and full verification.

Coverage includes:

- pure core tests for state transitions, dependency invalidation, and deterministic ordering;
- adapter contract tests using a controlled fake OpenSpec executable and real JSON fixtures;
- temporary Git/OpenSpec repository acceptance tests;
- standard and custom schema mappings, extra planning artifacts, invalid graphs, skipped requirements, and graph drift;
- empty and non-empty questions, duplicate/partial/stale answers, and follow-up rounds;
- approve/reject idempotency, stale subject rejection, and revision loops;
- contained writes, constrained deletes, traversal, symlinks, collisions, oversized data, malformed JSON, timeouts, and nonzero child exit;
- a fault at each durable promotion boundary followed by deterministic recovery;
- complete before/after byte snapshots for read-only `status`, `doctor`, and check operations;
- neutral skill plus Claude/Qwen projection snapshots for every new outcome and stop condition;
- dependency reports proving no LLM SDK, OpenSpec implementation library, DI container, database, or new module;
- a complete `clean check` and `git diff --check`.

The normal Gradle suite uses a fake OpenSpec executable and does not require Node. A separate compatibility task or CI job runs the contract suite against the explicitly supported real OpenSpec CLI. Runtime `doctor` probes the same capabilities on the user's machine.

## Documentation Deliverables

Create:

- `docs/guides/feature-lifecycle.md`;
- `docs/guides/feature-lifecycle.ru.md`.

They cover OpenSpec installation, harness installation, agent connection, `start`, project exploration, proposal, questions, answers, requirements/specs, design, tasks, all approval/rejection loops, manual edits, interruption recovery, drift diagnosis, and the exact `READY_FOR_DELIVERY` boundary.

Update README, the continuation guide, architecture links, and RED/GREEN evidence. No guide may describe implementation, review, archive, or another unimplemented stage as currently available.

## Acceptance Criteria

1. `sdd start` creates one contained OpenSpec change plus durable intake and authoring state, is idempotent for identical input, and rejects conflicting or unowned existing state.
2. OpenSpec CLI is a required, capability-probed adapter dependency for authoring, with no OpenSpec implementation dependency in Kotlin modules.
3. `spec-driven` and valid explicitly mapped custom schemas use the same neutral authoring engine.
4. Project exploration precedes proposal authoring and remains fresh for the current repository/OpenSpec inputs.
5. Proposal, requirements/specs, design, and tasks are produced from current OpenSpec instructions through candidate-only agent writes.
6. Questions and answers are structured, hash-bound, durable, agent-neutral, and can pause and resume the same workflow.
7. Proposal, requirements/design, and tasks each require explicit approval of exact current content bindings.
8. Rejection preserves feedback and history, creates a new revision path, and invalidates every dependent result.
9. Valid manual edits become external revisions; invalid edits block without being overwritten; stale approvals never advance the workflow.
10. Multi-file publication is prevalidated, receipt-backed, idempotent, recoverable after every tested interruption, and refuses unexpected external bytes.
11. Human and JSON commands project the same outcomes and preserve the established exit-code contract.
12. Claude Code, Qwen Code, and the generic manual adapter can drive the same authoring lifecycle without vendor logic in core, OpenSpec, or workflow decisions.
13. A fresh clone can reconstruct durable authoring progress and continue with a new runtime execution package.
14. English and Russian guides take a new user from installation to `READY_FOR_DELIVERY` without chat history or an IDE.
15. Focused RED/GREEN evidence, real OpenSpec compatibility evidence, dependency reports, secret scanning, and the complete build are recorded before completion.

## Continuation Boundary

This increment ends at `READY_FOR_DELIVERY`. It does not mark any task complete and does not grant source-write or implementation permissions.

The following approved design must cover the delivery lifecycle: task selection, contract-first/TDD enforcement, implementation execution, test evidence, review roles, correction loops, task progress, final gates, OpenSpec apply/archive interaction, and completion. That later design must consume the exact approved authoring bindings produced here and must not introduce vendor-specific workflow logic.

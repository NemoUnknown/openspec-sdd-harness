# Agent-Agnostic OpenSpec SDD Harness Design

## Status

Approved in the originating design conversation on 2026-08-28. This document is the repository-owned continuation point for any agent or human working without that conversation history.

## Purpose

Build a Kotlin/JVM command-line harness that coordinates specification-driven development around OpenSpec without depending on a particular LLM product. OpenSpec remains the specification and change-lifecycle authority. The harness owns workflow state, evidence, gates, role execution packages, project discovery, and adapter boundaries.

The first increment proves one agent-independent vertical path:

```text
sdd next <change>
  -> resolve the next role
  -> build a reproducible execution package
  -> export it through the generic adapter

sdd submit <execution-id> <result.json>
  -> verify execution identity
  -> validate the structured result
  -> register the result artifact
```

The first role is `project-explorer`. It discovers project dependencies, conventions, analogous implementations, reusable code, and test patterns before contracts or production behavior are introduced.

## Non-goals for the First Increment

- Calling Codex, Claude, Qwen, DeepSeek, or another vendor API directly.
- Reimplementing or forking OpenSpec.
- A universal workflow DSL or arbitrary shell commands in workflow files.
- Semantic search, embeddings, a vector database, or long-term agent memory.
- A Spring application, DI container, database, daemon, or remote service.
- A complete feature lifecycle, all review roles, or all final gates.
- Enforcing operating-system-level sandboxing. V1 defines logical permissions and records evidence; stronger isolation can be added behind the same contracts.

## Governing Principles

1. **CLI is the authority.** An agent produces artifacts; it never declares a stage complete.
2. **Files are memory.** No chat history is required to continue a change.
3. **OpenSpec is the source of specification truth.** The harness consumes its public files and CLI boundary.
4. **Evidence, not prose, opens gates.** Evidence is bound to input hashes and repository revision.
5. **Search before create.** Project conventions and reusable components are discovered before new abstractions or dependencies are proposed.
6. **Necessary complexity only.** A new architectural element needs evidence that an existing one is insufficient.
7. **Contracts precede behavior where a real contract exists.** DTO-first is not imposed on changes that have no DTO contract.
8. **No production behavior without confirmed RED evidence.** GREEN must include affected and regression tests appropriate to the project profile.
9. **Roles are isolated.** A role cannot invoke another role or choose the next workflow stage.
10. **Core is technology-neutral.** It knows neither OpenSpec, Git, Spring, Gradle, Maven, nor a concrete agent.

## Alternatives Considered

### Standalone engine with embedded policies

A single executable could contain workflows and Java/Spring rules. Distribution would be simple, but projects could not version their policies independently and the engine would accumulate stack-specific behavior.

### Repository scripts only

A `.sdd/` directory plus shell scripts would be easy to inspect. It would rely too heavily on agent discipline, duplicate orchestration code across repositories, and make deterministic validation harder to evolve.

### Chosen: standalone engine plus repository-owned policy

The Kotlin engine provides deterministic contracts and orchestration. Repository-owned OpenSpec artifacts and `.sdd/` policy remain versioned with the target project. Stack- and tool-specific behavior is supplied through explicit modules and interfaces. This keeps the engine reusable while preserving local conventions.

## Module Architecture

### `sdd-core`

Owns immutable domain contracts and deterministic decisions:

- typed identifiers for workflows, stages, roles, changes, executions, artifacts, gates, and evidence;
- workflow and stage definitions;
- safe action definitions referring to role IDs, named command IDs, or approval IDs;
- artifact metadata and content hashes;
- workflow state and transition results;
- evidence freshness inputs.

It has no dependencies on the other project modules and no knowledge of file formats or external tools.

### `sdd-agent-api`

Defines the boundary between the harness and an agent:

- `AgentAdapter`;
- `AgentCapabilities` and role requirements;
- `ExecutionPackage`;
- `AgentExecutionRequest` and `AgentExecutionResult`;
- standard result statuses.

An execution request is already fully prepared. An adapter cannot select context, relax permissions, or advance the workflow.

### `sdd-agent-generic`

Implements the mandatory vendor-neutral adapter. It exports a directory containing:

```text
.sdd/runtime/executions/<execution-id>/
  task.md
  manifest.json
  output.schema.json
  context/
```

It does not launch an LLM. Any agent or human can read the package and return a structured file through `sdd submit`.

### `sdd-openspec`

Adapts the OpenSpec public boundary to harness contracts. Initially it resolves change artifacts and validation inputs without importing OpenSpec implementation internals. Process execution, when introduced, is behind a small interface and receives explicit argument lists.

### `sdd-vcs-git`

Provides repository revision, working-tree snapshot, file hashes, and changed-path evidence. Core consumes neutral snapshot contracts; only this module knows Git.

### `sdd-profile-api`

Defines project discovery and execution policy:

- `ProjectProfile`;
- named commands rather than arbitrary workflow shell text;
- project facts, conventions, and reuse candidates;
- test command categories;
- allowed and forbidden paths.

### `sdd-profile-java-spring`

Discovers observable Java/Spring project facts without imposing generic best practices:

- Gradle or Maven build metadata;
- Java and Spring versions when declared;
- source/test layout and package conventions;
- examples of controllers, services, repositories, DTOs, mappers, exception handling, validation, security, transactions, and tests;
- already available dependencies and likely reuse candidates.

V1 uses deterministic file, symbol, import, annotation, and text inspection. It does not use semantic retrieval.

### `sdd-cli`

Provides a thin command boundary. Parsing and presentation live here; workflow decisions remain in core/application services. Initial commands are:

```text
sdd next <change-id>
sdd submit <execution-id> <result-file>
```

### `sdd-testkit`

Contains reusable fixtures and contract suites for adapters and profiles. Production modules must not gain methods used only for test cleanup or setup.

## Dependency Direction

```text
sdd-cli -------------------------------> sdd-core
   |                                       ^
   +--> sdd-agent-generic --> sdd-agent-api|
   +--> sdd-openspec ---------------------+
   +--> sdd-vcs-git ----------------------+
   +--> sdd-profile-java-spring --> sdd-profile-api

sdd-testkit --> public contracts used by tests only
```

Concrete modules may depend on API/core modules. API/core modules never depend on concrete modules. Circular module dependencies are forbidden.

## Core Contracts

Representative signatures define naming and responsibility; the implementation plan may split them into focused files without changing their meaning.

```kotlin
@JvmInline value class WorkflowId(val value: String)
@JvmInline value class StageId(val value: String)
@JvmInline value class RoleId(val value: String)
@JvmInline value class ChangeId(val value: String)
@JvmInline value class ExecutionId(val value: String)
@JvmInline value class ArtifactId(val value: String)
@JvmInline value class GateId(val value: String)
@JvmInline value class CommandId(val value: String)
@JvmInline value class ApprovalId(val value: String)

data class WorkflowDefinition(
    val id: WorkflowId,
    val version: String,
    val stages: List<StageDefinition>,
)

data class StageDefinition(
    val id: StageId,
    val actions: List<ActionDefinition>,
    val gates: List<GateId>,
    val requires: Set<StageId> = emptySet(),
)

sealed interface ActionDefinition {
    data class ExecuteRole(val role: RoleId) : ActionDefinition
    data class ExecuteCommand(val command: CommandId) : ActionDefinition
    data class RequestApproval(val approval: ApprovalId) : ActionDefinition
}
```

Arbitrary command strings are not valid actions. A project profile resolves a `CommandId` into an explicit executable and argument list.

## Agent Contracts

```kotlin
interface AgentAdapter {
    val id: AgentId
    fun capabilities(): AgentCapabilities
    fun execute(request: AgentExecutionRequest): AgentExecutionResult
}

data class ExecutionPackage(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val role: RoleDefinition,
    val task: TaskDefinition,
    val context: List<ContextResource>,
    val outputContract: OutputContract,
    val permissions: RolePermissions,
)
```

Standard terminal or stop statuses are:

```text
COMPLETED
BLOCKED
NEEDS_CONTEXT
NEEDS_USER_INPUT
SPEC_CONFLICT
DESIGN_CONFLICT
PERMISSION_ERROR
```

Capability negotiation happens before execution. Missing required capabilities produce `AGENT_CAPABILITY_MISMATCH`, not a best-effort prompt.

## Project Explorer Contract

The first role receives a change reference, project root, explicit permissions, and relevant OpenSpec artifacts. It is read-only for repository sources and OpenSpec artifacts. Its structured output includes:

- build system and declared language/framework versions;
- existing dependencies relevant to the change;
- architectural and testing conventions with file evidence;
- analogous implementations;
- reuse candidates and why they apply;
- unnecessary prospective dependencies or abstractions;
- gaps that require user intent rather than repository lookup.

The result is an artifact, not gate evidence. A later deterministic gate will check schema validity, input freshness, revision binding, and blocking findings before producing evidence.

## Execution Manifest and Reproducibility

Every execution manifest records:

- execution, change, role, role version, and workflow version identifiers;
- repository revision and relevant working-tree snapshot identity;
- every included context resource with content hash and inclusion reason;
- output schema identity and hash;
- logical permissions;
- creation time for audit only, never as the sole identity or freshness signal.

An execution ID is generated by an injected generator. Tests use deterministic IDs. Submission must match an existing execution and its expected output contract. Duplicate submission behavior is explicit: identical content is idempotent; different content for the same completed execution is rejected.

## Storage Boundary

Runtime data is repository-local and ignored by normal source control unless a project explicitly decides otherwise:

```text
.sdd/runtime/executions/
.sdd/runtime/artifacts/
.sdd/runtime/state/
```

Durable design, policies, schemas, decisions, and role definitions are versioned. Runtime packages and transient evidence runs are not treated as project memory; durable summaries and approved evidence metadata may be promoted later through an explicit command.

Writes use a temporary sibling path followed by an atomic move when supported. A partially written execution directory must never be presented as ready.

## Error Model

Expected failures are typed and rendered by the CLI with stable symbolic codes. The initial set is:

- `CHANGE_NOT_FOUND`;
- `NO_ACTION_AVAILABLE`;
- `EXECUTION_NOT_FOUND`;
- `EXECUTION_ALREADY_COMPLETED`;
- `EXECUTION_ID_MISMATCH`;
- `ROLE_OUTPUT_INVALID`;
- `AGENT_CAPABILITY_MISMATCH`;
- `IO_FAILURE`.

CLI usage errors return exit code `2`; expected domain or validation failures return `1`; success returns `0`. Unexpected failures are not converted into success-shaped results.

## Security Boundaries

- Paths from manifests and submitted results are normalized and must remain under their declared roots.
- Symlink traversal outside an allowed root is rejected.
- Workflows cannot contain arbitrary shell source.
- External commands, when introduced, use an executable plus argument list rather than shell interpolation.
- Role permissions are data in the execution package and later checked against VCS evidence; prompt text alone is not enforcement.
- Roles cannot write constitution, workflow, role, gate, or OpenSpec files during feature execution unless a distinct maintenance workflow explicitly grants it.
- Submitted JSON is size-limited before parsing; the exact default limit will be a CLI configuration constant covered by behavior tests when submission parsing is implemented.

## Contract-First and TDD Policy

Module APIs and DTOs needed by consumers are introduced before their concrete adapters. This is not permission to create speculative interfaces: each contract must have a named consumer in the current increment.

For every production behavior:

1. Write one focused behavior test using real components where practical.
2. Run it and record that it fails for the missing behavior, not a setup error.
3. Add the smallest implementation that passes.
4. Run the focused test and affected module suite.
5. Refactor only while green.
6. Before completion, run the complete build from a clean-enough local state.

Configuration and build scaffolding are verified by compilation and dependency reports. Human documentation is reviewed for consistency rather than tested by searching its text.

## First-Increment Acceptance Criteria

1. The repository builds as a Kotlin/JVM multi-module project using its checked-in Gradle wrapper.
2. The nine requested modules exist with the dependency direction defined above.
3. Core and API public contracts compile without dependencies on concrete modules.
4. `sdd next sample-change` creates one complete generic execution package for `project-explorer` from a controlled fixture project.
5. The generated manifest contains stable identifiers, hashes, context reasons, revision identity, output contract, and permissions.
6. No context path can escape the fixture project root.
7. `sdd submit` accepts a schema-valid result with the matching execution ID.
8. A mismatched execution ID and structurally invalid result are rejected with stable error codes and nonzero exit status.
9. Re-submitting byte-identical accepted content is idempotent; conflicting content is rejected.
10. Focused test history demonstrates observed RED before each production behavior and GREEN afterward.
11. The complete Gradle build passes without adding Spring Framework, a DI container, a database, or an LLM SDK.
12. Architecture and continuation documentation is sufficient for a fresh Codex CLI session with no access to the originating chat.

## Deferred Decisions

The following are deliberately outside this increment and must be decided by evidence from later vertical slices: serialization library consolidation beyond what the CLI needs, full workflow YAML schema, JSON Schema implementation strategy for arbitrary role schemas, OpenSpec CLI version compatibility, OS-level sandboxing, automated model adapters, semantic retrieval, and the complete gate invalidation graph.

## Continuation Protocol

A new worker must read this specification and the associated implementation plan before editing code. It must inspect repository status and existing patterns, preserve unrelated changes, and continue from the first unchecked plan step. Chat history is optional context and never an authority over repository-owned contracts.


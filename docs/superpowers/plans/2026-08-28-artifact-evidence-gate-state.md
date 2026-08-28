# Artifact, Evidence, Gate, and Workflow State Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the one-stage `project-exploration` workflow progress deterministically from `sdd next` through artifact registration and positive gate evidence to persisted completion, with explainable blocked retries and read-only `sdd status`.

**Architecture:** Neutral evidence, gate, fingerprint, and state-transition values stay in `sdd-core`; Git and generic-agent modules extend their existing concrete boundaries. The CLI module adds concrete repository-local runtime storage and small application workflows, without adding a Gradle module or framework.

**Tech Stack:** Java 21 toolchain, Kotlin 2.4.10, Gradle 9.7.1, Kotlin Test on JUnit Platform, kotlinx.serialization JSON 1.11.0, Java NIO file locks and atomic moves.

**Spec:** `docs/superpowers/specs/2026-08-28-artifact-evidence-gate-state-design.md`

## Global Constraints

- Work in an isolated worktree selected through `superpowers:using-git-worktrees` at execution time; preserve unrelated user changes.
- Add no Gradle module, framework, database, DI container, or runtime dependency.
- `sdd-core` must not depend on agent, Git, OpenSpec, CLI, JSON, or filesystem implementations.
- Keep existing module dependency direction; no circular dependencies.
- Use the runtime identifier grammar `[A-Za-z0-9][A-Za-z0-9._-]{0,127}` at every repository-runtime path boundary.
- Keep runtime writes beneath `.sdd/runtime`; reject normalized and symlink-resolved escapes before external access.
- Only a fresh, matching, `COMPLETED`, gap-free result may create positive evidence or complete the action.
- Every structurally valid standard role status is accepted; a blocked gate is command success with exit code `0` and must not claim workflow advancement.
- Immutable artifact/evidence IDs are deterministic; identical writes are idempotent and different content under one ID is `RUNTIME_CONFLICT`.
- State JSON uses `formatVersion: 1`, writes through a temporary sibling and atomic move, and rejects unknown versions without mutation.
- Contracts may be introduced before their first test, but no production behavior follows until the focused test has failed for the intended missing behavior.
- Record every confirmed RED and GREEN in `docs/development/red-green-log.md` immediately; never reconstruct RED evidence after implementation.
- Prefix every Gradle task shown below with `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false` exactly.
- A role ID or version change in the built-in workflow requires a workflow-version bump; this increment does not migrate persisted workflow state.

## Execution Preflight

- [ ] Read the approved spec and this entire plan.
- [ ] Run `git status --short --branch`; stop if unrelated changes overlap a planned file.
- [ ] Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check` and preserve the result as the baseline.
- [ ] Confirm the worktree uses JDK 21 and contains no generated `.sdd/runtime` data staged for commit.

---

## File Structure

```text
sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/evidence/Evidence.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/gate/ProjectContextGate.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/ChangeWorkflowState.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/vcs/RepositoryRevision.kt
sdd-core/src/test/kotlin/dev/sdd/harness/core/gate/ProjectContextGateEvaluatorTest.kt
sdd-core/src/test/kotlin/dev/sdd/harness/core/workflow/WorkflowStateUpdaterTest.kt

sdd-vcs-git/src/main/kotlin/dev/sdd/harness/vcs/GitRevisionSource.kt
sdd-vcs-git/src/test/kotlin/dev/sdd/harness/vcs/ProcessGitRevisionSourceTest.kt

sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt
sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReader.kt
sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt
sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt
sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReaderTest.kt
sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporterTest.kt
sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionServiceTest.kt

sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/RuntimeJson.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FileRuntimeStore.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/ChangeLock.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/FeatureWorkflow.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/NextWorkflow.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/SubmissionWorkflow.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/StatusQuery.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StatusCommand.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime/FileRuntimeStoreTest.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime/ChangeLockTest.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CliTestFixture.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/NextWorkflowAcceptanceTest.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SubmissionWorkflowAcceptanceTest.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/StatusCommandAcceptanceTest.kt

README.md
docs/development/continuation.md
docs/development/red-green-log.md
```

Existing CLI command, routing, main wiring, generic tests, and manifest/exporter files are modified where their current responsibilities continue. Do not create repository interfaces for the file store, lock, or application services: each has one production consumer. Keep JSON annotations confined to concrete serialization DTOs.

---

### Task 1: Declare and Evaluate Project-Context Gate Contracts

**Files:**
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt`
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/evidence/Evidence.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/gate/ProjectContextGate.kt`
- Create: `sdd-core/src/test/kotlin/dev/sdd/harness/core/gate/ProjectContextGateEvaluatorTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing typed IDs, `Artifact`, and repository revision concepts.
- Produces: `EvidenceId`, `RuntimeIdentifierPolicy.isValid`, evidence/gate values, and `ProjectContextGateEvaluator.evaluate`.

- [ ] **Step 1: Add compile-only identifier and failure contracts**

```kotlin
@JvmInline public value class EvidenceId(public val value: String) {
    init { require(value.isNotBlank()) }
}

public object RuntimeIdentifierPolicy {
    private val grammar = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    public fun isValid(value: String): Boolean = grammar.matches(value)
}
```

Append `INVALID_IDENTIFIER`, `RUNTIME_DATA_INVALID`, and `RUNTIME_CONFLICT` to `FailureCode`. Do not tighten existing value-class constructors: unsafe user input must become a typed boundary failure, not a constructor exception.

- [ ] **Step 2: Declare neutral evidence and gate DTOs**

```kotlin
public data class EvidenceInput(val path: String, val hash: ArtifactHash)

public data class EvidenceBinding(
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val repositoryCommitId: String,
    val repositorySnapshotHash: String,
    val openSpecInputs: List<EvidenceInput>,
)

public data class Evidence(
    val id: EvidenceId,
    val gateId: GateId,
    val artifactId: ArtifactId,
    val artifactHash: ArtifactHash,
    val executionId: ExecutionId,
    val binding: EvidenceBinding,
    val createdAt: Instant,
)

public enum class GateDecision { SATISFIED, BLOCKED }

public enum class GateBlockReason {
    ROLE_NOT_COMPLETED,
    STALE_REPOSITORY,
    STALE_OPENSPEC,
    WORKFLOW_VERSION_MISMATCH,
    OUTPUT_SCHEMA_MISMATCH,
    UNRESOLVED_USER_INTENT,
}

public data class GateEvaluation(
    val gateId: GateId,
    val decision: GateDecision,
    val artifactId: ArtifactId,
    val evidenceId: EvidenceId?,
    val reasons: Set<GateBlockReason>,
)

public data class ProjectContextGateInput(
    val artifactId: ArtifactId,
    val evidenceId: EvidenceId,
    val roleCompleted: Boolean,
    val workflowMatches: Boolean,
    val outputSchemaMatches: Boolean,
    val repositoryMatches: Boolean,
    val openSpecMatches: Boolean,
    val unresolvedUserIntent: Boolean,
)
```

Do not declare evaluator behavior yet; DTO contracts compile at this checkpoint, and the next test demonstrates the missing evaluator.

- [ ] **Step 3: Write focused failing evaluator tests**

Use a helper whose defaults describe a valid input. Cover success, every individual reason, and simultaneous reasons:

```kotlin
@Test
fun `reports every blocking reason in enum order`() {
    val result = evaluator.evaluate(
        validInput().copy(
            roleCompleted = false,
            repositoryMatches = false,
            unresolvedUserIntent = true,
        ),
    )

    assertEquals(GateDecision.BLOCKED, result.decision)
    assertEquals(null, result.evidenceId)
    assertEquals(
        linkedSetOf(
            GateBlockReason.ROLE_NOT_COMPLETED,
            GateBlockReason.STALE_REPOSITORY,
            GateBlockReason.UNRESOLVED_USER_INTENT,
        ),
        result.reasons,
    )
}
```

- [ ] **Step 4: Run the focused test and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*ProjectContextGateEvaluatorTest*'`.

Expected: test compilation FAIL because `ProjectContextGateEvaluator` does not exist. Imports and fixtures must otherwise resolve. Append command, observed failure, intended reason, and later GREEN to the log.

- [ ] **Step 5: Implement the minimal evaluator and run GREEN**

Collect reasons in a `linkedSetOf` in enum order. Return `SATISFIED` with the supplied evidence ID only when the set is empty; otherwise return `BLOCKED` with `evidenceId = null`. Use only `GateId("project-context-valid")`; do not add a gate registry.

```kotlin
public class ProjectContextGateEvaluator {
    public fun evaluate(input: ProjectContextGateInput): GateEvaluation {
        val reasons = linkedSetOf<GateBlockReason>()
        if (!input.roleCompleted) reasons += GateBlockReason.ROLE_NOT_COMPLETED
        if (!input.repositoryMatches) reasons += GateBlockReason.STALE_REPOSITORY
        if (!input.openSpecMatches) reasons += GateBlockReason.STALE_OPENSPEC
        if (!input.workflowMatches) reasons += GateBlockReason.WORKFLOW_VERSION_MISMATCH
        if (!input.outputSchemaMatches) reasons += GateBlockReason.OUTPUT_SCHEMA_MISMATCH
        if (input.unresolvedUserIntent) reasons += GateBlockReason.UNRESOLVED_USER_INTENT
        return if (reasons.isEmpty()) {
            GateEvaluation(GateId("project-context-valid"), GateDecision.SATISFIED, input.artifactId, input.evidenceId, emptySet())
        } else {
            GateEvaluation(GateId("project-context-valid"), GateDecision.BLOCKED, input.artifactId, null, reasons)
        }
    }
}
```

Run the focused test and complete `:sdd-core:test`.

- [ ] **Step 6: Commit the domain gate**

```bash
git add sdd-core/src docs/development/red-green-log.md
git commit -m "feat(core): evaluate project context gate"
```

---

### Task 2: Model Persisted Change State and Pure Transitions

**Files:**
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/ChangeWorkflowState.kt`
- Create: `sdd-core/src/test/kotlin/dev/sdd/harness/core/workflow/WorkflowStateUpdaterTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `WorkflowState`, `CompletedAction`, `GateEvaluation`, typed IDs, and `EvidenceInput`.
- Produces: `ExecutionFingerprint`, attempt/state values, and `WorkflowStateUpdater.executionStarted/gateEvaluated`.

- [ ] **Step 1: Declare state contracts with missing transition bodies**

```kotlin
public data class ExecutionFingerprint(
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val roleId: RoleId,
    val roleVersion: String,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val repositoryCommitId: String,
    val repositorySnapshotHash: String,
    val openSpecInputs: List<EvidenceInput>,
)

public enum class AttemptDisposition { ACTIVE, SUPERSEDED, BLOCKED, SATISFIED }

public data class ExecutionAttempt(
    val executionId: ExecutionId,
    val fingerprint: ExecutionFingerprint,
    val disposition: AttemptDisposition,
    val artifactId: ArtifactId? = null,
    val gateEvaluation: GateEvaluation? = null,
)

public data class ChangeWorkflowState(
    val changeId: ChangeId,
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val decisionState: WorkflowState,
    val activeExecutionId: ExecutionId?,
    val attempts: List<ExecutionAttempt>,
    val latestGateEvaluation: GateEvaluation?,
)
```

Provide only `ChangeWorkflowState.initial(changeId, workflowId, workflowVersion)` at the contract checkpoint. The next test references the not-yet-created `WorkflowStateUpdater`, including a `gateEvaluated` method with explicit execution ID/fingerprint for recovery after lost state.

- [ ] **Step 2: Write failing transition tests**

```kotlin
@Test
fun `satisfied gate closes attempt completes action and satisfies gate`() {
    val updated = updater.gateEvaluated(
        activeState,
        executionId = ExecutionId("exec-0001"),
        fingerprint = fingerprint,
        stage = StageId("project-exploration"),
        actionIndex = 0,
        evaluation = satisfiedEvaluation,
    )

    assertEquals(null, updated.activeExecutionId)
    assertEquals(setOf(CompletedAction(StageId("project-exploration"), 0)), updated.decisionState.completedActions)
    assertEquals(setOf(GateId("project-context-valid")), updated.decisionState.satisfiedGates)
    assertEquals(AttemptDisposition.SATISFIED, updated.attempts.single().disposition)
}
```

Add tests for starting an active attempt, starting a newer execution marking the previous active attempt `SUPERSEDED`, blocked evaluation leaving action/gate sets unchanged, and recovery inserting a missing attempt.

- [ ] **Step 3: Run and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*WorkflowStateUpdaterTest*'`. Expected: test compilation FAIL because `WorkflowStateUpdater` is missing while state DTOs compile. Record RED immediately.

- [ ] **Step 4: Implement immutable transition copies**

`executionStarted` first changes any previous `ACTIVE` attempt to `SUPERSEDED`, then appends one new `ACTIVE` attempt and points at it. `gateEvaluated` replaces or inserts the target attempt, clears the active ID when it targets the active execution, stores the evaluation/artifact ID, and only adds `CompletedAction(stage, index)` plus the gate ID when decision is `SATISFIED`. Reject the same execution ID with a different fingerprint using `require` after storage has screened conflicts.

```kotlin
val completed = evaluation.decision == GateDecision.SATISFIED
val nextDecisionState = if (completed) {
    state.decisionState.copy(
        completedActions = state.decisionState.completedActions + CompletedAction(stage, actionIndex),
        satisfiedGates = state.decisionState.satisfiedGates + evaluation.gateId,
    )
} else state.decisionState

return state.copy(
    decisionState = nextDecisionState,
    activeExecutionId = null,
    attempts = replaceOrAppendAttempt(state.attempts, executionId, fingerprint, evaluation),
    latestGateEvaluation = evaluation,
)
```

Implement `replaceOrAppendAttempt(attempts, executionId, fingerprint, evaluation): List<ExecutionAttempt>` in the same file. It preserves list order when replacing and appends exactly once during recovery.

- [ ] **Step 5: Run GREEN and commit**

Run focused and full core tests; record GREEN.

```bash
git add sdd-core/src docs/development/red-green-log.md
git commit -m "feat(core): model change workflow state"
```

---

### Task 3: Add a Content-Sensitive Git Snapshot Hash

**Files:**
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/vcs/RepositoryRevision.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt`
- Modify: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporterTest.kt`
- Modify: `sdd-vcs-git/src/main/kotlin/dev/sdd/harness/vcs/GitRevisionSource.kt`
- Modify: `sdd-vcs-git/src/test/kotlin/dev/sdd/harness/vcs/ProcessGitRevisionSourceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing `RevisionSource.capture` and execution manifest serialization.
- Produces: `RepositoryRevision(commitId, changedPaths, snapshotHash)` and manifest `revision.snapshotHash`.

- [ ] **Step 1: Extend the contract while preserving compilation**

```kotlin
public data class RepositoryRevision(
    val commitId: String,
    val changedPaths: List<String>,
    val snapshotHash: String = "",
)
```

Add the field to `RevisionJson` and exporter mapping. The temporary default is compile-only; remove it after every constructor is explicit.

- [ ] **Step 2: Write content-sensitivity and determinism tests**

```kotlin
@Test
fun `snapshot changes when content of an already dirty path changes`() {
    val fixture = FixtureProject.gitRepository()
    fixture.root.resolve("tracked.txt").writeText("first dirty value\n")
    val first = success(ProcessGitRevisionSource().capture(fixture.root))

    fixture.root.resolve("tracked.txt").writeText("second dirty value\n")
    val second = success(ProcessGitRevisionSource().capture(fixture.root))

    assertEquals(first.changedPaths, second.changedPaths)
    assertNotEquals(first.snapshotHash, second.snapshotHash)
}
```

Also assert stable repeated capture, 64 lowercase hex characters, staged rename paths, deletion, untracked content, and ignored `.sdd/runtime` invariance. Assert the exporter writes the supplied literal snapshot hash.

- [ ] **Step 3: Run focused tests and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-vcs-git:test --tests '*ProcessGitRevisionSourceTest*' :sdd-agent-generic:test --tests '*GenericExecutionExporterTest*'`. Expected: new snapshot behavior assertions fail on the temporary empty value. Record RED.

- [ ] **Step 4: Implement canonical status/content hashing**

Retain porcelain status and ordered rename/copy paths internally while preserving public sorted `changedPaths`. Canonical records contain status, normalized path, and either SHA-256 of existing worktree bytes or a literal `DELETED` marker. Hash symlinks as link-target text without following them. Prepend commit ID, sort entry records, separate with NUL, and SHA-256 the UTF-8 bytes. Continue passing all Git arguments as lists, never shell strings.

```kotlin
private fun snapshotHash(commitId: String, entries: List<StatusEntry>, root: Path): String {
    val records = entries.flatMap { entry ->
        entry.paths.map { path -> canonicalRecord(entry.status, path, root) }
    }
    val canonical = (listOf("COMMIT\u0000$commitId") + records.sorted()).joinToString("\u0000")
    return sha256(canonical.toByteArray(StandardCharsets.UTF_8))
}
```

Define `private data class StatusEntry(val status: String, val paths: List<String>)` and `canonicalRecord(status, path, root): String` in `GitRevisionSource.kt`; the latter emits the status/path/content-hash or deletion marker used above.

- [ ] **Step 5: Remove the default, run GREEN, and commit**

Make `snapshotHash` mandatory, update every fixture/constructor, run both focused suites and full `:sdd-vcs-git:test :sdd-agent-generic:test`, then record GREEN.

```bash
git add sdd-core/src/main/kotlin/dev/sdd/harness/core/vcs sdd-vcs-git/src sdd-agent-generic/src docs/development/red-green-log.md
git commit -m "feat(git): fingerprint working tree content"
```

---

### Task 4: Make Generic Execution Reads and Submissions Safe and Recoverable

**Files:**
- Create: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReader.kt`
- Create: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReaderTest.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt`
- Modify: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporterTest.kt`
- Modify: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionServiceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: identifier policy, manifest JSON, `RoleResultStatus`, `Clock`, and stable failures.
- Produces: `GenericExecutionRecord`, `GenericExecutionReader.load`, and a status/gap/time-aware `SubmissionReceipt`.

- [ ] **Step 1: Declare the typed execution read model**

```kotlin
public data class GenericExecutionRecord(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val workflowVersion: String,
    val roleId: RoleId,
    val roleVersion: String,
    val revision: RepositoryRevision,
    val contextInputs: List<EvidenceInput>,
    val outputSchemaId: String,
    val outputSchemaHash: String,
    val createdAt: Instant,
    val directory: Path,
)

public class GenericExecutionReader {
    public fun load(root: Path, executionId: ExecutionId): SddResult<GenericExecutionRecord>
}
```

The reader decodes `manifest.json`, verifies its embedded execution ID matches the requested segment, and maps malformed runtime metadata to `RUNTIME_DATA_INVALID`.

- [ ] **Step 2: Write failing read/path tests**

Export a real execution, read it, and assert every field. Call reader, exporter, and submission service with `ExecutionId("../../outside")`; expect `INVALID_IDENTIFIER` before outside access. Add a symlinked execution directory pointing outside and assert no external read.

- [ ] **Step 3: Extend receipt contracts and write failing recovery tests**

```kotlin
public data class SubmissionReceipt(
    val executionId: ExecutionId,
    val resultHash: String,
    val resultFile: Path,
    val status: RoleResultStatus,
    val userIntentGapCount: Int,
    val acceptedAt: Instant,
)

public class GenericSubmissionService(
    private val clock: Clock = Clock.systemUTC(),
)
```

Table-drive all seven standard statuses. Assert a fixed `acceptedAt`, parsed gap count, and exact repeated receipt equality. Simulate interruption by prewriting a valid `submission.json` receipt but omitting `result.json`; identical retry must create the result and preserve receipt time. Different bytes must return `EXECUTION_ALREADY_COMPLETED` without a result write.

- [ ] **Step 4: Run focused tests and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-generic:test --tests '*GenericExecutionReaderTest*' --tests '*GenericSubmissionServiceTest*'`. Record separate RED entries for missing read behavior, path rejection, typed receipt, and recovery.

- [ ] **Step 5: Implement contained reads and receipt-first persistence**

Use one internal helper to validate a runtime segment and resolve it beneath `.sdd/runtime/executions`; verify existing real paths remain beneath the real executions root.

Submission order is exact:

1. read/size-check/parse bytes and normalize status/gap count;
2. compute the content hash;
3. atomically create `submission.json` containing execution ID, hash, status, gap count, and `acceptedAt`;
4. if receipt exists, decode it and require the same hash;
5. atomically create or byte-verify `result.json`;
6. return success only when receipt and result agree.

```kotlin
val parsed = parseProjectExplorerResult(bytes.decodeToString())
val hash = sha256(bytes)
val existingReceipt = readReceipt(executionDirectory)
val receipt = if (existingReceipt == null) {
    SubmissionReceipt(expectedExecutionId, hash, resultFile, parsed.status, parsed.userIntentGapCount, clock.instant())
        .also { writeReceiptCreateNew(executionDirectory, it) }
} else {
    if (existingReceipt.resultHash != hash) {
        return failure(FailureCode.EXECUTION_ALREADY_COMPLETED, "Execution already has different content")
    }
    existingReceipt
}
writeOrVerifyResult(resultFile, bytes)
return SddResult.Success(receipt)
```

Add the private types/functions used by this body in `GenericSubmissionService.kt`: `ParsedProjectExplorerResult(status, userIntentGapCount)`, `parseProjectExplorerResult`, `readReceipt`, `writeReceiptCreateNew`, and `writeOrVerifyResult`. Receipt serialization stays internal and uses the module's existing kotlinx.serialization dependency.

Map submitted JSON failures to `ROLE_OUTPUT_INVALID`, path/manifest failures to their stable code, and actual writes to `IO_FAILURE`; remove the current catch-all mapping of I/O errors to role-output invalidity.

- [ ] **Step 6: Run GREEN and commit**

Run focused and complete `:sdd-agent-generic:test`; record GREEN.

```bash
git add sdd-agent-generic/src docs/development/red-green-log.md
git commit -m "feat(generic): expose safe recoverable submissions"
```

---

### Task 5: Persist Immutable Runtime Metadata and Atomic State

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/RuntimeJson.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FileRuntimeStore.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/ChangeLock.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime/FileRuntimeStoreTest.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime/ChangeLockTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `Artifact`, `Evidence`, `ChangeWorkflowState`, and every nested core value.
- Produces: concrete file-store methods and per-change lock behavior; no repository interface.

- [ ] **Step 1: Declare the concrete store and versioned envelope**

```kotlin
internal class FileRuntimeStore {
    fun loadState(root: Path, changeId: ChangeId): SddResult<ChangeWorkflowState?>
    fun saveState(root: Path, state: ChangeWorkflowState): SddResult<Unit>
    fun saveArtifact(root: Path, artifact: Artifact): SddResult<Unit>
    fun saveEvidence(root: Path, evidence: Evidence): SddResult<Unit>
}

@Serializable
internal data class StateEnvelopeJson(
    val formatVersion: Int = 1,
    val state: ChangeWorkflowStateJson,
)
```

Define explicit JSON DTOs/mappings for every nested core value. Sort sets by ID or enum ordinal before encoding. Use one canonical `Json` configuration with `encodeDefaults = true` and one trailing newline.

- [ ] **Step 2: Write failing store behavior tests**

Round-trip a state containing active and blocked attempts and assert full equality plus literal `"formatVersion": 1`. Add exact tests for:

- unknown version/malformed JSON -> `RUNTIME_DATA_INVALID`, bytes unchanged;
- identical artifact/evidence save -> success;
- same ID with changed canonical content -> `RUNTIME_CONFLICT`;
- artifact location outside repository -> typed rejection;
- unsafe IDs and symlinked `artifacts`, `evidence`, or `state` directories -> no escape.

- [ ] **Step 3: Declare the lock and write failing concurrency tests**

```kotlin
internal class ChangeLock {
    fun <T> withLock(
        root: Path,
        changeId: ChangeId,
        operation: () -> SddResult<T>,
    ): SddResult<T>
}
```

Use latches, not sleeps. Two threads operating on one change must observe maximum concurrency `1`; two different changes must both enter before either is released.

- [ ] **Step 4: Run focused tests and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*FileRuntimeStoreTest*' --tests '*ChangeLockTest*'`. Record independent storage and locking RED entries.

- [ ] **Step 5: Implement contained canonical storage**

Immutable writes encode canonical bytes, write a temporary sibling, then move with `ATOMIC_MOVE` and no replacement. Existing exact bytes are idempotent; differing bytes are `RUNTIME_CONFLICT`. State uses a temporary sibling plus atomic replacement.

Resolve validated IDs beneath the intended runtime subdirectory and verify every existing symlink component stays under the real runtime root. Persist artifact locations as normalized repository-relative strings and revalidate them during decode.

```kotlin
private fun writeImmutable(target: Path, bytes: ByteArray): SddResult<Unit> {
    if (Files.exists(target)) {
        return if (Files.readAllBytes(target).contentEquals(bytes)) SddResult.Success(Unit)
        else failure(FailureCode.RUNTIME_CONFLICT, "Immutable runtime record conflicts: $target")
    }
    val temporary = target.resolveSibling(".${target.fileName}.tmp-${UUID.randomUUID()}")
    return try {
        Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW)
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE)
        SddResult.Success(Unit)
    } catch (error: Exception) {
        Files.deleteIfExists(temporary)
        failure(FailureCode.IO_FAILURE, "Could not write runtime record: ${error.message}")
    }
}
```

Add a private `failure(code: FailureCode, message: String): SddResult.Failure` helper in `FileRuntimeStore`; all other helper methods return `SddResult` rather than throwing expected runtime failures. `loadState` checks file existence without creating `.sdd/runtime`.

- [ ] **Step 6: Implement same-JVM plus cross-process locking**

Acquire a process-local `ConcurrentHashMap<Path, ReentrantLock>` entry before `FileChannel.lock()` so same-JVM calls block rather than throw `OverlappingFileLockException`. Lock files live under `.sdd/runtime/locks`; release both levels with `use`/`finally` and map failures to `IO_FAILURE`.

```kotlin
val local = localLocks.computeIfAbsent(lockPath) { ReentrantLock() }
return local.withLock {
    FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
        channel.lock().use { operation() }
    }
}
```

- [ ] **Step 7: Run GREEN and commit**

Run focused tests and complete `:sdd-cli:test`; record GREEN.

```bash
git add sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime docs/development/red-green-log.md
git commit -m "feat(cli): persist versioned workflow runtime"
```

---

### Task 6: Make `sdd next` State-Aware and Idempotent

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/FeatureWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/NextWorkflow.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CliTestFixture.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/NextWorkflowAcceptanceTest.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/NextCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: core decider/updater, runtime store/lock, OpenSpec/Git sources, exporter/reader, ID source, and clock.
- Produces: built-in feature constants and `NextWorkflow.next(root, changeId)`.

- [ ] **Step 1: Centralize the one-stage workflow contract**

```kotlin
internal object FeatureWorkflow {
    val id = WorkflowId("feature")
    const val VERSION = "1"
    val stageId = StageId("project-exploration")
    val gateId = GateId("project-context-valid")
    val roleId = RoleId("project-explorer")
    const val ROLE_VERSION = "1"
    const val OUTPUT_SCHEMA_ID = "project-context-v1"
    const val OUTPUT_SCHEMA = "{\"type\":\"object\",\"required\":[\"executionId\",\"status\",\"project\",\"dependencies\",\"conventions\",\"analogousImplementations\",\"reuseCandidates\",\"userIntentGaps\"]}\n"
    val outputSchemaHash: String = sha256(OUTPUT_SCHEMA.toByteArray())

    val definition = WorkflowDefinition(
        id,
        VERSION,
        listOf(StageDefinition(stageId, listOf(ActionDefinition.ExecuteRole(roleId)), listOf(gateId))),
    )
}
```

Move the existing role, permissions, task, and schema bytes from `NextCommand` here without changing the schema. Add one helper that creates `ExecutionFingerprint` from bundle, revision, role, and literal schema hash.

- [ ] **Step 2: Declare outcomes and write failing CLI acceptance tests**

```kotlin
internal sealed interface NextWorkflowOutcome {
    data class Ready(val executionId: ExecutionId, val reused: Boolean) : NextWorkflowOutcome
    data object Complete : NextWorkflowOutcome
    data class Blocked(val gateIds: Set<GateId>) : NextWorkflowOutcome
    data object NoActionAvailable : NextWorkflowOutcome
}
```

Use a deterministic fixture with sequential IDs and fixed clock. Assert:

1. first `next sample-change` creates `exec-0001` and state with one active attempt;
2. unchanged repeated `next` reuses `exec-0001` and creates no `exec-0002`;
3. changed OpenSpec content or changed already-dirty source content creates `exec-0002` and keeps the first attempt historical;
4. unsafe change ID returns `INVALID_IDENTIFIER` with no outside write.
5. persisted state with another workflow ID/version returns `RUNTIME_DATA_INVALID` without mutation.

- [ ] **Step 3: Run RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*NextWorkflowAcceptanceTest*'`. Expected: current command always exports and never reads state. Record RED.

- [ ] **Step 4: Implement `NextWorkflow` under the change lock**

Order: validate change ID; lock change; load OpenSpec and Git; load state or initial; call `NextActionDecider`; reuse only an `ACTIVE` matching fingerprint whose execution record exists; otherwise export, apply `executionStarted`, and save state last. Map `Complete`, `Blocked`, and `NoActionAvailable` without choosing another role.

Reject a loaded state's workflow ID/version when it differs from `FeatureWorkflow`; state migration is deferred.

```kotlin
return changeLock.withLock(root, changeId) {
    val loaded = store.loadState(root, changeId)
    if (loaded is SddResult.Failure) return@withLock loaded
    val state = (loaded as SddResult.Success).value ?: ChangeWorkflowState.initial(
        changeId,
        FeatureWorkflow.id,
        FeatureWorkflow.VERSION,
    )
    if (state.workflowId != FeatureWorkflow.id || state.workflowVersion != FeatureWorkflow.VERSION) {
        return@withLock failure(FailureCode.RUNTIME_DATA_INVALID, "Persisted workflow identity is not supported")
    }
    when (val next = decider.decide(FeatureWorkflow.definition, state.decisionState)) {
        is NextAction.Ready -> readyExecution(root, changeId, state, next)
        is NextAction.Blocked -> SddResult.Success(NextWorkflowOutcome.Blocked(next.missingGates))
        NextAction.Complete -> SddResult.Success(NextWorkflowOutcome.Complete)
        NextAction.NoActionAvailable -> SddResult.Success(NextWorkflowOutcome.NoActionAvailable)
    }
}
```

Define `readyExecution(root, changeId, state, next): SddResult<NextWorkflowOutcome>` as the private method that compares fingerprints, reads/reuses an active package, or exports and persists a new one. `FeatureWorkflow.sha256` is a private SHA-256 helper, and its fingerprint helper always sorts OpenSpec inputs by path.

If export succeeds but state fails, return failure and leave the unreferenced package inert. Do not scan or clean directories.

- [ ] **Step 5: Keep `NextCommand` as rendering only**

`NextCommand` takes `NextWorkflow`. Preserve existing ready/role/submit output and indicate reuse. Render complete as `Workflow feature: complete`. Route typed failures through one shared CLI renderer.

- [ ] **Step 6: Run GREEN and commit**

Run focused acceptance, full `:sdd-cli:test`, and `:sdd-agent-generic:test`; record GREEN.

```bash
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): make next state aware"
```

---

### Task 7: Register Artifacts, Evaluate Freshness, and Persist Evidence on Submit

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/SubmissionWorkflow.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SubmissionWorkflowAcceptanceTest.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SubmitCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CliTestFixture.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: generic reader/receipt, current feature contract, OpenSpec/Git sources, evaluator/updater, store, lock, and artifact/evidence values.
- Produces: `SubmissionWorkflow.submit(root, executionId, resultFile): SddResult<SubmissionWorkflowOutcome>`.

- [ ] **Step 1: Declare the outcome and deterministic IDs**

```kotlin
internal data class SubmissionWorkflowOutcome(
    val executionId: ExecutionId,
    val resultHash: String,
    val gateEvaluation: GateEvaluation,
)

private fun artifactId(executionId: ExecutionId) = ArtifactId("project-context-${executionId.value}")
private fun evidenceId(executionId: ExecutionId) = EvidenceId("project-context-valid-${executionId.value}")
```

Validate derived IDs before storage. If an injected execution ID makes a derived ID exceed 128 characters, return `INVALID_IDENTIFIER`; do not truncate or silently hash it.

- [ ] **Step 2: Write and run the fresh-completion RED test**

Drive the real fixture through `next`, submit a matching valid result, and assert:

- exit `0` and `Gate project-context-valid: SATISFIED`;
- one artifact and one evidence metadata file;
- state contains completed action `project-exploration/0` and the satisfied gate;
- evidence contains literal result hash, execution ID, workflow/schema values, repository snapshot hash, and sorted OpenSpec inputs;
- following `next` reports complete and creates no execution.

Run only this test; expected RED is that current submit writes no artifact/evidence/state. Record it.

- [ ] **Step 3: Write and run blocked-status/gap RED tests**

Table-drive every non-`COMPLETED` status: accepted exit `0`, artifact present, no evidence, `ROLE_NOT_COMPLETED`, action incomplete. Separately submit `COMPLETED` with one `userIntentGaps` entry and expect `UNRESOLVED_USER_INTENT`. Change manifest `workflowVersion` and expect `WORKFLOW_VERSION_MISMATCH`; in another fixture change output schema ID/hash and expect `OUTPUT_SCHEMA_MISMATCH`. All remain accepted artifacts without evidence. Run and record distinct RED evidence.

- [ ] **Step 4: Write and run repository/OpenSpec freshness RED tests**

After `next`, mutate tracked content without changing the already-dirty path list and expect `STALE_REPOSITORY`. In separate fixtures change, add, rename, and delete OpenSpec artifacts and expect `STALE_OPENSPEC`. Deleting the complete change directory still accepts result/artifact but blocks the gate. Run and record RED.

- [ ] **Step 5: Write and run retry-recovery RED test**

Complete a successful submit, delete only the final state snapshot, and resubmit identical bytes. Assert exact receipt/artifact/evidence bytes and timestamps do not change, state is reconstructed, and no second immutable record appears. Run and record RED.

- [ ] **Step 6: Implement `SubmissionWorkflow` under the change lock**

Use this exact order:

1. safely load execution record to discover/validate change ID;
2. acquire that change lock and reload the immutable record;
3. call generic submit so receipt/result are complete;
4. construct and save the exact artifact value below;
5. capture current Git; load current OpenSpec, mapping only `CHANGE_NOT_FOUND` to `openSpecMatches = false` and propagating other failures;
6. compare manifest/current workflow, schema, repository snapshot, and exact sorted OpenSpec inputs;
7. evaluate with `roleCompleted = receipt.status == COMPLETED` and `unresolvedUserIntent = receipt.userIntentGapCount > 0`;
8. if satisfied, save `Evidence` using the manifest binding and stable `acceptedAt`;
9. load state or initial, recover/replace the attempt from manifest fingerprint, apply gate evaluation, and save state last;
10. return accepted hash/evaluation only after state succeeds.

```kotlin
val artifact = Artifact(
    id = artifactId(executionId),
    type = ArtifactType("project-context"),
    location = receipt.resultFile,
    hash = ArtifactHash(receipt.resultHash),
    producedBy = executionId,
    createdAt = receipt.acceptedAt,
)
```

Build the evaluator input and positive evidence exactly from compared values, never from an agent claim:

```kotlin
val evaluation = evaluator.evaluate(
    ProjectContextGateInput(
        artifactId = artifact.id,
        evidenceId = evidenceId(executionId),
        roleCompleted = receipt.status == RoleResultStatus.COMPLETED,
        workflowMatches = record.workflowVersion == FeatureWorkflow.VERSION,
        outputSchemaMatches = record.outputSchemaId == FeatureWorkflow.OUTPUT_SCHEMA_ID &&
            record.outputSchemaHash == FeatureWorkflow.outputSchemaHash,
        repositoryMatches = record.revision.snapshotHash == currentRevision.snapshotHash,
        openSpecMatches = currentInputs != null && record.contextInputs == currentInputs,
        unresolvedUserIntent = receipt.userIntentGapCount > 0,
    ),
)
if (evaluation.decision == GateDecision.SATISFIED) {
    val saved = store.saveEvidence(
        root,
        evidenceFrom(record, artifact, evaluation.evidenceId!!, receipt.acceptedAt),
    )
    if (saved is SddResult.Failure) return saved
}
```

Define `evidenceFrom(record, artifact, evidenceId, acceptedAt): Evidence` in `SubmissionWorkflow`; it maps the immutable execution record to `EvidenceBinding` and preserves the record's sorted context inputs.

Git failure or corrupt manifest is a command failure, never a blocked gate.

- [ ] **Step 7: Render satisfied and blocked success**

Keep the accepted line, then render reasons in enum order:

```text
Accepted exec-0001: <sha256>
Gate project-context-valid: BLOCKED (STALE_REPOSITORY, UNRESOLVED_USER_INTENT)
```

Both satisfied and blocked outcomes return `0`; typed failures return `1` through shared rendering.

- [ ] **Step 8: Run GREEN and commit**

Run every focused group, full `:sdd-cli:test`, then `:sdd-core:test :sdd-agent-generic:test :sdd-openspec:test :sdd-vcs-git:test`; record GREEN.

```bash
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): evaluate submitted project context"
```

---

### Task 8: Add Read-Only `sdd status`

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/StatusQuery.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StatusCommand.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/StatusCommandAcceptanceTest.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: runtime store, feature workflow, `NextActionDecider`, and `ChangeSource` for initial-state validation.
- Produces: `StatusQuery.status(root, changeId): SddResult<ChangeStatus>` and route `sdd status <change-id>`.

- [ ] **Step 1: Declare the read model**

```kotlin
internal data class ChangeStatus(
    val changeId: ChangeId,
    val workflowId: WorkflowId,
    val workflowVersion: String,
    val stageId: StageId,
    val activeExecutionId: ExecutionId?,
    val lastExecutionId: ExecutionId?,
    val gateEvaluation: GateEvaluation?,
    val nextAction: NextAction,
)
```

`StatusQuery` must perform no write, directory creation, repair, or lock acquisition.

- [ ] **Step 2: Write failing status acceptance tests**

Test four states:

1. valid OpenSpec/no state -> `Next: project-explorer`, no `.sdd/runtime` creation;
2. after `next` -> active execution;
3. after blocked submit -> all reasons and project-explorer ready again;
4. after satisfied submit -> gate satisfied and `Next: complete`.

Snapshot runtime file paths/bytes immediately before and after status and assert equality. Add route/usage tests for missing or extra arguments.

- [ ] **Step 3: Run and record RED**

Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*StatusCommandAcceptanceTest*'`. Expected: route/query absent. Record RED.

- [ ] **Step 4: Implement projection and rendering**

Validate change ID, verify OpenSpec exists, load state or create empty initial value only in memory, call `NextActionDecider`, and select last execution from the final stored attempt. Render stable labeled lines for change, workflow, stage, active/last execution, gate/reasons, and next action.

```kotlin
val state = when (val loaded = store.loadState(root, changeId)) {
    is SddResult.Failure -> return loaded
    is SddResult.Success -> loaded.value ?: ChangeWorkflowState.initial(
        changeId,
        FeatureWorkflow.id,
        FeatureWorkflow.VERSION,
    )
}
val next = decider.decide(FeatureWorkflow.definition, state.decisionState)
return SddResult.Success(state.toStatus(next))
```

Define `ChangeWorkflowState.toStatus(next: NextAction): ChangeStatus` in `StatusQuery.kt`; it selects `attempts.lastOrNull()?.executionId` without sorting or mutation.

Update usage exactly:

```text
Usage: sdd next <change-id> | sdd submit <execution-id> <result-file> | sdd status <change-id>
```

- [ ] **Step 5: Run GREEN and commit**

Run focused and full CLI tests; record GREEN.

```bash
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): report workflow status"
```

---

### Task 9: Verify Security Regressions and Document Continuation

**Files:**
- Modify only when a missing behavior test proves it necessary: affected tests/production files in `sdd-agent-generic`, `sdd-cli`, `sdd-openspec`, or `sdd-vcs-git`
- Modify: `README.md`
- Modify: `docs/development/continuation.md`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: completed behavior and RED/GREEN evidence from Tasks 1-8.
- Produces: reproducible verification and fresh-session documentation; no new production API.

- [ ] **Step 1: Audit spec coverage by named tests**

Map all twelve spec acceptance criteria to test names. If traversal, symlink escape, corrupt state, same-change concurrency, blocked exit `0`, or recovery lacks a named test, write that test, confirm RED against the defect, implement the smallest fix, and record the cycle. Never test documentation by searching its prose.

- [ ] **Step 2: Run affected security/recovery suites**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false \
  :sdd-agent-generic:test \
  :sdd-cli:test \
  :sdd-openspec:test \
  :sdd-vcs-git:test
```

Expected: zero failures.

- [ ] **Step 3: Verify dependency direction**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false \
  :sdd-core:dependencies \
  :sdd-agent-generic:dependencies \
  :sdd-cli:dependencies
```

Confirm no new runtime library/module/framework/SDK and no project dependency from core.

- [ ] **Step 4: Update repository-owned documentation**

README must link this spec/plan and show `next`, `submit`, and `status`. Continuation guide must describe runtime layout, `formatVersion: 1`, gate rules, blocked-success semantics, recovery ordering, verification command, and the next deferred boundary.

- [ ] **Step 5: Run complete verification**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check
git diff --check
git status --short
```

Expected: all tasks pass, no whitespace errors, and only intended docs/log changes remain before commit.

- [ ] **Step 6: Commit documentation**

```bash
git add README.md docs/development/continuation.md docs/development/red-green-log.md
git commit -m "docs: record gate state workflow verification"
```

- [ ] **Step 7: Finish with evidence**

Invoke `superpowers:verification-before-completion`, re-run required verification, then invoke `superpowers:finishing-a-development-branch`. Do not merge, push, delete a worktree, or discard changes without the user's explicit selection.

---

## Final Acceptance Map

| Spec requirement | Primary task/test evidence |
|---|---|
| No new module/dependency | Task 9 dependency reports |
| Core dependency neutrality | Tasks 1-2 and Task 9 core report |
| Immutable result artifact | Task 7 fresh/blocked acceptance |
| Fresh completed gap-free evidence only | Tasks 1 and 7 |
| Evidence carries reproducible binding | Task 7 literal metadata assertions |
| Versioned atomic state | Tasks 2 and 5 |
| State-aware idempotent `next` | Task 6 |
| Blocked submit accepted without advancement | Task 7 |
| Read-only explanatory `status` | Task 8 byte snapshots |
| Idempotency and conflicts | Tasks 4, 5, and 7 |
| Traversal, symlink, corrupt state, concurrency | Tasks 4, 5, and 9 |
| Confirmed RED/GREEN and clean build | Every task log; Task 9 `clean check` |

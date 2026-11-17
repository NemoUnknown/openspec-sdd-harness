# OpenSpec Authoring Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Take a new feature from durable intake through project exploration, OpenSpec proposal, structured questions, requirements/specs, design, tasks, and three explicit approvals, ending at `READY_FOR_DELIVERY` without implementing source code.

**Architecture:** Keep hybrid orchestration: OpenSpec CLI owns schema graphs, instructions, templates, and validation; the Kotlin harness owns agent-neutral executions, durable revisions, questions, approvals, evidence, invalidation, and safe publication. Extend the existing modules rather than adding a module, and preserve the current project-exploration vertical slice for changes not started through the new authoring flow.

**Tech Stack:** Kotlin 2.4.10, JVM 21, Gradle Kotlin DSL, kotlinx.serialization JSON 1.11.0, Kotlin test/JUnit Platform, Java NIO, `ProcessBuilder`, Git CLI, OpenSpec CLI 1.13.0 compatibility baseline, Node.js 20.19.0+ only for the separate real-CLI compatibility task.

**Spec:** `docs/superpowers/specs/2026-09-11-openspec-authoring-lifecycle-design.md`

## Global Constraints

- OpenSpec CLI is required at runtime for `start` and every authoring transition; invoke only documented commands with explicit argument lists and JSON output.
- Keep OpenSpec implementation internals and `schema.yaml` parsing out of Kotlin code.
- Do not add a module, LLM SDK, DI container, application framework, database, MCP server, background service, or vendor-specific workflow branch.
- Keep the execution model agent-driven; the harness must never launch or resume a model process.
- Run project exploration before proposal authoring.
- Require exactly `proposal-approved`, `planning-approved`, and `tasks-approved` checkpoints.
- Requirements/specs are mandatory for this increment; reject `skip_specs: true` and custom mappings with no requirements artifact.
- End at `READY_FOR_DELIVERY`; do not expose apply, implementation, review, archive, or source-write actions.
- Store durable intake and authoring history in `.sdd/changes/<change-id>/`; keep executions, locks, validation mirrors, and promotion receipts in ignored `.sdd/runtime/`.
- Never persist credentials, environment values, implicit Git identity, local executable paths, or OpenSpec version output.
- Bind executions, questions, decisions, and revisions to normalized repository-relative paths plus SHA-256 hashes.
- Use `formatVersion: 1` for new persisted and JSON protocol envelopes.
- Preserve existing human command behavior, JSON envelopes, and exit codes for the current project-exploration-only flow.
- `status` and `doctor` are strictly read-only and must not create directories, locks, temporary files, or timestamps.
- Bound OpenSpec execution to 10 seconds and 1 MiB for each of stdout and stderr; bound each candidate file to 1 MiB, aggregate candidates to 4 MiB, candidate operations to 128, questions to 32, and each answer or rejection feedback value to 64 KiB.
- All generated/candidate paths must be repository-relative, lexically and physically contained, and free of symlink escapes.
- Every production behavior requires a focused test with an observed relevant RED before minimal GREEN.
- Every unqualified helper shown in a test snippet is a package-internal fixture/helper to implement in that same test step (or in the explicitly listed shared `AuthoringCliTestFixture`); do not leave placeholder helpers for a later task.
- Append the exact RED/GREEN command and outcome to `docs/development/red-green-log.md` in every task commit.
- Use `GRADLE_USER_HOME="$PWD/.gradle"`, `--no-daemon`, `--non-interactive`, and `-Dorg.gradle.vfs.watch=false` for verification.
- Run the repository pre-push secret guard before every push.

## File and Responsibility Map

| File | Responsibility |
|---|---|
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt` | Add authoring artifact and question-round identifiers. |
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt` | Add stable OpenSpec/authoring failure codes. |
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringModel.kt` | Neutral plan, mapping, revisions, questions, decisions, and durable state contracts. |
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringDecider.kt` | Deterministic next authoring outcome. |
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringInvalidator.kt` | Dependency-based supersession after revisions or answers change. |
| `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecCli.kt` | Public CLI adapter contracts and normalized DTOs. |
| `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/ProcessOpenSpecCli.kt` | Bounded explicit-argv process execution and JSON decoding. |
| `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecCliJson.kt` | Strict serialization DTOs for supported OpenSpec responses. |
| `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecChangeSource.kt` | Include the official root `.openspec.yaml` metadata in change fingerprints. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringPlanResolver.kt` | Resolve built-in/custom semantic mappings against OpenSpec graphs. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/AuthoringJson.kt` | Version-1 durable authoring-state and mapping serialization. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FileAuthoringStore.kt` | Contained, atomic, read-only load and durable save operations. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/StartReceiptStore.kt` | Recoverable start receipt under `.sdd/runtime/start/`. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/StartWorkflow.kt` | Preflight, OpenSpec creation, durable intake, and idempotent recovery. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StartCommand.kt` | Human/JSON `start` boundary. |
| `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AuthoringExecution.kt` | Generic authoring execution contract and permitted targets. |
| `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/RoleResultValidation.kt` | Caller-supplied result validation contract for generic persistence. |
| `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/ExecutionPackage.kt` | Add optional authoring metadata without breaking project exploration. |
| `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt` | Add optional authoring manifest projection. |
| `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt` | Export candidate directory and authoring manifest. |
| `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReader.kt` | Validate and load authoring metadata. |
| `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt` | Persist generic validated role results without project-explorer parsing. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ProjectExplorerResultValidator.kt` | Preserve current project-explorer result validation after generic decoupling. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringResultValidator.kt` | Validate authoring operations and typed questions before persistence. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/PromotionJson.kt` | Version-1 receipt and operation serialization. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FilePromotionStore.kt` | Immutable/recoverable promotion receipt storage. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ValidationMirror.kt` | Build disposable contained OpenSpec validation roots. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ArtifactPromotionService.kt` | Prevalidate, publish, resume, and refuse unexpected bytes. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringRoles.kt` | Built-in neutral proposal/question/planning/tasks role definitions and schemas. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringNextWorkflow.kt` | Build/reuse the next authoring execution or return a stop outcome. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringSubmissionWorkflow.kt` | Accept authoring output, promote candidates, and record revisions. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AnswerWorkflow.kt` | Validate and record one complete answer set. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/DecisionWorkflow.kt` | Approve/reject exact current checkpoint bindings. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringDriftReconciler.kt` | Read-only drift inspection and mutating external-revision reconciliation. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringStatusQuery.kt` | Read-only authoring projection. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{Answer,Approve,Reject}Command.kt` | Human/JSON decision command boundaries. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{SddCli,Main,NextCommand,StatusCommand,DoctorCommand}.kt` | Route, compose, and render the extended protocol. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/SddFeatureContract.kt` | Drive start-aware questions, approvals, rejection, and delivery-ready stops. |
| `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/FakeOpenSpecCli.kt` | Deterministic fake adapter shared by CLI acceptance tests. |
| `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt` | Shared authoring lifecycle fixture and the named helpers used by Tasks 9–13. |
| `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecFixtureMain.kt` | Real-process fixture for timeout/output/JSON tests. |
| `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecCliCompatibilityTest.kt` | Opt-in contract against OpenSpec CLI 1.13.0. |
| `docs/guides/feature-lifecycle.md` | English installation-to-approved-tasks guide. |
| `docs/guides/feature-lifecycle.ru.md` | Russian installation-to-approved-tasks guide. |
| `docs/development/{continuation,red-green-log}.md` | Continuation boundary and observed TDD evidence. |
| `README.md` | Current lifecycle and guide links. |

## Spec Coverage Map

| Acceptance criterion | Delivery tasks |
|---|---|
| Recoverable, idempotent `sdd start` | 3–6 |
| Required bounded OpenSpec CLI, no implementation dependency | 3, 15 |
| Built-in and explicitly mapped custom schemas | 4, 11 |
| Fresh project exploration before proposal | 6, 9, 13 |
| Candidate-only proposal/specs/design/tasks authoring | 7–12 |
| Durable structured questions with pause/resume | 1, 2, 10 |
| Exact proposal/planning/tasks approvals | 1, 9, 11, 12 |
| Rejection history, revision, and dependent invalidation | 1, 2, 9, 11, 12 |
| Valid manual revisions and invalid-edit blocking | 2, 13 |
| Prevalidated recoverable multi-file promotion | 7, 8 |
| Human/JSON parity and established exit codes | 6, 9, 10, 12, 14 |
| Claude, Qwen, and manual adapter parity | 14 |
| Fresh-clone continuation from committed state | 13 |
| Standalone English and Russian lifecycle guides | 15 |
| RED/GREEN, real CLI, dependency, secret, and build evidence | Every task; final aggregation in 15 |

---

### Task 1: Add Neutral Authoring Contracts and Deterministic Decisions

**Files:**
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringModel.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringDecider.kt`
- Create: `sdd-core/src/test/kotlin/dev/sdd/harness/core/authoring/AuthoringDeciderTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing `ChangeId`, `ExecutionId`, `ApprovalId`, `ArtifactHash`, and `RoleId`.
- Produces: `AuthoringPlan`, `AuthoringState`, `AuthoringNext`, `AuthoringDecider`, and all authoring DTOs used by Tasks 2–14.

- [ ] **Step 1: Write the contract-first decision test**

Create `AuthoringDeciderTest.kt` with a fixture plan containing `proposal`, `specs`, `design`, and `tasks`. The first anchor test is:

```kotlin
@Test
fun `approved proposal with resolved questions selects specs before design`() {
    val proposal = revision("proposal", 1, "proposal.md", "a".repeat(64))
    val state = initialState().copy(
        revisions = listOf(proposal),
        questionRounds = listOf(resolvedEmptyRound(proposal.files)),
        decisions = listOf(approved(PROPOSAL_APPROVED, proposal.files)),
    )

    assertEquals(
        AuthoringNext.ExecuteArtifact(AuthoringArtifactId("specs")),
        AuthoringDecider().decide(plan(), state, projectContextSatisfied = true),
    )
}
```

Add exact cases for: missing project context, proposal execution, proposal approval, non-empty unanswered questions, resolved empty questions, follow-up answers returning `ResumeAfterQuestions`, successful resumed submission advancing the graph, design selection after specs, `planning-approved`, tasks selection, `tasks-approved`, current rejection returning `ReviseCheckpoint`, stale rejection not affecting the current subject, and `ReadyForDelivery`.

- [ ] **Step 2: Run the focused test and confirm contract RED**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-core:test --tests '*AuthoringDeciderTest*'
```

Expected: `compileTestKotlin` fails only because the authoring contracts and identifiers do not exist.

- [ ] **Step 3: Add exact identifiers and model contracts**

Append these value classes to `Identifiers.kt`:

```kotlin
@JvmInline public value class AuthoringArtifactId(public val value: String) { init { require(value.isNotBlank()) } }
@JvmInline public value class QuestionRoundId(public val value: String) { init { require(value.isNotBlank()) } }
```

Create `AuthoringModel.kt` with these public contracts:

```kotlin
public data class ContentBinding(val path: String, val hash: ArtifactHash)
public data class SchemaIdentity(val name: String, val graphHash: ArtifactHash)
public data class GeneratedTarget(val pattern: String, val glob: Boolean)
public data class AuthoringArtifactNode(
    val id: AuthoringArtifactId,
    val requires: Set<AuthoringArtifactId>,
    val targets: List<GeneratedTarget>,
)
public data class SemanticArtifactMapping(
    val proposal: AuthoringArtifactId,
    val requirements: Set<AuthoringArtifactId>,
    val design: Set<AuthoringArtifactId>,
    val tasks: AuthoringArtifactId,
)
public data class AuthoringPlan(
    val schema: SchemaIdentity,
    val artifacts: List<AuthoringArtifactNode>,
    val mapping: SemanticArtifactMapping,
    val planningApprovalArtifacts: Set<AuthoringArtifactId>,
)
public enum class RevisionProducer { AGENT, EXTERNAL_EDIT }
public enum class RecordDisposition { CURRENT, SUPERSEDED }
public data class ArtifactRevision(
    val artifactId: AuthoringArtifactId,
    val revision: Int,
    val files: List<ContentBinding>,
    val producer: RevisionProducer,
    val executionId: ExecutionId?,
    val disposition: RecordDisposition = RecordDisposition.CURRENT,
)
public data class AuthoringQuestion(
    val id: String,
    val text: String,
    val rationale: String,
    val options: List<String>,
    val allowsFreeForm: Boolean,
)
public data class AuthoringAnswer(val questionId: String, val value: String)
public data class QuestionRound(
    val id: QuestionRoundId,
    val roundHash: ArtifactHash,
    val boundInputs: List<ContentBinding>,
    val questions: List<AuthoringQuestion>,
    val answers: List<AuthoringAnswer>,
    val resumeArtifacts: List<AuthoringArtifactId>,
    val requestedRevision: Int?,
    val disposition: RecordDisposition = RecordDisposition.CURRENT,
)
public enum class DecisionValue { APPROVED, REJECTED }
public data class ApprovalDecision(
    val checkpoint: ApprovalId,
    val subject: List<ContentBinding>,
    val value: DecisionValue,
    val feedback: String?,
    val decidedAt: Instant,
)
public data class AuthoringState(
    val changeId: ChangeId,
    val schemaName: String,
    val mappingHash: ArtifactHash,
    val graphHash: ArtifactHash,
    val intake: ContentBinding,
    val revisions: List<ArtifactRevision>,
    val questionRounds: List<QuestionRound>,
    val decisions: List<ApprovalDecision>,
)
```

- [ ] **Step 4: Implement the deterministic decider**

Create `AuthoringDecider.kt` with stable checkpoint constants and outcome types:

```kotlin
public val PROPOSAL_APPROVED: ApprovalId = ApprovalId("proposal-approved")
public val PLANNING_APPROVED: ApprovalId = ApprovalId("planning-approved")
public val TASKS_APPROVED: ApprovalId = ApprovalId("tasks-approved")

public sealed interface AuthoringNext {
    public data object ProjectExplorationRequired : AuthoringNext
    public data class ExecuteArtifact(val artifactId: AuthoringArtifactId) : AuthoringNext
    public data object ExecuteQuestionReview : AuthoringNext
    public data class NeedsUserInput(val roundId: QuestionRoundId) : AuthoringNext
    public data class ResumeAfterQuestions(
        val roundId: QuestionRoundId,
        val artifactIds: List<AuthoringArtifactId>,
        val revision: Int,
    ) : AuthoringNext
    public data class ApprovalRequired(val checkpoint: ApprovalId, val subject: List<ContentBinding>) : AuthoringNext
    public data class ReviseCheckpoint(
        val checkpoint: ApprovalId,
        val artifactIds: List<AuthoringArtifactId>,
    ) : AuthoringNext
    public data class Blocked(val reasons: List<String>) : AuthoringNext
    public data object ReadyForDelivery : AuthoringNext
}

public class AuthoringDecider {
    public fun decide(
        plan: AuthoringPlan,
        state: AuthoringState,
        projectContextSatisfied: Boolean,
    ): AuthoringNext
}
```

Implement the approved order exactly. Sort artifact IDs and bindings before returning them. Treat a decision as current only when `value == APPROVED` and its complete subject equals the current sorted checkpoint subject. A latest `REJECTED` decision for the current subject returns `ReviseCheckpoint`. An empty current question round is resolved; a non-empty round is resolved only when every question ID has exactly one answer. A resolved round with non-empty `resumeArtifacts` returns `ResumeAfterQuestions` until its resumed submission supersedes that round.

- [ ] **Step 5: Run the focused and complete core suites**

Run the focused command from Step 2, then:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-core:test
```

Expected: all core tests pass.

- [ ] **Step 6: Record RED/GREEN evidence and commit**

Append the two commands and observed failure/pass summaries to `docs/development/red-green-log.md`, then run:

```bash
git add sdd-core/src/main sdd-core/src/test docs/development/red-green-log.md
git commit -m "feat(core): define authoring lifecycle contracts"
```

### Task 2: Add Dependency-Based Invalidation

**Files:**
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/authoring/AuthoringInvalidator.kt`
- Create: `sdd-core/src/test/kotlin/dev/sdd/harness/core/authoring/AuthoringInvalidatorTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `AuthoringPlan`, `AuthoringState`, `ArtifactRevision`, and `QuestionRound` from Task 1.
- Produces: `AuthoringInvalidator.revise` used by manual reconciliation, rejection, answers, and submissions.

- [ ] **Step 1: Write failing invalidation tests**

Use this anchor test:

```kotlin
@Test
fun `proposal revision supersedes questions planning tasks and every approval`() {
    val updated = AuthoringInvalidator().revise(
        plan(),
        completeState(),
        revision("proposal", 2, "proposal.md", "f".repeat(64)),
    )

    assertEquals(listOf(2), updated.revisions.filter { it.artifactId.value == "proposal" && it.disposition == CURRENT }.map { it.revision })
    assertTrue(updated.questionRounds.all { it.disposition == SUPERSEDED })
    assertEquals(emptyList(), currentApprovedCheckpoints(updated))
    assertTrue(updated.revisions.filter { it.artifactId.value in setOf("specs", "design", "tasks") }.all { it.disposition == SUPERSEDED })
}
```

Add exact tests for a requirements revision, design revision, tasks revision, new answer round, and preservation of all historical records. Also cover `reject`: append the current checkpoint decision with its exact subject and feedback, preserve the rejected artifacts as revision inputs, supersede only downstream current revisions/approvals, and leave the state ready for `AuthoringDecider` to return `ReviseCheckpoint`.

- [ ] **Step 2: Run the focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-core:test --tests '*AuthoringInvalidatorTest*'
```

Expected: compilation fails because `AuthoringInvalidator` is unresolved.

- [ ] **Step 3: Implement invalidation from the plan graph**

Create this API:

```kotlin
public class AuthoringInvalidator {
    public fun revise(
        plan: AuthoringPlan,
        state: AuthoringState,
        revision: ArtifactRevision,
    ): AuthoringState

    public fun replaceQuestionRound(
        plan: AuthoringPlan,
        state: AuthoringState,
        round: QuestionRound,
    ): AuthoringState

    public fun reject(
        plan: AuthoringPlan,
        state: AuthoringState,
        decision: ApprovalDecision,
    ): AuthoringState
}
```

Compute affected artifacts with transitive graph reachability. Mark superseded artifact revisions and question rounds; never remove list elements. Approval/rejection records remain immutable history and become non-current when their exact subject no longer equals the current checkpoint subject. Proposal additionally supersedes all question rounds. Requirements/design/unmapped planning changes invalidate `planning-approved`, downstream task revisions, and `tasks-approved`. Tasks changes invalidate only `tasks-approved`. Rejection appends the decision, preserves the rejected subject as revision input, and immediately supersedes only downstream revisions; the decider then returns `ReviseCheckpoint`. Return records in original history order with new records appended last.

- [ ] **Step 4: Run core tests, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-core:test
git add sdd-core/src/main sdd-core/src/test docs/development/red-green-log.md
git commit -m "feat(core): invalidate stale authoring decisions"
```

Expected: all core tests pass and the log contains the observed RED/GREEN cycle.

### Task 3: Implement the Bounded OpenSpec CLI Adapter

**Files:**
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt`
- Modify: `sdd-openspec/build.gradle.kts`
- Create: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecCli.kt`
- Create: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecCliJson.kt`
- Create: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/ProcessOpenSpecCli.kt`
- Modify: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecChangeSource.kt`
- Modify: `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/FileOpenSpecChangeSourceTest.kt`
- Create: `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecFixtureMain.kt`
- Create: `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/ProcessOpenSpecCliTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `SddResult`, `ChangeId`, and `AuthoringArtifactId`.
- Produces: `OpenSpecCli` and normalized DTOs used by every authoring application service.

- [ ] **Step 1: Write the adapter contract tests**

The success anchor must assert the exact argument vector, normalized relative root, and decoded graph:

```kotlin
@Test
fun `status decodes one bounded JSON document without a shell`() {
    val runner = RecordingRunner.completed(
        0,
        """{"changeName":"add-cache","schemaName":"spec-driven","artifacts":[{"id":"proposal","status":"done","requires":[]},{"id":"specs","status":"ready","requires":["proposal"]}]}""",
    )
    val cli = ProcessOpenSpecCli(runner = runner)

    val status = assertSuccess(cli.status(root, ChangeId("add-cache")))

    assertEquals(listOf("status", "--change", "add-cache", "--json"), runner.arguments.single())
    assertEquals(listOf("proposal", "specs"), status.artifacts.map { it.id.value })
}
```

Add exact cases for `new change`, `instructions`, schemas discovery, targeted validation, missing executable, nonzero exit, invalid UTF-8, malformed/duplicate JSON fields, 10-second timeout, stdout/stderr above 1 MiB, descendant-held output, absolute returned roots, and escaping generated targets. Extend `FileOpenSpecChangeSourceTest` to prove that the exact root file `.openspec.yaml` participates in sorted change fingerprints while other hidden files and hidden directories remain excluded.

- [ ] **Step 2: Run the focused adapter test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-openspec:test --tests '*ProcessOpenSpecCliTest*'
```

Expected: compilation fails on unresolved `OpenSpecCli`, DTOs, and `ProcessOpenSpecCli`.

- [ ] **Step 3: Add stable failure codes**

Append exactly these entries to `FailureCode`:

```kotlin
OPENSPEC_CLI_NOT_FOUND,
OPENSPEC_CLI_INCOMPATIBLE,
OPENSPEC_COMMAND_TIMEOUT,
OPENSPEC_OUTPUT_TOO_LARGE,
OPENSPEC_OUTPUT_INVALID,
OPENSPEC_COMMAND_FAILED,
SCHEMA_MAPPING_INVALID,
AUTHORING_CHANGE_ALREADY_EXISTS,
AUTHORING_START_CONFLICT,
ARTIFACT_VALIDATION_FAILED,
ARTIFACT_DRIFT,
ANSWER_SET_MISMATCH,
APPROVAL_NOT_EXPECTED,
APPROVAL_STALE,
PROMOTION_CONFLICT,
STALE_CONFIGURATION,
```

Apply the serialization plugin and add `implementation(libs.kotlinx.serialization.json)` to `sdd-openspec/build.gradle.kts`; do not add a YAML library or OpenSpec implementation dependency.

- [ ] **Step 4: Add the public adapter contract**

Create `OpenSpecCli.kt` with:

```kotlin
public interface OpenSpecCli {
    public fun capabilities(root: Path): SddResult<OpenSpecCapabilities>
    public fun schemas(root: Path): SddResult<List<OpenSpecSchema>>
    public fun createChange(root: Path, changeId: ChangeId, schema: String): SddResult<CreatedOpenSpecChange>
    public fun status(root: Path, changeId: ChangeId): SddResult<OpenSpecChangeStatus>
    public fun instructions(root: Path, changeId: ChangeId, artifactId: AuthoringArtifactId): SddResult<OpenSpecInstructions>
    public fun validate(root: Path, changeId: ChangeId): SddResult<OpenSpecValidation>
}

public data class OpenSpecCapabilities(val commands: Set<String>)
public data class OpenSpecSchema(val name: String, val artifactIds: List<AuthoringArtifactId>)
public data class CreatedOpenSpecChange(val changeId: ChangeId, val schemaName: String, val changeRoot: Path)
public enum class OpenSpecArtifactState { COMPLETE, READY, BLOCKED, SKIPPED }
public data class OpenSpecArtifactStatus(
    val id: AuthoringArtifactId,
    val state: OpenSpecArtifactState,
    val requires: Set<AuthoringArtifactId>,
)
public data class OpenSpecChangeStatus(
    val changeId: ChangeId,
    val schemaName: String,
    val artifacts: List<OpenSpecArtifactStatus>,
)
public data class OpenSpecInstructions(
    val artifactId: AuthoringArtifactId,
    val instruction: String,
    val template: String,
    val generatedTargets: List<GeneratedTarget>,
    val dependencyFiles: List<Path>,
)
public data class OpenSpecIssue(val severity: String, val path: String?, val message: String)
public data class OpenSpecValidation(val valid: Boolean, val issues: List<OpenSpecIssue>)
```

- [ ] **Step 5: Implement strict JSON decoding and process bounds**

Use `Json { ignoreUnknownKeys = true; isLenient = false }` for the response forms covered by the 1.13.0 compatibility fixtures, then validate every required field, identity, duplicate, enum, and path explicitly. `ProcessOpenSpecCli` must build only these argument vectors:

```text
schemas --json
new change --help
status --help
instructions --help
validate --help
new change <id> --schema <schema> --json
status --change <id> --json
instructions <artifact-id> --change <id> --json
validate <id> --type change --strict --json
```

Resolve `openspec` through `PATH`, use `ProcessBuilder`, drain stdout/stderr concurrently, enforce one 10-second deadline, destroy descendants on timeout, and keep at most 1,048,576 bytes per stream. `capabilities` combines a successful `schemas --json` response with read-only help probes that verify the required `--json`, `--change`, `--schema`, `--type`, and `--strict` flags; it never creates a change. Redact raw process content from public failure messages. Change `FileOpenSpecChangeSource` filtering to include only `relative == Path.of(".openspec.yaml")` among dot-prefixed paths so schema metadata invalidates stale executions without admitting harness/runtime files.

- [ ] **Step 6: Run affected suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-openspec:test
git add sdd-core/src/main sdd-openspec/src docs/development/red-green-log.md
git commit -m "feat(openspec): add bounded JSON CLI adapter"
```

### Task 4: Resolve Standard and Custom Authoring Plans

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringPlanResolver.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/AuthoringConfigJson.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/application/AuthoringPlanResolverTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `OpenSpecChangeStatus`, `OpenSpecInstructions`, `AuthoringPlan`, and optional `.sdd/authoring.json` bytes.
- Produces: `AuthoringPlanResolver.resolve` and deterministic mapping/graph hashes.

- [ ] **Step 1: Write failing mapping tests**

Use this custom mapping anchor:

```kotlin
@Test
fun `custom mapping includes unmapped task dependencies in planning approval`() {
    val plan = assertSuccess(
        resolver.resolve(
            status = status("intent", "behavior-contract", "risk-analysis", "architecture", "implementation-plan"),
            instructions = instructionsForEveryArtifact(),
            configBytes = customMappingJson(),
        ),
    )

    assertEquals(
        setOf("behavior-contract", "risk-analysis", "architecture"),
        plan.planningApprovalArtifacts.map { it.value }.toSet(),
    )
}
```

Add exact cases for built-in `spec-driven` with no config file; unknown mapped ID; duplicate semantic membership; empty requirements/design; proposal depending on another artifact; tasks not depending on planning inputs; skipped specs; dependency cycle; absolute target; `..` target; duplicate normalized target; unknown config format version; and byte-stable hashes under reordered JSON object keys.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AuthoringPlanResolverTest*'
```

Expected: compilation fails because `AuthoringPlanResolver` is missing.

- [ ] **Step 3: Implement config DTOs and resolver**

Use this persisted config shape:

```kotlin
@Serializable
internal data class AuthoringConfigJson(
    val formatVersion: Int,
    val schemas: Map<String, SemanticMappingJson>,
)

@Serializable
internal data class SemanticMappingJson(
    val proposal: String,
    val requirements: List<String>,
    val design: List<String>,
    val tasks: String,
)
```

Expose one application entry point:

```kotlin
internal class AuthoringPlanResolver {
    fun resolve(
        status: OpenSpecChangeStatus,
        instructions: Map<AuthoringArtifactId, OpenSpecInstructions>,
        configBytes: ByteArray?,
    ): SddResult<AuthoringPlan>
}
```

Canonicalize nodes by artifact ID, dependencies by ID, targets by forward-slash string, and config mappings by schema key before SHA-256. Reject every invalid case from Step 1 with `SCHEMA_MAPPING_INVALID` and a message containing IDs but no absolute local path.

- [ ] **Step 4: Run suite, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*AuthoringPlanResolverTest*'
git add sdd-cli/src/main sdd-cli/src/test docs/development/red-green-log.md
git commit -m "feat(cli): resolve OpenSpec authoring plans"
```

### Task 5: Persist Durable Authoring History Safely

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/AuthoringJson.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FileAuthoringStore.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/runtime/FileAuthoringStoreTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `AuthoringState` and every nested Task 1 DTO.
- Produces: atomic version-1 storage at `.sdd/changes/<change-id>/authoring-state.json` and intake storage at `intake.md`.

- [ ] **Step 1: Write failing durable-store tests**

Anchor the byte contract:

```kotlin
@Test
fun `round trip preserves complete revision question and decision history`() {
    val root = createTempDirectory("authoring-store")
    val expected = completeAuthoringState()

    assertSuccess(store.create(root, expected.changeId, "goal\n".encodeToByteArray(), expected))

    assertEquals(expected, assertSuccess(store.load(root, expected.changeId))!!.state)
    assertEquals("goal\n", root.resolve(".sdd/changes/change-1/intake.md").readText())
    assertTrue(root.resolve(".sdd/changes/change-1/authoring-state.json").readText().contains("\"formatVersion\": 1"))
}
```

Add exact tests for absent read without writes; identical create; conflicting intake; atomic replacement; unknown version; malformed state; invalid IDs/hashes/ordering; leaf and ancestor symlinks; outside paths; directory leaves; concurrent replacement; and a state rewrite that retains every historical record.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*FileAuthoringStoreTest*'
```

Expected: compilation fails on unresolved `FileAuthoringStore`.

- [ ] **Step 3: Implement versioned JSON and the focused store**

Use this application-facing contract:

```kotlin
internal data class LoadedAuthoringChange(
    val intakeBytes: ByteArray,
    val state: AuthoringState,
)

internal class FileAuthoringStore {
    fun load(root: Path, changeId: ChangeId): SddResult<LoadedAuthoringChange?>
    fun create(root: Path, changeId: ChangeId, intake: ByteArray, state: AuthoringState): SddResult<Unit>
    fun save(root: Path, state: AuthoringState): SddResult<Unit>
}
```

Encode lists in stable order without deduplicating history. `load` must validate `formatVersion == 1`, change/file identity, SHA-256 grammar, unique current revision per artifact, unique current question round, decision subject ordering, and containment. `create` uses create-new semantics for both files; `save` writes a complete temporary sibling and uses `ATOMIC_MOVE` plus `REPLACE_EXISTING`.

- [ ] **Step 4: Run tests, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*FileAuthoringStoreTest*'
git add sdd-cli/src/main sdd-cli/src/test docs/development/red-green-log.md
git commit -m "feat(cli): persist durable authoring history"
```

### Task 6: Add Recoverable `sdd start`

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/StartReceiptStore.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/StartWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StartCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Modify: `sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixtureProject.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/FakeOpenSpecCli.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/StartCommandAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `OpenSpecCli`, `AuthoringPlanResolver`, `FileAuthoringStore`, `ChangeLock`, and injected `Clock`.
- Produces: `StartWorkflow.start` and human/JSON `start` routing.

- [ ] **Step 1: Write failing end-to-end start tests**

Anchor success with:

```kotlin
@Test
fun `start creates OpenSpec metadata durable intake and initial authoring state`() {
    val fixture = CliTestFixture.create(withExistingChange = false)
    val goal = fixture.root.resolve("goal.md").also { it.writeText("Add cache invalidation.\n") }

    val result = fixture.run("start", "add-cache", "--goal-file", goal.toString())

    assertEquals(0, result.exitCode)
    assertEquals("Add cache invalidation.\n", fixture.root.resolve(".sdd/changes/add-cache/intake.md").readText())
    assertTrue(fixture.root.resolve("openspec/changes/add-cache/.openspec.yaml").exists())
}
```

Add exact acceptance cases for stdin; explicit custom schema; invalid ID; missing/oversized goal; both/no goal sources; missing CLI; incompatible capabilities; invalid mapping before canonical creation; identical retry; conflicting goal/schema; unowned existing change; crash after OpenSpec creation with receipt recovery; config drift between preflight and canonical creation; and JSON usage/domain envelopes.

- [ ] **Step 2: Run focused acceptance test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*StartCommandAcceptanceTest*'
```

Expected: the command returns usage exit `2` because `start` is not routed.

- [ ] **Step 3: Add recoverable start contracts**

Use:

```kotlin
internal data class StartRequest(
    val changeId: ChangeId,
    val schemaName: String,
    val goalBytes: ByteArray,
)
internal data class StartOutcome(val changeId: ChangeId, val schemaName: String, val recovered: Boolean)
internal enum class StartPhase { PREPARED, CHANGE_CREATED, COMPLETE }
internal data class StartReceipt(
    val formatVersion: Int,
    val changeId: ChangeId,
    val schemaName: String,
    val goalHash: ArtifactHash,
    val graphHash: ArtifactHash?,
    val expectedScaffold: List<ContentBinding>,
    val phase: StartPhase,
)
```

Store the receipt at `.sdd/runtime/start/<change-id>.json`. Before canonical creation, `PREPARED.expectedScaffold` records every contained change-relative scaffold path/hash produced by the successful preflight; this closes the crash window immediately after `openspec new change` returns. After canonical creation, verify those exact bytes before advancing to `CHANGE_CREATED`. Create the preflight root at `.sdd/runtime/preflight/<change-id>-<goal-hash-prefix>/`, copy only contained OpenSpec configuration/schema inputs plus `.sdd/authoring.json` when present, create the change there through `OpenSpecCli`, then resolve every instruction and validate the plan. Do not copy `.sdd/runtime`, Git metadata, or unrelated repository content.

- [ ] **Step 4: Implement workflow, command, and routing**

Expose:

```kotlin
internal class StartWorkflow {
    fun start(root: Path, request: StartRequest): SddResult<StartOutcome>
}

public class StartCommand internal constructor(private val workflow: StartWorkflow) {
    internal fun run(
        root: Path,
        arguments: List<String>,
        format: CliOutputFormat,
        stdin: InputStream,
        out: PrintStream,
        err: PrintStream,
    ): Int
}
```

Update `SddCli.run` to accept an injectable `InputStream` defaulting to `System.in`, route exactly `start <change-id> --goal-file <path> [--schema <name>]` and `start <change-id> --goal-stdin [--schema <name>]`, default the schema to `spec-driven`, and keep existing overload behavior. Extend `CliTestFixture.create` with `withExistingChange: Boolean = true` so the start acceptance test can request an empty fixture without changing existing tests. Write the initial `AuthoringState` with zero revisions/questions/decisions and hashes from resolved preflight data. On recovery, compare every canonical scaffold byte before finishing or removing only unchanged receipt-owned files.

Create `AuthoringCliTestFixture.kt` as the single home for the acceptance-test vocabulary used later in this plan. In this task implement `startedFixture()`, `run`, `jsonResponse`, `nextJson`, `outcomeType`, `outcomeString`, and `outcomeBindings`. Add the remaining methods only in the task that first needs them: `completeProjectExploration`, `write`, `writeAuthoringResult`, and `submit` in Task 9; `approvedProposalFixture`, `nextReady`, `submitQuestions`, `question`, `answerJson`, and `nextReadyRole` in Task 10; `answeredQuestionsFixture`, `completeArtifact`, and `validRequirement` in Task 11; `approvedPlanningFixture` and `approve` in Task 12; and `readyForDeliveryFixture`, `changeRoot`, `authoringState`, `currentRevision`, and `currentRevisions` in Task 13. Keep these package-internal test helpers; none belong in production APIs.

- [ ] **Step 5: Run affected suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-testkit:test :sdd-cli:test
git add sdd-cli/src sdd-testkit/src docs/development/red-green-log.md
git commit -m "feat(cli): start recoverable authoring changes"
```

### Task 7: Generalize Execution Packages and Submission Validation

**Files:**
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AuthoringExecution.kt`
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/RoleResultValidation.kt`
- Modify: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/ExecutionPackage.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionReader.kt`
- Modify: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ProjectExplorerResultValidator.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringResultValidator.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/SubmissionWorkflow.kt`
- Modify: corresponding tests in `sdd-agent-generic/src/test` and `sdd-cli/src/test`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing `ExecutionPackage`, `GenericExecutionRecord`, and `RoleResultStatus`.
- Produces: optional `AuthoringExecutionContract`, caller-provided `RoleResultValidator`, and parsed authoring operations/questions.

- [ ] **Step 1: Write failing generic-boundary tests**

Add an exporter/reader round-trip whose authoring contract is:

```kotlin
val authoring = AuthoringExecutionContract(
    kind = AuthoringExecutionKind.ARTIFACT,
    artifactIds = listOf(AuthoringArtifactId("proposal")),
    revision = 1,
    graphHash = ArtifactHash("a".repeat(64)),
    instructionHash = ArtifactHash("b".repeat(64)),
    targets = listOf(GeneratedTarget("proposal.md", glob = false)),
)
```

Assert `candidate/` exists, authoring metadata round-trips, existing project-explorer manifests still decode with `authoring == null`, and paths/globs are validated. Add a submission test proving the generic service accepts a caller validator and no longer knows `project`, `dependencies`, or `userIntentGaps` JSON keys.

- [ ] **Step 2: Run focused tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-generic:test --tests '*GenericExecutionExporterTest*' --tests '*GenericSubmissionServiceTest*'
```

Expected: compilation fails on missing authoring and validator contracts.

- [ ] **Step 3: Add exact API contracts**

Create:

```kotlin
public enum class AuthoringExecutionKind { ARTIFACT, QUESTION_REVIEW, CHECKPOINT_REVISION }
public data class AuthoringExecutionContract(
    val kind: AuthoringExecutionKind,
    val artifactIds: List<AuthoringArtifactId>,
    val revision: Int,
    val graphHash: ArtifactHash,
    val instructionHash: ArtifactHash,
    val targets: List<GeneratedTarget>,
)
public data class ValidatedRoleResult(
    val executionId: ExecutionId,
    val status: RoleResultStatus,
    val attributes: Map<String, String> = emptyMap(),
)
public fun interface RoleResultValidator {
    public fun validate(bytes: ByteArray): SddResult<ValidatedRoleResult>
}
```

Add `val authoring: AuthoringExecutionContract? = null` to `ExecutionPackage` and `GenericExecutionRecord`. Extend `SubmissionReceipt` with stable sorted `attributes` and change `submit` to:

```kotlin
public fun submit(
    root: Path,
    expectedExecutionId: ExecutionId,
    submittedFile: Path,
    validator: RoleResultValidator,
): SddResult<SubmissionReceipt>
```

- [ ] **Step 4: Move role-specific parsing to CLI application validators**

`ProjectExplorerResultValidator` must reproduce the current structural checks and return `attributes = mapOf("userIntentGapCount" to count.toString())`. `AuthoringResultValidator` must decode one strict envelope with matching execution ID, status, at most 128 candidate operations, and at most 32 typed questions. It returns only scalar receipt attributes; `AuthoringSubmissionWorkflow` will parse the already-validated persisted result into domain operations.

Use operation JSON with exact fields:

```json
{"type":"WRITE","path":"proposal.md","candidate":"candidate/proposal.md"}
```

Delete operations contain `type` and `path` only. Reject unknown keys, absolute paths, `..`, duplicate normalized targets, symlinks, missing candidates, files over 1 MiB, and aggregate bytes over 4 MiB.

- [ ] **Step 5: Run all affected suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-api:check :sdd-agent-generic:test :sdd-cli:test
git add sdd-agent-api/src sdd-agent-generic/src sdd-cli/src docs/development/red-green-log.md
git commit -m "refactor(agent): support generic authoring results"
```

### Task 8: Add Transactional Candidate Promotion

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/PromotionJson.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/runtime/FilePromotionStore.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ValidationMirror.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/ArtifactPromotionService.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/application/ArtifactPromotionServiceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: validated authoring operations, OpenSpec instructions, `OpenSpecCli.validate`, and current artifact bindings.
- Produces: `PromotionResult` with exact new bindings and recoverable receipts.

- [ ] **Step 1: Write failing publication and recovery tests**

Anchor successful multi-file publication:

```kotlin
@Test
fun `valid multi-file candidate publishes exact bytes after mirror validation`() {
    val request = promotionRequest(
        write("specs/auth/spec.md", "auth\n"),
        write("specs/session/spec.md", "session\n"),
    )

    val result = assertSuccess(service.promote(root, request))

    assertEquals(listOf("specs/auth/spec.md", "specs/session/spec.md"), result.bindings.map { it.path })
    assertEquals("auth\n", changeRoot.resolve("specs/auth/spec.md").readText())
    assertEquals(1, fakeOpenSpec.validations.size)
}
```

Add exact cases for validation failure with zero canonical mutation; replace; allowed prior-revision delete; unmanaged delete rejection; traversal; symlink ancestor/leaf; duplicate operation; file/aggregate/count limits; failure after receipt; failure after first move; identical resume; third-party bytes during resume; unexpected new target; backup verification; state-last ordering; and cleanup failure after completion. Build recovery fixtures by persisting a version-1 receipt through package-internal `FilePromotionStore`, applying exactly the subset of recorded file moves representing the crash point, and then calling `promote` again; do not add a production-only fault-injection hook.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*ArtifactPromotionServiceTest*'
```

Expected: compilation fails because promotion types and service are missing.

- [ ] **Step 3: Implement receipt and request contracts**

Use:

```kotlin
internal enum class CandidateOperationType { WRITE, DELETE }
internal data class CandidateOperation(val type: CandidateOperationType, val target: Path, val candidate: Path?)
internal data class PromotionRequest(
    val executionId: ExecutionId,
    val changeId: ChangeId,
    val artifactIds: List<AuthoringArtifactId>,
    val operations: List<CandidateOperation>,
    val allowedTargets: List<GeneratedTarget>,
    val previousBindings: List<ContentBinding>,
)
internal data class PromotionResult(val bindings: List<ContentBinding>, val recovered: Boolean)
internal enum class PromotionPhase { PREPARED, FILES_APPLIED, STATE_RECORDED, COMPLETE }
```

Persist `.sdd/runtime/promotions/<execution-id>.json` with version `1`, sorted target records, expected old hash-or-absence, requested new hash-or-tombstone, backup path/hash, and phase.

- [ ] **Step 4: Implement mirror validation and resumable publication**

`ValidationMirror` creates `.sdd/runtime/validation/<execution-id>/`, copies contained OpenSpec configuration, main specs, and current change without following symlinks, applies candidates there, and returns the mirror root. `ArtifactPromotionService` invokes `OpenSpecCli.validate` on that root before creating a receipt.

Prepare complete temporary siblings before applying any operation. On resume, each target must equal its recorded old state or new state; any third state yields `PROMOTION_CONFLICT`. Update the receipt after file application and after the caller records durable authoring state. Make the service expose:

```kotlin
internal fun promote(root: Path, request: PromotionRequest): SddResult<PromotionResult>
internal fun markStateRecorded(root: Path, executionId: ExecutionId): SddResult<Unit>
```

- [ ] **Step 5: Run tests, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*ArtifactPromotionServiceTest*'
git add sdd-cli/src/main sdd-cli/src/test docs/development/red-green-log.md
git commit -m "feat(cli): publish authoring artifacts transactionally"
```

### Task 9: Deliver Proposal Authoring and Its Approval

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringRoles.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringNextWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringSubmissionWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/DecisionWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/ApproveCommand.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/RejectCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/{NextWorkflow,SubmissionWorkflow}.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{SddCli,Main,NextCommand}.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/ProposalAuthoringAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: started authoring state, completed project-exploration state, OpenSpec instructions, generic authoring package, promotion service, and core decider.
- Produces: proposal candidate execution, publication, `proposal-approved`, and rejection revision loop.

- [ ] **Step 1: Write the proposal vertical-slice RED**

```kotlin
@Test
fun `approved project context creates proposal execution then exact approval checkpoint`() {
    val fixture = startedFixture()
    fixture.completeProjectExploration()

    val ready = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse()
    fixture.writeAuthoringResult(ready, write("proposal.md", "## Why\n\nNeed cache.\n"))
    assertEquals(0, fixture.submit(ready).exitCode)
    val approval = fixture.run("--format", "json", "next", fixture.changeId.value).jsonResponse()

    assertEquals("APPROVAL_REQUIRED", approval.outcomeType())
    assertEquals("proposal-approved", approval.outcomeString("checkpointId"))
    assertEquals(listOf("proposal.md"), approval.outcomeBindings().map { it.path })
}
```

Add exact cases for proposal before project exploration forbidden; active execution reuse; changed repository/OpenSpec/instructions superseding execution; invalid candidate; stale submit; validation failure; approval idempotency; stale approval; rejection requiring non-empty feedback; rejection scheduling revision 2; byte-identical rejected proposal refusing promotion; and preservation of an unstated existing change's legacy completion behavior.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*ProposalAuthoringAcceptanceTest*'
```

Expected: after project exploration, `next` returns legacy `COMPLETE` rather than a proposal execution.

- [ ] **Step 3: Define the proposal role and workflow delegation**

Add `AuthoringRoles.proposal` with role ID `proposal-author`, version `1`, repository/OpenSpec read, no repository/OpenSpec direct write, `SAFE_READ_ONLY` shell, and only candidate output scopes. Its output schema requires `executionId`, `status`, `artifactIds`, `operations`, `questions`, and `summary`.

`NextWorkflow` must delegate to `AuthoringNextWorkflow` only when `FileAuthoringStore.load` returns a started change and the existing project-exploration decider is complete. Existing unstarted changes retain current behavior.

- [ ] **Step 4: Implement authoring submission and decision commands**

`AuthoringSubmissionWorkflow` verifies the current active authoring execution, parses the persisted validated result, promotes it, calls `AuthoringInvalidator.revise`, saves authoring state, marks promotion state recorded, and only then returns success.

Expose:

```kotlin
internal class DecisionWorkflow {
    fun approve(root: Path, changeId: ChangeId, checkpoint: ApprovalId): SddResult<ApprovalDecision>
    fun reject(root: Path, changeId: ChangeId, checkpoint: ApprovalId, feedback: String): SddResult<ApprovalDecision>
}
```

Approval compares the requested checkpoint with `AuthoringNext.ApprovalRequired`; rejection calls `AuthoringInvalidator.reject`, causing the decider to schedule `AuthoringNext.ReviseCheckpoint`. Both use the per-change lock and injected clock.

Route exactly `approve <change-id> <checkpoint>` and `reject <change-id> <checkpoint> --feedback-file <path>`. Read feedback bytes only after argument validation, reject empty or greater-than-64-KiB feedback, and never accept feedback as an inline process argument.

- [ ] **Step 5: Run affected suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): author and approve proposals"
```

### Task 10: Add Structured Questions and Answers

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AnswerWorkflow.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/AnswerCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/{AuthoringRoles,AuthoringNextWorkflow,AuthoringSubmissionWorkflow}.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{SddCli,Main,NextCommand}.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringQuestionsAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: approved proposal binding and typed authoring result questions.
- Produces: durable current `QuestionRound`, `NEEDS_USER_INPUT`, and exact complete answer-set acceptance.

- [ ] **Step 1: Write failing question-loop tests**

```kotlin
@Test
fun `question submission stops next until exact answers are recorded`() {
    val fixture = approvedProposalFixture()
    val ready = fixture.nextReady("question-reviewer")
    fixture.submitQuestions(ready, question("cache-scope", "Which endpoints?"))

    assertEquals("NEEDS_USER_INPUT", fixture.nextJson().outcomeType())
    assertEquals(0, fixture.answerJson("cache-scope" to "All public GET endpoints").exitCode)
    assertEquals("openspec-artifact-author", fixture.nextReadyRole())
}
```

Add exact cases for a confirmed empty round; duplicate IDs; 33 questions; unknown/duplicate/partial answers; 64-KiB limit; stale round hash; identical answer retry; changed proposal superseding answers; follow-up questions from an artifact role; and no answer inferred from model summary.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AuthoringQuestionsAcceptanceTest*'
```

Expected: `next` cannot create `question-reviewer` and `answer` is a usage error.

- [ ] **Step 3: Implement question review and answer storage**

Add role ID `question-reviewer`, version `1`, no candidate file targets, and a schema that permits `COMPLETED` with an empty questions list or `NEEDS_USER_INPUT` with 1–32 questions.

Use answer input:

```json
{
  "formatVersion": 1,
  "roundId": "questions-0001",
  "roundHash": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
  "answers": [
    {"questionId": "cache-scope", "value": "All public GET endpoints"}
  ]
}
```

`roundHash` is the SHA-256 of the canonical round ID, bound inputs, questions, resume artifact IDs, and requested revision before answers are attached. `AnswerWorkflow.answer(root, changeId, bytes)` verifies the current round ID/hash, exact ID set, option membership unless free-form is allowed, and answer bounds; appends answers in question order atomically and returns the updated round. An identical canonical answer set is idempotent. Initial question review stores empty `resumeArtifacts`; a follow-up round stores the interrupted artifact IDs and requested revision. After answers, the decider returns `ResumeAfterQuestions`, and the successful resumed submission marks that round `SUPERSEDED` before selecting the next graph node.

Route exactly `answer <change-id> --file <answers-file>`; validate arguments before reading the file, and do not accept answers inline or infer them from stdin/model prose.

- [ ] **Step 4: Render outcomes, run suites, record evidence, and commit**

`NEEDS_USER_INPUT` JSON must contain `changeId`, `roundId`, `roundHash`, ordered questions, `answerSchemaVersion: 1`, and `answerCommand`. Human output prints the same questions, hash, and command.

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-cli:test
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): persist authoring questions and answers"
```

### Task 11: Author the Planning Bundle and Support Rejection Revisions

**Files:**
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/{AuthoringRoles,AuthoringNextWorkflow,AuthoringSubmissionWorkflow,DecisionWorkflow}.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/PlanningBundleAcceptanceTest.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CustomSchemaAuthoringAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: resolved question round, OpenSpec ready graph, generic artifact executions, and transactional promotion.
- Produces: requirements/design/unmapped planning revisions and `planning-approved`.

- [ ] **Step 1: Write failing planning-bundle tests**

```kotlin
@Test
fun `specs and design complete before one planning approval`() {
    val fixture = answeredQuestionsFixture()

    fixture.completeArtifact("specs", write("specs/cache/spec.md", validRequirement()))
    fixture.completeArtifact("design", write("design.md", "## Context\n\nCache design.\n"))
    val next = fixture.nextJson()

    assertEquals("APPROVAL_REQUIRED", next.outcomeType())
    assertEquals("planning-approved", next.outcomeString("checkpointId"))
    assertEquals(listOf("design.md", "specs/cache/spec.md"), next.outcomeBindings().map { it.path })
}
```

Add exact cases for requirements before design; OpenSpec-blocked artifact; extra custom artifact in the task dependency closure; deterministic topological tie-breaking by artifact ID; multi-file specs; constrained obsolete-spec deletion; planning approval idempotency/staleness; rejection with feedback; unchanged rejection candidate refused; revision replacing only specs; revision replacing only design; new questions during revision; and downstream tasks supersession.

- [ ] **Step 2: Run focused tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*PlanningBundleAcceptanceTest*' --tests '*CustomSchemaAuthoringAcceptanceTest*'
```

Expected: after answers, no generic planning artifact execution is available.

- [ ] **Step 3: Implement generic planning selection**

For every incomplete planning artifact, load fresh OpenSpec status and instructions, require `READY`, and create an `ARTIFACT` execution using one compiled neutral role definition with role ID `openspec-artifact-author`, version `1`. Pass the actual artifact ID in `AuthoringExecutionContract` rather than generating Kotlin role declarations per schema.

Select mapped requirements first, then mapped design, then other artifacts in the transitive task dependency closure. Within a group, choose the first topologically ready artifact sorted by ID. If OpenSpec and the stored graph disagree, return `STALE_CONFIGURATION`.

- [ ] **Step 4: Implement bundle revision after rejection**

Use one compiled role `openspec-planning-reviser`, version `1`, with `AuthoringExecutionKind.CHECKPOINT_REVISION` and the complete current planning subject. The result may write/delete only targets belonging to that subject. Require at least one changed binding; reject byte-identical output with `ARTIFACT_VALIDATION_FAILED`, keep the rejection current, and return to the same revision execution without publishing or appending an artifact revision.

- [ ] **Step 5: Run affected suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): author and revise planning bundles"
```

### Task 12: Author Tasks and Reach `READY_FOR_DELIVERY`

**Files:**
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/{AuthoringRoles,AuthoringNextWorkflow,AuthoringSubmissionWorkflow,DecisionWorkflow}.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{NextCommand,StatusCommand}.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/TasksAuthoringAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: current `planning-approved` subject and OpenSpec tasks instructions.
- Produces: tasks revision, `tasks-approved`, and terminal `READY_FOR_DELIVERY`.

- [ ] **Step 1: Write failing terminal-flow tests**

```kotlin
@Test
fun `approved tasks end authoring without exposing implementation`() {
    val fixture = approvedPlanningFixture()
    fixture.completeArtifact("tasks", write("tasks.md", "## 1. Cache\n\n- [ ] 1.1 Add contract test\n"))
    assertEquals(0, fixture.approve("tasks-approved").exitCode)

    val next = fixture.nextJson()

    assertEquals("READY_FOR_DELIVERY", next.outcomeType())
    assertFalse(next.toString().contains("apply"))
    assertFalse(next.toString().contains("implementationCommand"))
}
```

Add exact cases for tasks blocked before planning approval; stale tasks submission; tasks rejection/revision; byte-identical rejected tasks refusing promotion; manual tasks hash change requiring reapproval; identical final approval; all three checkpoint bindings in terminal JSON; and exit code `0` for terminal `next`.

- [ ] **Step 2: Run focused test and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*TasksAuthoringAcceptanceTest*'
```

Expected: the workflow has no tasks execution or delivery-ready outcome.

- [ ] **Step 3: Implement tasks role and terminal projection**

Use role ID `openspec-tasks-author`, version `1`, exact current planning bindings, fresh OpenSpec instructions, and only the mapped task artifact targets. `TASKS_APPROVED` subject is the current task bindings plus every binding from the current `planning-approved` subject. This prevents a tasks approval from surviving a planning revision while keeping every `ContentBinding.path` repository-relative.

`READY_FOR_DELIVERY` contains the current proposal, planning, and tasks checkpoint IDs plus their sorted subject hashes. It creates no execution, runs no named command, changes no task checkbox, and grants no repository write scope.

- [ ] **Step 4: Run suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-cli:test
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): finish authoring at delivery-ready"
```

### Task 13: Reconcile Manual Edits and Configuration Drift

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringDriftReconciler.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/AuthoringStatusQuery.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/{AuthoringNextWorkflow,AuthoringSubmissionWorkflow,AnswerWorkflow,DecisionWorkflow,StatusQuery}.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StatusCommand.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringDriftAcceptanceTest.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringStatusReadOnlyTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliTestFixture.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: current OpenSpec bytes/status/validation and durable authoring state.
- Produces: read-only drift projection or persisted `EXTERNAL_EDIT` revisions before mutation.

- [ ] **Step 1: Write failing drift and read-only tests**

```kotlin
@Test
fun `valid manual proposal edit becomes external revision and invalidates descendants`() {
    val fixture = readyForDeliveryFixture()
    fixture.changeRoot.resolve("proposal.md").writeText("## Why\n\nChanged manually.\n")

    val next = fixture.nextJson()

    assertEquals("APPROVAL_REQUIRED", next.outcomeType())
    assertEquals("proposal-approved", next.outcomeString("checkpointId"))
    assertEquals(EXTERNAL_EDIT, fixture.authoringState().currentRevision("proposal").producer)
    assertTrue(fixture.authoringState().currentRevisions().none { it.artifactId.value == "tasks" })
}
```

Add exact cases for manual specs, design, tasks, added glob member, deleted member, invalid OpenSpec edit, disappearing artifact, changed mapping, changed graph, `status` showing drift without byte/timestamp mutation, every mutating command reconciling before its own transition, and deleting the entire `.sdd/runtime` tree before constructing a fresh CLI instance. The fresh instance must request a new project-exploration execution for the current repository/OpenSpec fingerprint; after that execution is submitted, it resumes from the committed authoring revisions and approvals rather than restarting the feature.

- [ ] **Step 2: Run focused tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AuthoringDriftAcceptanceTest*' --tests '*AuthoringStatusReadOnlyTest*'
```

Expected: manual bytes either remain unrecorded or stale approvals incorrectly survive.

- [ ] **Step 3: Implement inspect/reconcile separation**

Expose:

```kotlin
internal sealed interface DriftInspection {
    data object Clean : DriftInspection
    data class ValidExternalRevisions(val revisions: List<ArtifactRevision>) : DriftInspection
    data class Invalid(val failure: SddFailure) : DriftInspection
    data class StaleConfiguration(val failure: SddFailure) : DriftInspection
}

internal class AuthoringDriftReconciler {
    fun inspect(root: Path, plan: AuthoringPlan, state: AuthoringState): SddResult<DriftInspection>
    fun reconcile(root: Path, plan: AuthoringPlan, state: AuthoringState): SddResult<AuthoringState>
}
```

`inspect` reads only and validates a private mirror. `reconcile` calls `inspect`, applies external revisions through `AuthoringInvalidator`, and saves once under the existing caller-held change lock. `AuthoringStatusQuery` uses only `inspect`; all mutating workflows call `reconcile` before evaluating their requested transition.

- [ ] **Step 4: Run suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test
git add sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): reconcile manual authoring edits"
```

### Task 14: Complete JSON, Doctor, and Agent-Skill Contracts

**Files:**
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/{JsonCliOutput,NextCommand,StatusCommand,DoctorCommand,SddCli,Main}.kt`
- Modify: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/SddFeatureContract.kt`
- Modify: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/{AgentDoctorTest,AgentProjectIntegrationContractTest,BuiltInAgentProvidersTest}.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/JsonCliProtocolAcceptanceTest.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AuthoringCliUsageTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: every Task 6–13 command and authoring outcome.
- Produces: stable machine/human protocol and one neutral skill loop for Claude/Qwen.

- [ ] **Step 1: Write failing exact JSON and skill snapshots**

Add one exact JSON assertion per new command and outcome. The approval stop anchor is:

```json
{
  "formatVersion": 1,
  "command": "next",
  "ok": true,
  "outcome": {
    "type": "APPROVAL_REQUIRED",
    "changeId": "add-cache",
    "checkpointId": "proposal-approved",
    "bindings": [{"path":"proposal.md","hash":"a931792dd51c8f5e5f370fcdc988b78afd037679ffff8285a1e5b880dfd93c26"}],
    "approveCommand": "sdd approve add-cache proposal-approved",
    "rejectCommand": "sdd reject add-cache proposal-approved --feedback-file feedback.md"
  }
}
```

The hash above is the literal SHA-256 of the fixture bytes `## Why\n\nNeed cache.\n`. Add exact snapshots for `start`, `answer`, `approve`, `reject`, `NEEDS_USER_INPUT`, `READY_FOR_DELIVERY`, every new domain error, and usage exit `2`. Add skill assertions for the 10-action cap, start guidance, answer/approve/reject pauses, no direct OpenSpec writes, and no automatic apply.

- [ ] **Step 2: Run focused tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*JsonCliProtocolAcceptanceTest*' --tests '*AuthoringCliUsageTest*' \
  :sdd-agent-local-cli:test
```

Expected: new outcomes/commands are missing from JSON and the neutral skill snapshot.

- [ ] **Step 3: Finish renderers and doctor composition**

Render human and JSON output from the same outcome values. `next` returns exit `0` for `READY`, `NEEDS_USER_INPUT`, `APPROVAL_REQUIRED`, and `READY_FOR_DELIVERY`; genuine `BLOCKED`/no-action and domain failures return `1`; usage returns `2`.

Extend doctor output with:

```json
"openspec":{"status":"AVAILABLE","capabilities":["instructions-json","new-change-json","schemas-json","status-json","validate-json"]}
```

Never include raw version output, executable path, environment, stderr, or absolute project paths. `doctor` performs only read-only capability probes and does not create a preflight change.

- [ ] **Step 4: Update the neutral skill and regenerate provider expectations**

The skill must:

1. run JSON doctor;
2. tell a user with no change to run `sdd start` with a reviewed goal file;
3. process `READY` through the candidate directory only;
4. present `NEEDS_USER_INPUT`, create a version-1 answers file, and call `answer` only after explicit answers;
5. present bindings for `APPROVAL_REQUIRED` and call approve/reject only after explicit choice;
6. stop at `READY_FOR_DELIVERY` without apply or source editing;
7. preserve the existing ten-`next` outcome limit and safety conditions.

- [ ] **Step 5: Run suites, record evidence, and commit**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test :sdd-cli:test
git add sdd-agent-local-cli/src sdd-cli/src docs/development/red-green-log.md
git commit -m "feat(cli): expose authoring protocol to local agents"
```

### Task 15: Verify Real OpenSpec Compatibility and Publish Documentation

> Update 2026-09-28: the real-CLI adapter and `sdd start` contract checks were moved before Task 7 and run against OpenSpec 1.13.2 under the [separate compatibility plan](2026-09-28-openspec-1-13-2-real-cli-contract.md). See [recorded evidence](../../development/openspec-1.13.2-compatibility.md). The remaining bilingual guides, final lifecycle verification, and continuation updates still belong to Task 15; the historical 1.13.0 instructions below are retained as the original plan, not as current compatibility evidence.

**Files:**
- Create: `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecCliCompatibilityTest.kt`
- Modify: `sdd-openspec/build.gradle.kts`
- Create: `docs/guides/feature-lifecycle.md`
- Create: `docs/guides/feature-lifecycle.ru.md`
- Modify: `README.md`
- Modify: `docs/development/continuation.md`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: complete authoring lifecycle and the official `@fission-ai/openspec@1.13.0` CLI.
- Produces: opt-in real compatibility evidence, executable bilingual guides, and the new continuation boundary.

- [ ] **Step 1: Add an opt-in real-CLI compatibility task**

Add a JUnit tag `openspec-compatibility`, exclude it from the normal `test` task, and register a Gradle `openspecCompatibilityTest` task that includes only that tag. `OpenSpecCliCompatibilityTest` uses an isolated temporary repository and the `openspec` executable already on `PATH` to assert:

```kotlin
import org.gradle.api.tasks.testing.Test

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("openspec-compatibility")
    }
}

tasks.register<Test>("openspecCompatibilityTest") {
    description = "Runs the opt-in contract against the installed OpenSpec CLI"
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("openspec-compatibility")
    }
}
```

Then add this compatibility test:

```kotlin
@Test
@Tag("openspec-compatibility")
fun `OpenSpec 1_13_0 public JSON workflow satisfies the harness adapter contract`() {
    val root = createTempDirectory("openspec-compatibility").also {
        it.resolve("openspec").createDirectories()
        it.resolve("openspec/config.yaml").writeText("schema: spec-driven\n")
    }
    val cli = ProcessOpenSpecCli()

    assertSuccess(cli.createChange(root, ChangeId("compat-change"), "spec-driven"))
    val status = assertSuccess(cli.status(root, ChangeId("compat-change")))
    val proposal = assertSuccess(cli.instructions(root, ChangeId("compat-change"), AuthoringArtifactId("proposal")))

    assertEquals("spec-driven", status.schemaName)
    assertEquals("proposal", proposal.artifactId.value)
    assertEquals(listOf(GeneratedTarget("proposal.md", glob = false)), proposal.generatedTargets)
}
```

The CI/install command is pinned:

```bash
npm install --global @fission-ai/openspec@1.13.0
```

- [ ] **Step 2: Run normal tests and the installed compatibility test**

Run normal offline tests first. Then, in an environment with Node.js 20.19.0+ and OpenSpec 1.13.0 installed, run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-openspec:openspecCompatibilityTest
```

Expected: both fake-adapter tests and real OpenSpec compatibility pass. Record the installed package version and command outcome in the RED/GREEN log, but do not persist its executable path.

- [ ] **Step 3: Write executable English and Russian guides**

Both guides must include the exact supported prerequisites and commands:

```bash
npm install --global @fission-ai/openspec@1.13.0
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd init
sdd doctor
sdd start add-cache --goal-file feature-goal.md
sdd status add-cache
```

Document proposal, questions, answer-file shape, requirements/specs, design, the three approval/rejection commands, tasks, manual-edit invalidation, interrupted submission recovery, configuration drift, and the terminal `READY_FOR_DELIVERY` boundary. State explicitly that apply, implementation, review, and archive are not implemented.

- [ ] **Step 4: Update project memory and verify language parity**

Link the new spec, plan, and both guides from README and continuation. Update the continuation boundary from project exploration to approved tasks. Compare every shell/JSON code block between English and Russian guides; commands, flags, paths, versions, and JSON keys must be byte-identical.

- [ ] **Step 5: Run complete verification**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false clean check
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-openspec:openspecCompatibilityTest
git diff --check
git status --short
```

Expected: all tasks pass; no unexpected file is staged; the only preserved unrelated untracked file remains `.superpowers/sdd/2026-09-01-repository-local-cli-agent-integration/task-4-report.md` unless its owner has removed it.

- [ ] **Step 6: Inspect dependencies and run the pre-push secret guard**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-core:dependencies :sdd-openspec:dependencies :sdd-agent-generic:dependencies :sdd-cli:dependencies
.git/hooks/pre-push
```

Expected: no OpenSpec implementation library, YAML parser, LLM SDK, DI container, database, or new module; secret guard succeeds.

- [ ] **Step 7: Record final evidence and commit documentation**

Append all verification commands, exact pass outcomes, compatibility version, dependency conclusion, and secret-scan outcome to `docs/development/red-green-log.md`, then run:

```bash
git add README.md \
  docs/guides/feature-lifecycle.md \
  docs/guides/feature-lifecycle.ru.md \
  docs/development/continuation.md \
  docs/development/red-green-log.md \
  sdd-openspec/build.gradle.kts \
  sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecCliCompatibilityTest.kt
git commit -m "docs: publish OpenSpec authoring lifecycle"
```

Do not push until `git diff --cached --name-only`, the complete staged diff, and the pre-push secret guard confirm that no secret, token, credential, private key, environment dump, or unrelated file will enter the remote repository.

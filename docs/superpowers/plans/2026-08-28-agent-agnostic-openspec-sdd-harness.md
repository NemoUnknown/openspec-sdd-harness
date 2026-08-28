# Agent-Agnostic OpenSpec SDD Harness Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the first reproducible `project-explorer` vertical slice, from `sdd next <change>` through a generic execution package to validated `sdd submit`.

**Architecture:** A Kotlin/JVM multi-module CLI keeps domain contracts in `sdd-core`, agent boundaries in `sdd-agent-api`, and concrete OpenSpec, Git, profile, and generic-adapter behavior behind narrow modules. `sdd-cli` composes those modules without a DI framework; repository files and content hashes provide durable memory and evidence.

**Tech Stack:** Java 21 toolchain, Kotlin 2.4.10, Gradle 9.7.1, Kotlin Test on JUnit Platform, kotlinx.serialization JSON 1.11.0.

**Spec:** `docs/superpowers/specs/2026-08-28-agent-agnostic-openspec-sdd-harness-design.md`

## Global Constraints

- Core must not depend on OpenSpec, Git, Spring, Gradle, Maven, or an agent vendor.
- The nine requested modules must exist: `sdd-core`, `sdd-cli`, `sdd-openspec`, `sdd-agent-api`, `sdd-agent-generic`, `sdd-vcs-git`, `sdd-profile-api`, `sdd-profile-java-spring`, and `sdd-testkit`.
- Workflows refer only to role IDs, named command IDs, and approval IDs; they never contain arbitrary shell text.
- Runtime writes remain under `.sdd/runtime` and reject normalized or symlink-resolved path escapes.
- The only non-test runtime library in the first increment is `org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0`.
- No Spring Framework, dependency-injection container, database, LLM SDK, vector store, semantic search, or generic JSON Schema engine.
- Contracts may precede tests, but no production behavior may be implemented until a focused test has failed for the intended missing behavior.
- Every RED run must be preserved in `docs/development/red-green-log.md` with the command, failing test, and expected failure reason.
- Java 21 is the compilation and test toolchain; Gradle runs through the checked-in wrapper.

---

## File Structure

```text
build.gradle.kts                              shared repositories, Kotlin/JVM and test conventions
settings.gradle.kts                           module declarations
gradle.properties                             reproducible Gradle defaults
gradle/libs.versions.toml                     Kotlin and serialization versions
gradlew, gradlew.bat, gradle/wrapper/**        checked-in Gradle 9.7.1 wrapper
.gitignore                                    build and runtime exclusions

sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/WorkflowDefinition.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/NextActionDecider.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/artifact/Artifact.kt
sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt
sdd-core/src/test/kotlin/dev/sdd/harness/core/workflow/NextActionDeciderTest.kt

sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AgentContracts.kt
sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/ExecutionPackage.kt
sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/RoleContracts.kt

sdd-profile-api/src/main/kotlin/dev/sdd/harness/profile/ProjectProfile.kt
sdd-profile-api/src/main/kotlin/dev/sdd/harness/profile/ProjectDiscovery.kt

sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecChangeSource.kt
sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/FileOpenSpecChangeSourceTest.kt

sdd-vcs-git/src/main/kotlin/dev/sdd/harness/vcs/GitRevisionSource.kt
sdd-vcs-git/src/test/kotlin/dev/sdd/harness/vcs/ProcessGitRevisionSourceTest.kt

sdd-profile-java-spring/src/main/kotlin/dev/sdd/harness/profile/spring/JavaSpringProjectExplorer.kt
sdd-profile-java-spring/src/test/kotlin/dev/sdd/harness/profile/spring/JavaSpringProjectExplorerTest.kt

sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt
sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt
sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt
sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporterTest.kt
sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionServiceTest.kt

sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixtureProject.kt
sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixedSources.kt

sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/NextCommand.kt
sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SubmitCommand.kt
sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt

docs/development/red-green-log.md             auditable RED/GREEN evidence
docs/development/continuation.md              CLI-only continuation guide
```

Files remain focused by responsibility. Serialization DTOs stay inside `sdd-agent-generic`; core contracts are not annotated for a specific JSON library.

The module dependency declarations are fixed as follows:

```text
sdd-core                     -> Kotlin standard library only
sdd-agent-api                -> sdd-core
sdd-profile-api              -> sdd-core
sdd-openspec                 -> sdd-core, sdd-agent-api
sdd-vcs-git                  -> sdd-core
sdd-profile-java-spring      -> sdd-core, sdd-profile-api
sdd-agent-generic            -> sdd-core, sdd-agent-api, kotlinx-serialization-json
sdd-testkit                  -> sdd-core, sdd-agent-api, sdd-profile-api
sdd-cli                      -> every production module, kotlinx-serialization-json
```

Tests use `testImplementation(kotlin("test"))`; modules consuming testkit use `testImplementation(project(":sdd-testkit"))`. No module exposes kotlinx.serialization types in its public API.

---

### Task 1: Bootstrap the Build and Declare Contracts

**Files:**
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `gradle.properties`
- Create: `gradle/libs.versions.toml`
- Create: `.gitignore`
- Create: `gradlew`
- Create: `gradlew.bat`
- Create: `gradle/wrapper/gradle-wrapper.jar`
- Create: `gradle/wrapper/gradle-wrapper.properties`
- Create: all nine module `build.gradle.kts` files
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/id/Identifiers.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/WorkflowDefinition.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/artifact/Artifact.kt`
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt`
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AgentContracts.kt`
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/ExecutionPackage.kt`
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/RoleContracts.kt`
- Create: `sdd-profile-api/src/main/kotlin/dev/sdd/harness/profile/ProjectProfile.kt`
- Create: `sdd-profile-api/src/main/kotlin/dev/sdd/harness/profile/ProjectDiscovery.kt`
- Create: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: the approved design specification.
- Produces: compile-only DTOs and interfaces used by every later task; no workflow, I/O, validation, or orchestration behavior.

- [ ] **Step 1: Configure the version catalog and modules**

Use these exact versions in `gradle/libs.versions.toml`:

```toml
[versions]
kotlin = "2.4.10"
serialization = "1.11.0"

[libraries]
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }

[plugins]
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
```

Declare all nine modules in `settings.gradle.kts`. Configure Maven Central, Java 21 toolchains, explicit API mode, Kotlin Test, and JUnit Platform once in the root build. Apply `application` only to `sdd-cli`; set its main class to `dev.sdd.harness.cli.MainKt`.

- [ ] **Step 2: Generate and pin the wrapper**

Download the official Gradle 9.7.1 binary distribution into a temporary directory, verify SHA-256 `acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a`, run its `gradle wrapper --gradle-version 9.7.1 --distribution-type bin`, and remove the temporary directory. Set the same value as `distributionSha256Sum` in `gradle-wrapper.properties`, download the published `gradle-9.7.1-wrapper.jar.sha256`, and verify the generated wrapper JAR before committing it. Do not depend on a machine-installed Gradle.

- [ ] **Step 3: Declare the value and workflow contracts**

Create non-blank typed identifiers and the approved workflow action model:

```kotlin
@JvmInline public value class ExecutionId(public val value: String) {
    init { require(value.isNotBlank()) { "execution id must not be blank" } }
}

public data class WorkflowDefinition(
    val id: WorkflowId,
    val version: String,
    val stages: List<StageDefinition>,
)

public sealed interface ActionDefinition {
    public data class ExecuteRole(val role: RoleId) : ActionDefinition
    public data class ExecuteCommand(val command: CommandId) : ActionDefinition
    public data class RequestApproval(val approval: ApprovalId) : ActionDefinition
}
```

Include identifiers named in the spec and `Artifact(contentHash, producedBy, createdAt)`. Use `java.time.Instant`; do not introduce a time library.

- [ ] **Step 4: Declare failure contracts**

```kotlin
public enum class FailureCode {
    CHANGE_NOT_FOUND,
    NO_ACTION_AVAILABLE,
    EXECUTION_NOT_FOUND,
    EXECUTION_ALREADY_COMPLETED,
    EXECUTION_ID_MISMATCH,
    ROLE_OUTPUT_INVALID,
    AGENT_CAPABILITY_MISMATCH,
    IO_FAILURE,
}

public data class SddFailure(
    val code: FailureCode,
    val message: String,
)
```

Expected domain functions return a sealed result rather than throwing for these failures. Programmer errors such as blank identifiers may use `require`.

- [ ] **Step 5: Declare agent and profile contracts**

```kotlin
public interface AgentAdapter {
    public val id: AgentId
    public fun capabilities(): AgentCapabilities
    public fun execute(request: AgentExecutionRequest): AgentExecutionResult
}

public interface ProjectExplorer {
    public fun explore(root: Path, change: ChangeSummary): ProjectDiscovery
}

public data class NamedCommand(
    val executable: String,
    val arguments: List<String>,
)
```

`ExecutionPackage` contains the exact fields from the design. `ContextResource` contains relative path, content hash, and inclusion reason. `ProjectDiscovery` contains literal project facts, convention evidence, analogous implementations, reuse candidates, and user-intent gaps.

- [ ] **Step 6: Compile the contracts**

Run:

```bash
./gradlew --no-daemon --non-interactive clean compileKotlin
```

Expected: all nine modules are present and public contracts compile. This is a contract/scaffolding checkpoint, not a claim that behavior exists.

- [ ] **Step 7: Commit the contracts**

```bash
git add .gitignore gradle gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts */build.gradle.kts sdd-core sdd-agent-api sdd-profile-api docs/development/red-green-log.md
git commit -m "build: bootstrap SDD harness contracts"
```

---

### Task 2: Decide the Next Workflow Action

**Files:**
- Create: `sdd-core/src/main/kotlin/dev/sdd/harness/core/workflow/NextActionDecider.kt`
- Create: `sdd-core/src/test/kotlin/dev/sdd/harness/core/workflow/NextActionDeciderTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `WorkflowDefinition`, `StageDefinition`, `ActionDefinition`, `StageId`, `GateId`.
- Produces: `NextActionDecider.decide(workflow, state): NextActionResult` and immutable `WorkflowState(completedStages, satisfiedGates, completedActions)`.

- [ ] **Step 1: Write a failing dependency-order test**

```kotlin
@Test
fun `selects the first action whose stage dependencies are complete`() {
    val result = NextActionDecider().decide(featureWorkflow, stateWithDiscoveryComplete)

    assertEquals(
        NextAction.Ready(StageId("project-exploration"), 0, ActionDefinition.ExecuteRole(RoleId("project-explorer"))),
        result,
    )
}
```

The fixture includes an earlier completed discovery stage and a project-exploration stage requiring it.

- [ ] **Step 2: Run the focused test and record RED**

Run:

```bash
./gradlew --no-daemon --non-interactive :sdd-core:test --tests '*NextActionDeciderTest.selects*'
```

Expected: compilation fails because `NextActionDecider` does not exist. Record the command and missing-symbol reason in the RED/GREEN log.

- [ ] **Step 3: Implement only dependency and action selection**

Iterate stages in definition order. A stage is eligible only when every `requires` entry is completed. Return its first uncompleted action. Do not add retries, parallel actions, or persistence.

- [ ] **Step 4: Verify GREEN**

Run the focused test, then `./gradlew :sdd-core:test`. Expected: both exit successfully.

- [ ] **Step 5: Add a failing gate-block test**

```kotlin
@Test
fun `does not advance past a stage with unsatisfied gates`() {
    val result = NextActionDecider().decide(featureWorkflow, stateWithActionDoneButGateMissing)

    assertEquals(NextAction.Blocked(setOf(GateId("project-context-valid"))), result)
}
```

Run it and record RED because the current implementation advances or returns no action rather than the literal blocked gate.

- [ ] **Step 6: Implement gate blocking and terminal behavior**

When all actions in the current eligible stage are complete, return `Blocked` for its missing gates. Advance only when all its gates are satisfied. Return `Complete` only after every stage is complete and `NoActionAvailable` when dependency data is invalid.

- [ ] **Step 7: Run the module suite and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-core:test
git add sdd-core docs/development/red-green-log.md
git commit -m "feat(core): decide the next workflow action"
```

---

### Task 3: Read an OpenSpec Change Through a Public File Boundary

**Files:**
- Create: `sdd-openspec/src/main/kotlin/dev/sdd/harness/openspec/OpenSpecChangeSource.kt`
- Create: `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/FileOpenSpecChangeSourceTest.kt`
- Modify: `sdd-openspec/build.gradle.kts`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `ChangeId`, `SddFailure`, `ContextResource` hash metadata.
- Produces: `ChangeSource.load(root, changeId): SddResult<ChangeBundle>` implemented by `FileOpenSpecChangeSource`.

- [ ] **Step 1: Write the missing-change RED test**

Create a temporary root without `openspec/changes/missing` and assert the literal failure:

```kotlin
assertEquals(
    SddResult.Failure(SddFailure(FailureCode.CHANGE_NOT_FOUND, "OpenSpec change 'missing' was not found")),
    source.load(root, ChangeId("missing")),
)
```

Run `./gradlew :sdd-openspec:test --tests '*missing OpenSpec change*'` and record the missing implementation failure.

- [ ] **Step 2: Implement safe change resolution**

Resolve only `root/openspec/changes/<change-id>`, normalize it, reject separators inside `ChangeId`, resolve symlinks for existing paths, and require the result to remain below `openspec/changes`. Return `CHANGE_NOT_FOUND` for an absent directory.

- [ ] **Step 3: Verify missing-change GREEN**

Run the focused test. Expected: pass.

- [ ] **Step 4: Write the bundle-content RED test**

Create literal `proposal.md`, `design.md`, `tasks.md`, and `specs/payment/spec.md` files. Assert returned relative paths are sorted and each SHA-256 hash matches a hand-calculated fixture literal produced once with `sha256sum`/`shasum -a 256`, not the production hasher.

- [ ] **Step 5: Implement deterministic bundle loading**

Read regular files under the single change directory, exclude hidden runtime files, normalize line bytes without rewriting content, compute lowercase SHA-256, and return paths sorted by their `/`-separated relative form.

- [ ] **Step 6: Verify and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-openspec:test
git add sdd-openspec docs/development/red-green-log.md
git commit -m "feat(openspec): load change artifacts safely"
```

---

### Task 4: Capture Git Revision Evidence

**Files:**
- Create: `sdd-vcs-git/src/main/kotlin/dev/sdd/harness/vcs/GitRevisionSource.kt`
- Create: `sdd-vcs-git/src/test/kotlin/dev/sdd/harness/vcs/ProcessGitRevisionSourceTest.kt`
- Modify: `sdd-vcs-git/build.gradle.kts`
- Modify: `sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixtureProject.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `SddResult`, filesystem root.
- Produces: `RevisionSource.capture(root): SddResult<RepositoryRevision>` with commit ID and sorted changed paths.

- [ ] **Step 1: Add a real-repository fixture**

`FixtureProject.gitRepository()` creates a temporary directory, runs `git init`, configures repository-local test identity, commits one literal file, and exposes a helper that executes argument lists without a shell. This is test-only code.

- [ ] **Step 2: Write and run the RED test**

Modify one tracked file and add one untracked file. Assert the captured commit is the exact `git rev-parse HEAD` fixture value and changed paths equal `listOf("new.txt", "tracked.txt")`.

Run `./gradlew :sdd-vcs-git:test --tests '*captures commit and changed paths*'`. Record RED because `ProcessGitRevisionSource` is absent.

- [ ] **Step 3: Implement Git process execution**

Run `git -C <root> rev-parse HEAD` and `git -C <root> status --porcelain=v1 -z --untracked-files=all` with `ProcessBuilder(List<String>)`. Parse rename/copy entries correctly, use UTF-8, require zero exit status, and return `IO_FAILURE` with stderr on failure. Do not invoke a shell.

- [ ] **Step 4: Verify and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-vcs-git:test
git add sdd-vcs-git sdd-testkit docs/development/red-green-log.md
git commit -m "feat(git): capture repository revision evidence"
```

---

### Task 5: Discover Java/Spring Conventions and Reuse Evidence

**Files:**
- Create: `sdd-profile-java-spring/src/main/kotlin/dev/sdd/harness/profile/spring/JavaSpringProjectExplorer.kt`
- Create: `sdd-profile-java-spring/src/test/kotlin/dev/sdd/harness/profile/spring/JavaSpringProjectExplorerTest.kt`
- Modify: `sdd-profile-java-spring/build.gradle.kts`
- Modify: `sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixtureProject.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `ProjectExplorer`, `ChangeSummary`, a project root.
- Produces: deterministic `ProjectDiscovery` evidence without modifying the target project.

- [ ] **Step 1: Build a literal Spring fixture and write RED**

The fixture contains:

```kotlin
// build.gradle.kts fixture content
plugins {
    java
    id("org.springframework.boot") version "3.5.1"
}
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    testImplementation("org.testcontainers:junit-jupiter:1.21.3")
}
```

Add `PaymentController.java`, `PaymentService.java`, `GlobalExceptionHandler.java`, and `PaymentControllerTest.java` with representative annotations/imports. Assert Java 21, Spring Boot 3.5.1, the two dependencies, controller/service/exception/testing conventions with source paths, and `GlobalExceptionHandler` as a reuse candidate.

Run the focused explorer test and record RED because no explorer exists.

- [ ] **Step 2: Implement bounded deterministic discovery**

Read `settings.gradle(.kts)`, `build.gradle(.kts)`, `pom.xml`, and source files ending in `.java` or `.kt`. Use bounded regex/text extraction for declared plugin/dependency/version facts and annotation/import/type evidence. Each inferred convention must cite at least one relative file path. Never claim a convention when no evidence file exists.

- [ ] **Step 3: Add and satisfy the no-invention RED test**

For a plain Java fixture without Spring annotations, assert Spring version is absent and controller conventions/reuse candidates are empty. Record RED if the first implementation infers Spring from directory names or the change description; then restrict inference to build/source evidence.

- [ ] **Step 4: Verify and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-profile-java-spring:test
git add sdd-profile-java-spring sdd-testkit docs/development/red-green-log.md
git commit -m "feat(profile): discover Java Spring project evidence"
```

---

### Task 6: Export an Atomic Generic Execution Package

**Files:**
- Create: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/ExecutionManifestJson.kt`
- Create: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporter.kt`
- Create: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericExecutionExporterTest.kt`
- Modify: `sdd-agent-generic/build.gradle.kts`
- Create: `sdd-testkit/src/main/kotlin/dev/sdd/harness/testkit/FixedSources.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: complete `ExecutionPackage`, target repository root.
- Produces: `GenericExecutionExporter.export(root, package): SddResult<ExportedExecution>`.

- [ ] **Step 1: Add deterministic test sources**

```kotlin
public class FixedExecutionIdSource(private val id: ExecutionId) : ExecutionIdSource {
    override fun next(): ExecutionId = id
}

public class FixedClock(private val instant: Instant) : Clock() {
    override fun instant(): Instant = instant
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
}
```

Keep them in `sdd-testkit`; production code accepts `Clock` and `ExecutionIdSource` interfaces but contains no test-only reset hooks.

- [ ] **Step 2: Write the manifest RED test**

Export a package with execution ID `exec-0001`, revision `abc123`, two context files, fixed time `2026-08-28T10:15:30Z`, and a literal output contract. Parse the emitted JSON with `Json.parseToJsonElement` and assert field values, sorted context paths, lowercase hashes, reasons, permissions, and schema hash.

Run the focused test and record RED because `GenericExecutionExporter` is absent.

- [ ] **Step 3: Implement library-local serialization DTOs**

Annotate only `ExecutionManifestJson` and nested DTOs with `@Serializable`. Map from public contracts explicitly. Configure JSON with `prettyPrint = true`, `prettyPrintIndent = "  "`, and `encodeDefaults = true`. Core remains serialization-library-neutral.

- [ ] **Step 4: Implement atomic directory export**

Write `task.md`, `manifest.json`, `output.schema.json`, and copied context files into `.sdd/runtime/executions/.exec-0001.tmp-<random>`. Validate every context source and destination remains under its declared root, reject symlink escape, then atomically move to `exec-0001`. If atomic move is unsupported, fail with `IO_FAILURE`; do not expose a partial ready directory.

- [ ] **Step 5: Add a path-escape RED test**

Use a context resource with `../outside.txt` and another fixture with an in-root symlink targeting an outside file. Assert `IO_FAILURE`, no `exec-0001` directory, and no leftover temporary sibling.

Run RED, implement normalization/real-path checks and cleanup, then rerun GREEN.

- [ ] **Step 6: Verify and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-agent-generic:test
git add sdd-agent-generic sdd-testkit docs/development/red-green-log.md
git commit -m "feat(generic): export reproducible execution packages"
```

---

### Task 7: Validate and Register Generic Submissions

**Files:**
- Create: `sdd-agent-generic/src/main/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionService.kt`
- Create: `sdd-agent-generic/src/test/kotlin/dev/sdd/harness/agent/generic/GenericSubmissionServiceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: exported manifest directory and a submitted JSON file.
- Produces: `submit(root, expectedExecutionId, resultFile): SddResult<SubmissionReceipt>`.

- [ ] **Step 1: Write the valid-submission RED test**

Submit this literal result:

```json
{
  "executionId": "exec-0001",
  "status": "COMPLETED",
  "project": {
    "buildSystem": "GRADLE",
    "javaVersion": "21",
    "springBootVersion": "3.5.1"
  },
  "dependencies": [],
  "conventions": [],
  "analogousImplementations": [],
  "reuseCandidates": [],
  "userIntentGaps": []
}
```

Assert the service stores its exact bytes as `result.json`, writes `submission.json` with the result SHA-256, and returns an accepted receipt. Run and record RED.

- [ ] **Step 2: Implement bounded parsing and the project-explorer contract**

Reject files larger than 1,048,576 bytes before parsing. Parse with kotlinx.serialization JSON. Validate the required top-level fields, exact execution ID, supported status enum, object/array shapes shown above, and no duplicate top-level keys. This is a role-specific structural contract, not a general JSON Schema engine.

- [ ] **Step 3: Add mismatch and invalid-output RED tests**

Assert:

```kotlin
FailureCode.EXECUTION_ID_MISMATCH // submitted exec-0002 for exec-0001
FailureCode.ROLE_OUTPUT_INVALID   // conventions is an object instead of an array
FailureCode.ROLE_OUTPUT_INVALID   // file exceeds 1 MiB
```

Run RED, add the smallest validation branches, and rerun GREEN.

- [ ] **Step 4: Add idempotency RED tests**

Submit identical bytes twice and assert the same receipt. Submit different valid bytes after acceptance and assert `EXECUTION_ALREADY_COMPLETED` while the original `result.json` remains unchanged.

Implement content-hash comparison before writing. Use an atomic sibling file plus move for both persisted files.

- [ ] **Step 5: Verify and commit**

```bash
./gradlew --no-daemon --non-interactive :sdd-agent-generic:test
git add sdd-agent-generic docs/development/red-green-log.md
git commit -m "feat(generic): validate and register role submissions"
```

---

### Task 8: Compose `sdd next` and `sdd submit` in the CLI

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/NextCommand.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SubmitCommand.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt`
- Modify: `sdd-cli/build.gradle.kts`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: OpenSpec change source, Git revision source, Java/Spring explorer, workflow decider, exporter, and submission service.
- Produces: `SddCli.run(arguments, workingDirectory, stdout, stderr): Int` and executable `sdd` distribution.

- [ ] **Step 1: Write the `next` end-to-end RED test**

Use a real temporary Git/OpenSpec/Spring fixture. Invoke:

```kotlin
val exit = cli.run(listOf("next", "sample-change"), root, out, err)
```

Assert exit `0`, empty stderr, exact output lines containing `Execution exec-0001 ready`, `Role: project-explorer`, and `sdd submit exec-0001 <result.json>`. Assert the complete exported directory and manifest behavior, not internal collaborator calls.

Run `./gradlew :sdd-cli:test --tests '*next creates*'` and record RED.

- [ ] **Step 2: Implement minimal argument routing and composition**

Accept only:

```text
next <change-id>
submit <execution-id> <result-file>
```

`Main.kt` constructs concrete adapters with `Clock.systemUTC()` and a UUID-backed execution ID source formatted `exec-<uuid>`. Tests inject fixed sources. `NextCommand` loads the OpenSpec bundle, captures Git evidence, explores the project, constructs the `project-explorer` execution package and fixed output contract, then exports it. Do not add a command framework.

- [ ] **Step 3: Verify `next` GREEN**

Run the focused test and then the full CLI test class.

- [ ] **Step 4: Write and satisfy the `submit` RED test**

After `next`, invoke `submit exec-0001 result.json`. Assert exit `0`, exact receipt hash output, and stored result. Add separate tests asserting usage errors return `2`, and missing change, mismatch, or invalid output return `1` with the stable failure code on stderr.

Run RED for the missing route, implement `SubmitCommand` and stable rendering, then rerun GREEN.

- [ ] **Step 5: Verify application distribution**

```bash
./gradlew --no-daemon --non-interactive :sdd-cli:installDist
sdd-cli/build/install/sdd-cli/bin/sdd
```

Expected: the no-argument invocation prints usage to stderr and exits `2`; the distribution contains only necessary runtime dependencies.

- [ ] **Step 6: Commit the vertical slice**

```bash
git add sdd-cli docs/development/red-green-log.md
git commit -m "feat(cli): run generic project exploration workflow"
```

---

### Task 9: Verify Architecture and Document Continuation

**Files:**
- Create: `docs/development/continuation.md`
- Create: `README.md`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: the completed vertical slice and repository-owned design/plan.
- Produces: a fresh-session continuation path and final verification evidence.

- [ ] **Step 1: Write the continuation guide**

Document prerequisites, wrapper commands, module responsibilities, exact local demo commands, runtime directory layout, how to inspect the next unchecked plan item, and the rule that repository files override chat history. Include no IDE-only step.

- [ ] **Step 2: Add a concise README entry point**

Link the design, ADR, implementation plan, continuation guide, and RED/GREEN log. Show:

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
sdd-cli/build/install/sdd-cli/bin/sdd next <change-id>
sdd-cli/build/install/sdd-cli/bin/sdd submit <execution-id> <result.json>
```

- [ ] **Step 3: Check dependency and module boundaries**

Run:

```bash
./gradlew --no-daemon --non-interactive projects
./gradlew --no-daemon --non-interactive dependencies
```

Inspect output and confirm core has no project or external runtime dependency, concrete dependencies point toward API/core modules, and no forbidden framework/SDK appears.

- [ ] **Step 4: Run fresh complete verification**

```bash
./gradlew --no-daemon --non-interactive clean check
./gradlew --no-daemon --non-interactive :sdd-cli:installDist
git status --short
```

Expected: all build tasks pass, the distribution is created, and status contains only the intended documentation changes before the final commit.

- [ ] **Step 5: Audit requirements against the design**

Check all twelve first-increment acceptance criteria line by line. Record each criterion and its proving test/command in `docs/development/continuation.md`. If any criterion lacks evidence, add the missing focused RED/GREEN cycle before claiming completion.

- [ ] **Step 6: Commit documentation and verification evidence**

```bash
git add README.md docs/development
git commit -m "docs: add CLI continuation and verification guide"
```

---

## Plan Self-Review Result

- Every first-increment acceptance criterion maps to Tasks 1–9.
- All production behaviors start with an observable failing test; contract-only declarations are explicitly separated from behavior.
- Later tasks consume signatures introduced by earlier tasks without reversing module dependencies.
- Runtime parsing, path normalization, symlink containment, size bounds, atomic writes, idempotency, and stable exit codes have explicit tests.
- Deferred full workflow YAML, arbitrary JSON Schema evaluation, vendor adapters, and semantic retrieval do not leak into this increment.

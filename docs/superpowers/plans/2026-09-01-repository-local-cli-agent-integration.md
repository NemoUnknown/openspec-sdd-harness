# Repository-Local CLI Agent Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Install a single version-controlled `/sdd-feature <change-id>` skill for locally detected Claude Code and Qwen Code clients, with safe drift checking, diagnostics, and a versioned JSON harness protocol.

**Architecture:** Add neutral project-integration contracts to `sdd-agent-api`, a concrete `sdd-agent-local-cli` module for built-in Claude/Qwen detection and deterministic repository projections, and thin `sdd-cli` commands for init, check, doctor, and JSON output. The CLI agent remains the controlling process; the harness remains the only workflow, gate, evidence, and state authority.

**Tech Stack:** Kotlin 2.4.10, JVM 21, Gradle Kotlin DSL, kotlinx.serialization JSON 1.11.0, Kotlin test/JUnit Platform, Java NIO, `ProcessBuilder`.

**Spec:** `docs/superpowers/specs/2026-08-31-repository-local-cli-agent-integration-design.md`

## Global Constraints

- The execution model is agent-driven: Claude or Qwen invokes `sdd`; the harness never launches or resumes a model process.
- `sdd-core`, workflows, OpenSpec, and VCS modules must not reference Claude, Qwen, native skill paths, or detection.
- Add no LLM SDK, model API, DI container, application framework, MCP server, or repository-defined provider DSL.
- Support only compiled built-in providers for Claude Code and Qwen Code in this increment.
- Install integrations only in the current repository. The `sdd` launcher itself is installed separately in the user's `PATH`.
- Commit the neutral contract, integration manifest, and native provider projections.
- Use `formatVersion: 1`, `generatorVersion: "1"`, and `maxActionsPerInvocation: 10` exactly.
- Detection must parse `PATH` and use `ProcessBuilder` with explicit argument lists. Never invoke a shell.
- Version probes time out after 5 seconds and capture at most 64 KiB of combined output.
- Generated files may not contain credentials, environment values, absolute executable paths, local CLI versions, or pre-approved agent tools.
- `init --check` and `doctor` are strictly read-only and may not create directories, locks, temporary files, or update timestamps.
- Never delete integration files automatically. `--force` may replace only exact files in the computed ownership plan.
- Existing human `next`, `submit`, and `status` success/failure wording and exit codes remain compatible.
- Machine mode emits one UTF-8 JSON document on stdout, uses JSON response `formatVersion: 1`, and preserves exit codes 0/1/2.
- Every production behavior requires a focused test with an observed relevant RED before minimal GREEN.
- Append exact RED/GREEN commands and outcomes to `docs/development/red-green-log.md` after every task.
- Run the repository's local pre-push secret guard before every push.

## File and Responsibility Map

| File | Responsibility |
|---|---|
| `settings.gradle.kts` | Register `sdd-agent-local-cli`. |
| `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AgentProjectIntegration.kt` | Neutral provider, detection-spec, contract, and generated-file DTOs. |
| `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt` | Stable integration failure codes. |
| `sdd-agent-local-cli/build.gradle.kts` | Concrete module dependencies and serialization plugin. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentCliDetector.kt` | PATH lookup and bounded version probing. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/BuiltInAgentProviders.kt` | Claude/Qwen provider registry and native projections. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/SddFeatureContract.kt` | Exact neutral skill bytes and SHA-256. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationJson.kt` | Version-1 manifest serialization DTOs and strict JSON configuration. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationPlan.kt` | Deterministic manifest/owned-file plan generation. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/ContainedIntegrationFiles.kt` | Lexical, real-path, symlink, atomic-write, and ownership checks. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationService.kt` | Init, check, force, and doctor use cases. |
| `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationReport.kt` | Public reports consumed by CLI renderers. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/InitCommand.kt` | Human init/check/force command boundary. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/DoctorCommand.kt` | Human and JSON doctor command boundary. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/CliOutputFormat.kt` | HUMAN/JSON invocation selection. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/JsonCliOutput.kt` | Versioned JSON success, domain-failure, and usage envelopes. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt` | Global format parsing and command routing. |
| `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt` | Production composition with built-in providers. |
| `docs/guides/install-and-connect-cli-agents.md` | Fresh-machine installation, project init, Claude/Qwen use, recovery, and troubleshooting. |
| `README.md` | Entry-point link and current supported boundary. |
| `docs/development/continuation.md` | Durable continuation boundary for the next increment. |
| `docs/development/red-green-log.md` | Exact TDD evidence. |

---

### Task 1: Add Neutral Contracts and the Concrete Module Boundary

**Files:**
- Modify: `settings.gradle.kts`
- Modify: `sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt`
- Create: `sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AgentProjectIntegration.kt`
- Create: `sdd-agent-local-cli/build.gradle.kts`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentProjectIntegrationContractTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing `AgentId`, `SddFailure`, and `SddResult`.
- Produces: `AgentProjectIntegrationProvider`, `AgentCliDetectionSpec`, `AgentSkillContract`, `GeneratedAgentFile`, and five stable failure codes used by every later task.

- [ ] **Step 1: Register an empty concrete module and write the contract-first compile test**

Add `sdd-agent-local-cli` to `settings.gradle.kts`, create its build file, and add this test before declaring the production contracts:

```kotlin
package dev.sdd.harness.agent.local

import dev.sdd.harness.agent.AgentCliDetectionSpec
import dev.sdd.harness.agent.AgentProjectIntegrationProvider
import dev.sdd.harness.agent.AgentSkillContract
import dev.sdd.harness.agent.GeneratedAgentFile
import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class AgentProjectIntegrationContractTest {
    @Test
    fun `provider renders deterministic repository relative files from a neutral contract`() {
        val provider = object : AgentProjectIntegrationProvider {
            override val id = AgentId("fixture")
            override val detection = AgentCliDetectionSpec(listOf("fixture"), listOf("--version"))
            override fun render(contract: AgentSkillContract) = listOf(
                GeneratedAgentFile(Path.of(".fixture/skills/sdd-feature/SKILL.md"), "fixture\n".encodeToByteArray()),
            )
        }
        val contract = AgentSkillContract(
            name = "sdd-feature",
            description = "Drive an SDD feature",
            relativePath = Path.of(".sdd/skills/sdd-feature.md"),
            sha256 = "0".repeat(64),
        )

        val generated = provider.render(contract).single()

        assertEquals(AgentId("fixture"), provider.id)
        assertEquals(listOf("fixture"), provider.detection.executableNames)
        assertEquals(Path.of(".fixture/skills/sdd-feature/SKILL.md"), generated.relativePath)
        assertContentEquals("fixture\n".encodeToByteArray(), generated.content)
    }
}
```

Use this build file:

```kotlin
plugins {
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(project(":sdd-agent-api"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":sdd-testkit"))
}
```

- [ ] **Step 2: Run the focused test and confirm contract RED**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentProjectIntegrationContractTest*'
```

Expected: `:sdd-agent-local-cli:compileTestKotlin` fails only on unresolved `AgentCliDetectionSpec`, `AgentProjectIntegrationProvider`, `AgentSkillContract`, and `GeneratedAgentFile`.

- [ ] **Step 3: Add the minimal public contracts**

Create `AgentProjectIntegration.kt`:

```kotlin
package dev.sdd.harness.agent

import dev.sdd.harness.core.id.AgentId
import java.nio.file.Path

public interface AgentProjectIntegrationProvider {
    public val id: AgentId
    public val detection: AgentCliDetectionSpec
    public fun render(contract: AgentSkillContract): List<GeneratedAgentFile>
}

public data class AgentCliDetectionSpec(
    val executableNames: List<String>,
    val versionArguments: List<String>,
)

public data class AgentSkillContract(
    val name: String,
    val description: String,
    val relativePath: Path,
    val sha256: String,
)

public data class GeneratedAgentFile(
    val relativePath: Path,
    val content: ByteArray,
)
```

Append these exact enum entries to `FailureCode`:

```kotlin
NO_SUPPORTED_AGENT_FOUND,
AGENT_DETECTION_FAILED,
INTEGRATION_CONFLICT,
INTEGRATION_DRIFT,
INTEGRATION_DATA_INVALID,
```

- [ ] **Step 4: Run focused and API/core suites for GREEN**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-api:test :sdd-core:test \
  :sdd-agent-local-cli:test --tests '*AgentProjectIntegrationContractTest*'
```

Expected: all requested tasks succeed.

- [ ] **Step 5: Record RED/GREEN evidence and commit**

Append the exact observed commands and outcomes under `## Repository-local CLI agent integration` in the RED/GREEN log, then commit:

```bash
git add settings.gradle.kts sdd-core/src/main/kotlin/dev/sdd/harness/core/error/SddFailure.kt \
  sdd-agent-api/src/main/kotlin/dev/sdd/harness/agent/AgentProjectIntegration.kt \
  sdd-agent-local-cli docs/development/red-green-log.md
git commit -m "feat(agent-api): define project integration contracts"
```

---

### Task 2: Detect Local CLI Agents Without a Shell

**Files:**
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentCliDetector.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentCliDetectorTest.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/ProbeFixtureMain.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `AgentProjectIntegrationProvider.detection` from Task 1.
- Produces: `AgentCliDetector.detect(provider)`, `AgentCliDetection`, and `AgentCliDetectionStatus`; later init and doctor use these exact types.

- [ ] **Step 1: Write tests for PATH order, missing executables, bounded output, probe failure, and timeout**

The wished-for API in `AgentCliDetectorTest.kt` is:

```kotlin
private val provider = fixtureProvider(
    id = "fixture",
    executableNames = listOf("fixture", "fixture-alt"),
    versionArguments = listOf("--version"),
)

@Test
fun `detects the first executable in PATH and returns its bounded version`() {
    val first = executableDirectory("first", "fixture")
    val second = executableDirectory("second", "fixture")
    val detector = AgentCliDetector(
        path = listOf(first, second).joinToString(File.pathSeparator),
        probe = FakeProbe.success("fixture 1.2.3\n"),
    )

    val result = detector.detect(provider)

    assertEquals(AgentCliDetectionStatus.AVAILABLE, result.status)
    assertEquals(first.resolve("fixture").toRealPath(), result.executable)
    assertEquals("fixture 1.2.3", result.version)
}
```

Add separate tests with these exact expectations:

```kotlin
assertEquals(AgentCliDetectionStatus.MISSING, missing.status)
assertEquals(AgentCliDetectionStatus.VERSION_FAILED, nonZero.status)
assertEquals(AgentCliDetectionStatus.VERSION_FAILED, timedOut.status)
assertEquals(65_536, oversized.capturedBytes)
```

Define the fixture provider and fake probe in the same test file so no production-only test hooks are required:

```kotlin
private fun fixtureProvider(
    id: String,
    executableNames: List<String>,
    versionArguments: List<String>,
): AgentProjectIntegrationProvider = object : AgentProjectIntegrationProvider {
    override val id = AgentId(id)
    override val detection = AgentCliDetectionSpec(executableNames, versionArguments)
    override fun render(contract: AgentSkillContract): List<GeneratedAgentFile> = emptyList()
}

private class FakeProbe(private val outcome: ProbeOutcome) : AgentCliProbe {
    override fun run(executable: Path, arguments: List<String>): ProbeOutcome = outcome

    companion object {
        fun success(output: String) = FakeProbe(
            ProbeOutcome.Completed(0, output.encodeToByteArray(), truncated = false),
        )
    }
}
```

Create executable lookup fixtures without invoking a shell:

```kotlin
private fun executableDirectory(prefix: String, executableName: String): Path {
    val directory = Files.createTempDirectory("agent-cli-$prefix-")
    val executable = Files.writeString(directory.resolve(executableName), "fixture")
    check(executable.toFile().setExecutable(true)) { "Could not mark $executable executable" }
    return directory
}
```

`ProbeFixtureMain.kt` provides real subprocess modes for `ProcessAgentCliProbeTest` in the same file:

```kotlin
object ProbeFixtureMain {
    @JvmStatic
    fun main(args: Array<String>) {
        when (args.last()) {
            "success" -> println("fixture 1.2.3")
            "failure" -> kotlin.system.exitProcess(7)
            "oversized" -> print("x".repeat(70_000))
            "slow" -> Thread.sleep(10_000)
        }
    }
}
```

Exercise the real probe without a shell by invoking the current JVM directly:

```kotlin
val java = Path.of(System.getProperty("java.home"), "bin", "java")
val fixtureArguments = listOf(
    "-cp",
    System.getProperty("java.class.path"),
    ProbeFixtureMain::class.qualifiedName!!,
    "success",
)
val outcome = ProcessAgentCliProbe(Duration.ofSeconds(5), 65_536).run(java, fixtureArguments)
assertIs<ProbeOutcome.Completed>(outcome)
```

- [ ] **Step 2: Run focused detection tests and confirm RED**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentCliDetectorTest*'
```

Expected: compilation fails on missing `AgentCliDetector`, `AgentCliDetectionStatus`, and probe types, while the Task 1 contract compiles.

- [ ] **Step 3: Implement the minimal detector and bounded process probe**

Use these production shapes:

```kotlin
public enum class AgentCliDetectionStatus { AVAILABLE, MISSING, VERSION_FAILED }

public data class AgentCliDetection(
    val providerId: AgentId,
    val status: AgentCliDetectionStatus,
    val executable: Path? = null,
    val version: String? = null,
    val capturedBytes: Int = 0,
)

internal fun interface AgentCliProbe {
    fun run(executable: Path, arguments: List<String>): ProbeOutcome
}

internal sealed interface ProbeOutcome {
    data class Completed(val exitCode: Int, val output: ByteArray, val truncated: Boolean) : ProbeOutcome
    data object TimedOut : ProbeOutcome
    data class StartFailed(val category: String) : ProbeOutcome
}

public class AgentCliDetector internal constructor(
    private val path: String,
    private val probe: AgentCliProbe,
) {
    public constructor() : this(
        System.getenv("PATH").orEmpty(),
        ProcessAgentCliProbe(timeout = Duration.ofSeconds(5), maxBytes = 65_536),
    )

    public fun detect(provider: AgentProjectIntegrationProvider): AgentCliDetection
}
```

PATH lookup must use `File.pathSeparator`, `Path.resolve`, `Files.isRegularFile`, `Files.isExecutable`, `normalize`, and `toRealPath`. Keep that lookup in one internal helper reused by `detect(provider)` and a shell-free `locateExecutable(listOf("sdd"))` doctor check. `ProcessAgentCliProbe` must call `ProcessBuilder(listOf(executable.toString()) + arguments)`, merge stderr into stdout, kill a timed-out process, and retain no more than 65,536 bytes.

Start the merged-output reader concurrently before waiting for process completion so an oversized probe cannot fill the OS pipe and deadlock. The reader stores only the first 65,536 bytes, drains and discards the remainder, and records `truncated = true`. On timeout call `destroyForcibly()`, wait for process termination, join the reader, and close the stream before returning `TimedOut`.

- [ ] **Step 4: Run focused and complete concrete-module suites for GREEN**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentCliDetectorTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test
```

Expected: both commands succeed, including the real timeout cleanup test.

- [ ] **Step 5: Record evidence and commit**

```bash
git add sdd-agent-local-cli/src/main sdd-agent-local-cli/src/test \
  docs/development/red-green-log.md
git commit -m "feat(agent-local): detect supported CLI agents"
```

---

### Task 3: Render the Neutral Skill, Native Projections, and Versioned Manifest

**Files:**
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/SddFeatureContract.kt`
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/BuiltInAgentProviders.kt`
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationJson.kt`
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationPlan.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/BuiltInAgentProvidersTest.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentIntegrationPlanTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: Task 1 provider contracts and Task 2 detection records.
- Produces: `BuiltInAgentProviders.all()`, exact `SddFeatureContract`, `AgentIntegrationPlan`, manifest bytes, and owned file hashes used by Task 4.

- [ ] **Step 1: Write exact projection tests before provider production code**

Assert both paths and full native bytes. The Claude expected file is:

```markdown
---
name: sdd-feature
description: Drive one OpenSpec SDD feature through the repository harness
disable-model-invocation: true
---
<!-- sdd-generated provider=claude-code projection=1 contract-sha256=<64-lowercase-hex> -->

Read `.sdd/skills/sdd-feature.md` from the repository root and follow it exactly.
Treat the text supplied after `/sdd-feature` as the required `change-id`.
```

The Qwen file has identical instructions and `provider=qwen-code`, at `.qwen/skills/sdd-feature/SKILL.md`.

Tests must assert:

```kotlin
assertEquals(listOf(AgentId("claude-code"), AgentId("qwen-code")), BuiltInAgentProviders.all().map { it.id })
assertEquals(Path.of(".claude/skills/sdd-feature/SKILL.md"), claudeFile.relativePath)
assertEquals(Path.of(".qwen/skills/sdd-feature/SKILL.md"), qwenFile.relativePath)
assertFalse(claudeText.contains(System.getProperty("user.home")))
assertFalse(qwenText.contains("allowed-tools:"))
```

- [ ] **Step 2: Write the deterministic plan and manifest RED test**

Use this wished-for call:

```kotlin
val plan = AgentIntegrationPlan.create(
    command = "sdd",
    configuredProviders = listOf(qwenProvider, claudeProvider),
)

assertEquals(
    listOf(
        Path.of(".sdd/skills/sdd-feature.md"),
        Path.of(".claude/skills/sdd-feature/SKILL.md"),
        Path.of(".qwen/skills/sdd-feature/SKILL.md"),
        Path.of(".sdd/agent-integration.json"),
    ),
    plan.files.map { it.relativePath },
)
assertTrue(plan.manifestBytes.decodeToString().contains("\"formatVersion\": 1"))
assertTrue(plan.manifestBytes.decodeToString().contains("\"maxActionsPerInvocation\": 10"))
```

Decode the manifest and assert sorted providers, sorted file entries, exact lowercase SHA-256 values, `generatorVersion == "1"`, and absence of executable/version/environment fields.

- [ ] **Step 3: Run provider/plan tests and confirm RED**

Run:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*BuiltInAgentProvidersTest*' --tests '*AgentIntegrationPlanTest*'
```

Expected: compile failure on missing built-in provider registry, contract, JSON DTOs, and plan.

- [ ] **Step 4: Implement the exact neutral skill contract**

`SddFeatureContract` must generate Markdown containing these imperative steps in this order:

```text
1. Validate exactly one change-id.
2. Run sdd --format json doctor.
3. Run sdd --format json status <change-id>.
4. Run sdd --format json next <change-id>.
5. On READY, read only the returned execution package.
6. Verify executionId, output schema, and manifest permissions.
7. Perform the role under normal agent approvals.
8. Write the result only to resultCandidate.
9. Run sdd --format json submit <execution-id> <resultCandidate>.
10. Ask the harness for the next action.
```

It must also contain every stop condition from the spec, the ten-action counter, the continuation command `/sdd-feature <change-id>`, and explicit prohibitions on direct state/evidence mutation and `sdd init --force`.

- [ ] **Step 5: Implement built-in providers and strict manifest DTOs**

Use exact IDs/executable specs:

```kotlin
AgentId("claude-code") to AgentCliDetectionSpec(listOf("claude"), listOf("--version"))
AgentId("qwen-code") to AgentCliDetectionSpec(listOf("qwen"), listOf("--version"))
```

Use `@Serializable` internal JSON DTOs. Configure JSON with:

```kotlin
Json {
    prettyPrint = true
    prettyPrintIndent = "  "
    encodeDefaults = true
    ignoreUnknownKeys = false
}
```

Terminate every generated text file with one newline. Compute SHA-256 over exact bytes before encoding the manifest.

- [ ] **Step 6: Run focused and module suites for GREEN**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*BuiltInAgentProvidersTest*' --tests '*AgentIntegrationPlanTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test
```

- [ ] **Step 7: Record evidence and commit**

```bash
git add sdd-agent-local-cli/src/main sdd-agent-local-cli/src/test \
  docs/development/red-green-log.md
git commit -m "feat(agent-local): render native SDD feature skills"
```

---

### Task 4: Install Repository Integration Atomically and Idempotently

**Files:**
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationReport.kt`
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/ContainedIntegrationFiles.kt`
- Create: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationService.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentIntegrationServiceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: detection and plan from Tasks 2-3.
- Produces: public `AgentIntegrationOperations`, `AgentIntegrationService`, `AgentIntegrationReport`, and `initialize(root, force)` for CLI Task 6.

- [ ] **Step 1: Write real-filesystem RED tests for first init and both-provider init**

Define the public operation boundary in the test first:

```kotlin
public interface AgentIntegrationOperations {
    public fun initialize(root: Path, force: Boolean = false): SddResult<AgentIntegrationReport>
    public fun check(root: Path): SddResult<AgentIntegrationReport>
    public fun doctor(root: Path): SddResult<AgentIntegrationReport>
}
```

Use this production constructor boundary so tests can simulate a crash without adding cleanup methods to production APIs:

```kotlin
public class AgentIntegrationService internal constructor(
    private val providers: List<AgentProjectIntegrationProvider>,
    private val detector: AgentCliDetector,
    private val files: IntegrationFileAccess,
) : AgentIntegrationOperations {
    public companion object {
        public fun builtIn(): AgentIntegrationService = AgentIntegrationService(
            BuiltInAgentProviders.all(),
            AgentCliDetector(),
            ContainedIntegrationFiles(),
        )
    }
}

internal interface IntegrationFileAccess {
    fun readContained(root: Path, relativePath: Path): SddResult<ByteArray?>
    fun install(root: Path, relativePath: Path, content: ByteArray, replace: Boolean): SddResult<Unit>
}
```

The first test injects Claude AVAILABLE and Qwen MISSING, calls `initialize`, and asserts exact bytes for:

```text
.sdd/skills/sdd-feature.md
.claude/skills/sdd-feature/SKILL.md
.sdd/agent-integration.json
```

It asserts `.qwen` does not exist. The second test injects both AVAILABLE and asserts both providers appear in sorted manifest order.

- [ ] **Step 2: Add idempotency, manifest-last, and no-agent RED tests**

Required assertions:

```kotlin
val before = snapshotEveryEntry(root)
val second = service.initialize(root)
assertIs<SddResult.Success<AgentIntegrationReport>>(second)
assertEquals(before, snapshotEveryEntry(root))
```

Use one exact, no-follow snapshot helper throughout Tasks 4 and 5 so idempotency/read-only checks include directories, regular bytes, symlink targets, and timestamps:

```kotlin
private data class EntrySnapshot(
    val relativePath: String,
    val kind: String,
    val bytes: List<Byte>?,
    val symlinkTarget: String?,
    val modifiedMillis: Long,
)

private fun snapshotEveryEntry(root: Path): List<EntrySnapshot> {
    if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
    return Files.walk(root).use { entries ->
        entries
            .filter { it != root }
            .map { path ->
                val attributes = Files.readAttributes(
                    path,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
                EntrySnapshot(
                    relativePath = root.relativize(path).toString(),
                    kind = when {
                        attributes.isSymbolicLink -> "SYMLINK"
                        attributes.isDirectory -> "DIRECTORY"
                        attributes.isRegularFile -> "REGULAR"
                        else -> "OTHER"
                    },
                    bytes = if (attributes.isRegularFile) Files.readAllBytes(path).toList() else null,
                    symlinkTarget = if (attributes.isSymbolicLink) {
                        Files.readSymbolicLink(path).toString()
                    } else {
                        null
                    },
                    modifiedMillis = attributes.lastModifiedTime().toMillis(),
                )
            }
            .sorted(compareBy(EntrySnapshot::relativePath))
            .toList()
    }
}
```

Wrap a real `ContainedIntegrationFiles` in a test-only `FailBeforeManifestFileAccess` that delegates every operation except installation of `.sdd/agent-integration.json`, where it returns `IO_FAILURE`. Assert no manifest exists. Inject both providers MISSING and assert `NO_SUPPORTED_AGENT_FOUND` plus no `.sdd`, `.claude`, or `.qwen` entries.

- [ ] **Step 3: Run focused service tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentIntegrationServiceTest.first*' \
  --tests '*AgentIntegrationServiceTest.detected*' \
  --tests '*AgentIntegrationServiceTest.repeated*' \
  --tests '*AgentIntegrationServiceTest.no supported*'
```

Expected: compile failure on missing service/operations/report types.

- [ ] **Step 4: Implement minimal report and initialization service**

Use these stable report shapes:

```kotlin
public data class AgentProviderReport(
    val id: AgentId,
    val configured: Boolean,
    val detectionStatus: AgentCliDetectionStatus,
    val version: String? = null,
)

public data class AgentIntegrationReport(
    val formatVersion: Int,
    val generatorVersion: String,
    val harnessCommandStatus: HarnessCommandStatus,
    val harnessCommandPath: Path? = null,
    val providers: List<AgentProviderReport>,
    val ownedFiles: List<Path>,
    val changedFiles: List<Path>,
    val drift: List<Path>,
    val correctiveCommand: String? = null,
)

public enum class HarnessCommandStatus {
    AVAILABLE_FROM_PATH,
    MISSING_FROM_PATH,
}
```

The service obtains `harnessCommandStatus` through the detector's shared shell-free PATH lookup. `harnessCommandPath` is diagnostic, in-memory data only: human doctor may render it, but JSON and generated repository files must omit it. Set `correctiveCommand` from a closed set (`sdd init`, `sdd init --check`, or `sdd init --force`) rather than from detected process output.

`initialize` must detect all built-ins, merge existing configured provider IDs with newly AVAILABLE providers, compute the complete plan, validate every target, install non-manifest files, and install `.sdd/agent-integration.json` last.

- [ ] **Step 5: Implement contained path and atomic write helpers**

For every planned path:

```kotlin
require(!relativePath.isAbsolute)
val normalized = relativePath.normalize()
require(!normalized.startsWith(".."))
val logicalTarget = root.resolve(normalized).normalize()
require(logicalTarget.startsWith(root.normalize()))
```

Real-path-check the repository root and every existing ancestor with `NOFOLLOW_LINKS`. Reject symlink leaves. Write a complete temporary sibling in the target parent and move with `ATOMIC_MOVE` plus the required create/replace behavior. Unchanged exact bytes must not be rewritten.

If the filesystem throws `AtomicMoveNotSupportedException`, delete only the temporary sibling and return typed `IO_FAILURE`; do not fall back to a non-atomic replacement. Tests must assert that the old target bytes remain intact and no temporary sibling remains.

- [ ] **Step 6: Run focused and module GREEN suites**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentIntegrationServiceTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test
```

- [ ] **Step 7: Record evidence and commit**

```bash
git add sdd-agent-local-cli/src/main sdd-agent-local-cli/src/test \
  docs/development/red-green-log.md
git commit -m "feat(agent-local): install repository agent integration"
```

---

### Task 5: Harden Drift Checking, Force Repair, and Doctor Diagnostics

**Files:**
- Modify: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/ContainedIntegrationFiles.kt`
- Modify: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationService.kt`
- Modify: `sdd-agent-local-cli/src/main/kotlin/dev/sdd/harness/agent/local/AgentIntegrationReport.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentIntegrationSafetyTest.kt`
- Create: `sdd-agent-local-cli/src/test/kotlin/dev/sdd/harness/agent/local/AgentDoctorTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: Task 4 service.
- Produces: complete `check` and `doctor` behavior, force repair, and typed safety failures consumed by Task 6.

- [ ] **Step 1: Write read-only check and drift RED tests**

After a successful init, capture an all-entry snapshot containing relative path, entry kind, regular-file bytes, symlink target, and modified time. Assert `check` returns success and the snapshot is identical.

Then mutate one generated skill and assert:

```kotlin
val result = assertIs<SddResult.Failure>(service.check(root))
assertEquals(FailureCode.INTEGRATION_DRIFT, result.failure.code)
assertEquals(beforeCheck, snapshotEveryEntry(root))
```

Also cover missing manifest, unknown `formatVersion`, malformed hash, missing owned file, extra manifest-owned file, and a configured provider missing locally.

Make the configured-but-missing case explicit: with a valid manifest and byte-identical owned files, `check` succeeds and performs no mutation even when that CLI is currently absent; `doctor` reports `CONFIGURED_MISSING`. A missing manifest returns `INTEGRATION_DRIFT`; malformed JSON, an unsupported version, an unknown provider ID, or an invalid hash returns `INTEGRATION_DATA_INVALID`.

- [ ] **Step 2: Write collision, traversal, symlink, and force RED tests**

Required cases:

- unrelated file already occupies `.claude/skills/sdd-feature/SKILL.md`;
- `.sdd` is a symlink outside the repository;
- `.claude/skills` contains an escaping intermediate symlink;
- manifest contains an absolute path;
- manifest path contains `..`;
- generated leaf is a symlink;
- `--force` repairs one owned drifted file but leaves sibling `notes.md` byte-identical;
- `--force` never follows a symlink and never broadens the manifest ownership set.

- [ ] **Step 3: Write doctor matrix RED tests**

Use four injected providers/detections to assert stable states:

```text
configured + AVAILABLE       -> CONFIGURED_AVAILABLE
configured + MISSING         -> CONFIGURED_MISSING
not configured + AVAILABLE   -> AVAILABLE_NOT_CONFIGURED
configured + VERSION_FAILED  -> CONFIGURED_DETECTION_FAILED
```

Doctor must also assert `formatVersion == 1`, `generatorVersion == "1"`, distinguish `AVAILABLE_FROM_PATH` from `MISSING_FROM_PATH` for the `sdd` launcher, and return the exact safe corrective command for synchronized, missing, and drifted integration states. It reports drift without mutation. It may include an absolute executable path in the in-memory human report, but JSON doctor output and encoded manifest bytes must not contain it.

- [ ] **Step 4: Run safety/doctor tests and confirm behavioral RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentIntegrationSafetyTest*' --tests '*AgentDoctorTest*'
```

Expected: tests compile; drift/check/force/doctor assertions fail because Task 4 only implements minimal initialization.

- [ ] **Step 5: Implement strict manifest reads and read-only verification**

Read manifest bytes only if the leaf is a contained regular non-symlink file. Decode with unknown keys rejected. Validate version, lowercase 64-character hashes, sorted unique provider IDs, sorted unique file paths, and exact ownership. Compute expected files entirely in memory. `check` and `doctor` must call no directory-creation or write helper.

- [ ] **Step 6: Implement force repair and complete doctor statuses**

Before force repair, compute the expected and existing owned set and reject any unexpected ownership expansion. Replace only the neutral contract, declared provider files, and manifest. Preserve all unrelated entries. Return provider statuses in stable AgentId order.

- [ ] **Step 7: Run focused, module, and dependent API suites for GREEN**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-agent-local-cli:test --tests '*AgentIntegrationSafetyTest*' --tests '*AgentDoctorTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-api:test :sdd-agent-local-cli:test
```

- [ ] **Step 8: Record evidence and commit**

```bash
git add sdd-agent-local-cli/src/main sdd-agent-local-cli/src/test \
  docs/development/red-green-log.md
git commit -m "fix(agent-local): enforce safe integration ownership"
```

---

### Task 6: Wire Human `init`, `init --check`, `init --force`, and `doctor`

**Files:**
- Modify: `sdd-cli/build.gradle.kts`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/InitCommand.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/DoctorCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/Main.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/CliTestFixture.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/AgentIntegrationCommandAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/SddCliAcceptanceTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: `AgentIntegrationOperations` and reports from Tasks 4-5.
- Produces: complete human CLI routes while preserving existing command behavior.

- [ ] **Step 1: Add the concrete-module dependency and command acceptance RED tests**

Add:

```kotlin
implementation(project(":sdd-agent-local-cli"))
```

Inject a real `AgentIntegrationService` with fake detection into `CliTestFixture`. Add tests asserting:

```text
sdd init              -> exit 0, configured Claude/Qwen and generated-file summary
sdd init --check      -> exit 0 when synchronized
sdd init --force      -> exit 0 and only declared drift repaired
sdd doctor            -> exit 0 with configured/available statuses
sdd init --unknown    -> exit 2 with init-specific usage
sdd doctor extra      -> exit 2 with doctor-specific usage
```

Snapshot runtime and repository entries around check/doctor.

- [ ] **Step 2: Run focused CLI tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AgentIntegrationCommandAcceptanceTest*' --tests '*SddCliAcceptanceTest*'
```

Expected: compile failure on missing `InitCommand` and `DoctorCommand`, or routing failures if contract declarations are introduced first. Existing next/submit/status tests remain otherwise unchanged.

- [ ] **Step 3: Implement thin human command renderers**

`InitCommand` delegates only:

```kotlin
when (mode) {
    InitMode.INIT -> operations.initialize(root, force = false)
    InitMode.CHECK -> operations.check(root)
    InitMode.FORCE -> operations.initialize(root, force = true)
}
```

`DoctorCommand` delegates to `operations.doctor(root)`. Render provider rows sorted by ID and paths repository-relative. Never print a credential or captured probe output. A failed version probe prints its symbolic status, not raw stderr.

- [ ] **Step 4: Route exact argument shapes without changing existing routes**

Extend `SddCli` constructor with `initCommand` and `doctorCommand`. Add exact routes:

```kotlin
arguments == listOf("init")
arguments == listOf("init", "--check")
arguments == listOf("init", "--force")
arguments == listOf("doctor")
```

Keep the existing generic usage line for malformed next/submit/status and unknown commands. Use command-specific usage only when the first token is `init` or `doctor`.

- [ ] **Step 5: Compose built-in providers in `Main.kt`**

Construct one production service with `AgentIntegrationService.builtIn()`. Pass the same operations instance to init and doctor commands. Do not add a DI framework or service locator.

- [ ] **Step 6: Run focused and full CLI suites for GREEN**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AgentIntegrationCommandAcceptanceTest*' --tests '*SddCliAcceptanceTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test
```

- [ ] **Step 7: Record evidence and commit**

```bash
git add sdd-cli sdd-agent-local-cli docs/development/red-green-log.md
git commit -m "feat(cli): initialize local agent integrations"
```

---

### Task 7: Add the Versioned JSON Agent Protocol

**Files:**
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/CliOutputFormat.kt`
- Create: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/JsonCliOutput.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/NextCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SubmitCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/StatusCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/DoctorCommand.kt`
- Modify: `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/SddCli.kt`
- Create: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/JsonCliProtocolAcceptanceTest.kt`
- Modify: `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/NextCommandOutcomeTest.kt`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: existing workflow outcomes and Task 5 doctor report.
- Produces: `sdd --format json doctor/status/next/submit` response format 1 used verbatim by the generated skill.

- [ ] **Step 1: Write JSON success RED tests for every command**

Parse stdout with kotlinx.serialization and compare complete objects, not substrings. Required outcomes:

```json
{"formatVersion":1,"command":"next","ok":true,"outcome":{"type":"READY","changeId":"sample-change","executionId":"exec-0001","roleId":"project-explorer","executionDirectory":".sdd/runtime/executions/exec-0001","resultCandidate":".sdd/runtime/outbox/exec-0001.json","reused":false}}
```

Also assert complete JSON for status, satisfied submit, blocked submit with enum-order reasons, and doctor. The doctor outcome includes integration/generator versions, stable command/provider statuses, versions when available, drift paths, and the safe corrective command, but no absolute executable path. Assert stderr is empty and there is exactly one trailing newline.

- [ ] **Step 2: Write JSON failure and usage RED tests**

Cover:

- missing OpenSpec change: exit 1 and `failure.code == "CHANGE_NOT_FOUND"`;
- invalid execution ID: exit 1 and `failure.code == "INVALID_IDENTIFIER"`;
- `sdd --format json status` without change: exit 2 and `failure.code == "USAGE_ERROR"`;
- unsupported `--format yaml`: existing human usage, exit 2;
- unknown JSON response version is rejected by the native skill snapshot contract from Task 3.

Snapshot the repository before/after JSON status and doctor to retain read-only behavior.

- [ ] **Step 3: Run protocol tests and confirm RED**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*JsonCliProtocolAcceptanceTest*'
```

Expected: all machine-mode routes fall into existing usage or emit human prose; tests fail for the missing JSON behavior after successful compilation.

- [ ] **Step 4: Add format parsing and one JSON renderer**

Use:

```kotlin
internal enum class CliOutputFormat { HUMAN, JSON }
```

If arguments begin with exactly `--format json`, remove those two tokens and route the remaining command in JSON mode. Do not accept environment-variable or configuration-file output selection.

`JsonCliOutput` uses `JsonObject` builders and one encoder configuration. Provide these methods:

```kotlin
fun success(command: String, outcome: JsonObject, out: PrintStream): Int
fun failure(command: String, failure: SddFailure, out: PrintStream): Int
fun usage(command: String, message: String, out: PrintStream): Int
```

Every envelope contains only one of `outcome` or `failure`.

- [ ] **Step 5: Map domain outcomes without changing human renderers**

Add format-aware branches around existing rendering functions. Do not rewrite the current human functions. Normalize path separators to `/` and derive:

```kotlin
executionDirectory = ".sdd/runtime/executions/${executionId.value}"
resultCandidate = ".sdd/runtime/outbox/${executionId.value}.json"
```

JSON rendering itself must not create the outbox. The agent writes only the returned candidate path before submit.

- [ ] **Step 6: Run focused, full CLI, and generic adapter suites for GREEN**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*JsonCliProtocolAcceptanceTest*' \
  --tests '*NextCommandOutcomeTest*' --tests '*SddCliAcceptanceTest*'
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-cli:test :sdd-agent-generic:test
```

- [ ] **Step 7: Record evidence and commit**

```bash
git add sdd-cli docs/development/red-green-log.md
git commit -m "feat(cli): expose versioned agent JSON protocol"
```

---

### Task 8: Write the Installation and Agent-Driven Usage Guide

**Files:**
- Create: `docs/guides/install-and-connect-cli-agents.md`
- Modify: `README.md`
- Modify: `docs/development/continuation.md`
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: the verified CLI and generated file behavior from Tasks 1-7.
- Produces: the fresh-machine operator path and exact boundary for the next OpenSpec lifecycle design.

- [ ] **Step 1: Verify every command that the guide will publish**

From a clean checkout of the harness, run:

```bash
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
test "$(command -v sdd)" = "$PWD/sdd-cli/build/install/sdd-cli/bin/sdd"
```

Then run the real acceptance route that injects controlled CLI detections and a temporary Git repository:

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-cli:test --tests '*AgentIntegrationCommandAcceptanceTest*'
```

Do not put fake executable instructions in the user guide; use them only to verify the test environment.

- [ ] **Step 2: Write the complete current-increment guide**

The guide must contain these concrete sections and commands:

```markdown
# Install and Connect Local CLI Agents

## Prerequisites
- JDK 21
- Git
- Claude Code and/or Qwen Code installed and authenticated by their own official process

## Install the harness from source
./gradlew clean check
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd doctor

## Connect a target repository
cd /absolute/path/to/target-repository
sdd init
git diff -- .sdd .claude .qwen
sdd init --check
sdd doctor
git add .sdd .claude .qwen
git commit -m "chore: connect OpenSpec SDD harness"

## Run from Claude Code
claude
/sdd-feature <change-id>

## Run from Qwen Code
qwen
/sdd-feature <change-id>
```

Explain every generated file, JSON protocol, action loop, stop condition, accepted-blocked meaning, interruption recovery, harness upgrade/regeneration, drift handling without casual `--force`, CLI permission prompts, and the current `project-exploration` lifecycle boundary.

Link only to the current official installation/authentication documentation and never reproduce token or credential setup values:

- Claude Code terminal installation: <https://code.claude.com/docs/en/terminal-guide>
- Claude Code login: <https://code.claude.com/docs/en/quickstart>
- Qwen Code installation: <https://qwenlm.github.io/qwen-code-docs/en/users/quickstart/>
- Qwen Code authentication: <https://qwenlm.github.io/qwen-code-docs/en/users/configuration/auth/>

- [ ] **Step 3: Update README and continuation boundary**

README links to the new guide and adds `sdd init`, `sdd init --check`, and `sdd doctor` to the command block. Continuation records:

- the new module and dependency direction;
- committed integration layout;
- provider/detection constraints;
- JSON format version 1;
- ten-action skill limit and stop conditions;
- the next design boundary: proposal, questions, design, and tasks.

Do not create `docs/guides/feature-lifecycle.md` in this increment and do not describe later lifecycle stages as operational.

- [ ] **Step 4: Review documentation against actual CLI output**

Manually compare each command, path, exit-code statement, and generated file name against acceptance tests and production constants. Search for forbidden placeholders:

```bash
grep -R -n -E 'TBD|TODO|implement later|fill in' \
  docs/guides/install-and-connect-cli-agents.md README.md docs/development/continuation.md
```

Expected: no output.

- [ ] **Step 5: Run affected suites and documentation whitespace checks**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test :sdd-cli:test
git diff --check
```

- [ ] **Step 6: Record verification and commit**

```bash
git add README.md docs/guides/install-and-connect-cli-agents.md \
  docs/development/continuation.md docs/development/red-green-log.md
git commit -m "docs: explain local CLI agent integration"
```

---

### Task 9: Audit Dependencies, Security, and the Complete Increment

**Files:**
- Modify: `docs/development/red-green-log.md`

**Interfaces:**
- Consumes: all previous tasks.
- Produces: reproducible completion evidence and a clean handoff to the proposal/questions/design/tasks specification.

- [ ] **Step 1: Run all affected module tests from the final tree**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-core:test \
  :sdd-agent-api:test \
  :sdd-agent-generic:test \
  :sdd-agent-local-cli:test \
  :sdd-openspec:test \
  :sdd-vcs-git:test \
  :sdd-cli:test
```

Expected: `BUILD SUCCESSFUL` with no failed tests.

- [ ] **Step 2: Verify dependency direction and absence of forbidden libraries**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false \
  :sdd-core:dependencies \
  :sdd-agent-api:dependencies \
  :sdd-agent-local-cli:dependencies \
  :sdd-cli:dependencies
```

Inspect the reports. Core must have no project dependency; API may depend only on core; local CLI may depend only on agent API/core transitively plus the existing serialization library; no Claude/Qwen/model SDK, DI framework, or new runtime service may appear.

- [ ] **Step 3: Run a fresh complete build**

```bash
GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive \
  -Dorg.gradle.vfs.watch=false clean check
```

Expected: `BUILD SUCCESSFUL` from the final code and documentation tree.

- [ ] **Step 4: Run final repository and generated-content safety checks**

```bash
git diff --check
git status --short
git_common_dir=$(git rev-parse --git-common-dir)
test -x "$git_common_dir/hooks/pre-push" || {
  echo "Required pre-push secret guard is missing or not executable" >&2
  exit 1
}
printf 'refs/heads/%s %s refs/heads/%s %s\n' \
  "$(git branch --show-current)" "$(git rev-parse HEAD)" \
  "$(git branch --show-current)" "$(git rev-parse HEAD^)" \
  | "$git_common_dir/hooks/pre-push" origin "$(git remote get-url origin)"
```

Expected: diff check is silent, status lists only intended final evidence if it has not yet been committed, and the secret guard prints `Pre-push secret scan passed.`

- [ ] **Step 5: Append exact final evidence and commit**

Record affected-suite, dependency, clean-check, diff, status, and secret-scan outcomes. Then:

```bash
git add docs/development/red-green-log.md
git commit -m "docs: record CLI agent integration verification"
```

- [ ] **Step 6: Request a final branch review**

Provide the reviewer with the base commit, final HEAD, this plan, the approved spec, the RED/GREEN log, and acceptance criteria. Resolve every P0-P2 with a new focused RED/GREEN cycle before declaring the increment complete. Do not begin the proposal/questions/design/tasks increment until the review is clean and its separate design is approved.

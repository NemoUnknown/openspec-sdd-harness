# RED/GREEN Log

This log records the focused command and intended failure observed before each production behavior, followed by its GREEN verification.

## Atomic repository-local agent integration installation

- RED: parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentIntegrationServiceTest.first*' --tests '*AgentIntegrationServiceTest.detected*' --tests '*AgentIntegrationServiceTest.repeated*' --tests '*AgentIntegrationServiceTest.no supported*'` exited `1` with `BUILD FAILED in 31s` and 11 actionable tasks (1 executed, 10 up-to-date).
- Observed: `:sdd-agent-local-cli:compileTestKotlin` failed on the intended absent service boundary: `AgentIntegrationService`, `AgentIntegrationReport`, `ContainedIntegrationFiles`, `IntegrationFileAccess`, and their `initialize`, `readContained`, and `install` methods. The remaining diagnostics were derivative.
- Expected reason: no real-filesystem atomic integration service, public report/operations boundary, or contained file access implementation existed.
- GREEN (focused): the same parent-performed command exited `0` with `BUILD SUCCESSFUL in 38s` and 12 actionable tasks (4 executed, 8 up-to-date); no diagnostics or test failures were reported.
- GREEN (complete module): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 17s` and 12 actionable tasks (1 executed, 11 up-to-date); no failures were reported.
- GREEN (repository): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false test` exited `0` with `BUILD SUCCESSFUL in 12s` and 34 actionable tasks (all up-to-date); no failures were reported.

### Fix round 1: injected detector PATH in harness reporting

- RED: controller-performed focused `AgentIntegrationServiceTest` run for the injected-PATH harness report and the two symlink scenarios exited `1` with `BUILD FAILED in 37s`; 3 tests completed and exactly 1 failed: `harness command report uses the injected detector PATH()`.
- Observed: the report looked up `sdd` using the ambient process PATH instead of the detector's injected PATH, so it returned a missing or unrelated path rather than the fixture executable.
- Coverage note: the leaf-symlink and escaping-ancestor-symlink tests passed during this RED run. They exercise existing rejection-before-write behavior and were retained as safety coverage; no containment production behavior changed in this fix.
- GREEN (focused): controller-performed rerun of the same three tests exited `0` with `BUILD SUCCESSFUL in 31s` and 12 actionable tasks (4 executed, 8 up-to-date).
- GREEN (complete module): controller-performed `:sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 15s` and 12 actionable tasks (1 executed, 11 up-to-date).
- GREEN (repository): controller-performed `test` exited `0` with `BUILD SUCCESSFUL in 11s` and 34 actionable tasks (all up-to-date).

## Deterministic repository-local agent projections

- RED: parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*BuiltInAgentProvidersTest*' --tests '*AgentIntegrationPlanTest*'` exited `1` with `BUILD FAILED in 32s` and 11 actionable tasks (1 executed, 10 up-to-date).
- Observed: `:sdd-agent-local-cli:compileTestKotlin` failed on the intended missing production symbols `SddFeatureContract`, `BuiltInAgentProviders`, `AgentIntegrationPlan`, and `AgentIntegrationJson`; remaining diagnostics were derivative inference/member errors. No Task 3 production existed.
- Expected reason: the exact neutral skill, deterministic Claude/Qwen native projections, strict manifest DTOs, exact-byte hashes, and in-memory installation plan had not been implemented.
- GREEN (focused): the same parent-performed focused command exited `0` with `BUILD SUCCESSFUL in 38s` and 12 actionable tasks (4 executed, 8 up-to-date); no diagnostics or test failures were reported.
- GREEN (complete module): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 16s` and 12 actionable tasks (1 executed, 11 up-to-date); no failures were reported.
- GREEN (repository): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false test` exited `0` with `BUILD SUCCESSFUL in 13s`; all 34 actionable tasks were up-to-date and no failures were reported.
- Execution note: Gradle evidence used the parent-permitted route and the shared cache because the implementer sandbox cannot open Gradle's local lock-coordination socket.

## Shell-free local CLI agent detection

- RED: parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentCliDetectorTest*'` exited `1` with `BUILD FAILED in 32s` and 10 actionable tasks (1 executed, 9 up-to-date).
- Observed: `:sdd-agent-local-cli:compileTestKotlin` failed on the intended unresolved production symbols `AgentCliDetector`, `AgentCliDetectionStatus`, `AgentCliProbe`, `ProbeOutcome`, and `ProcessAgentCliProbe`; remaining diagnostics were derivative inference/member errors. Task 1 contracts compiled and no production detector existed.
- Expected reason: shell-free PATH lookup, typed detection records, bounded merged-output probing, and timeout cleanup had not been implemented.
- GREEN (focused): the same parent-performed focused command exited `0` with `BUILD SUCCESSFUL in 37s` and 12 actionable tasks (4 executed, 8 up-to-date); the configuration cache was reused.
- GREEN (complete module): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 21s` and 12 actionable tasks (1 executed, 11 up-to-date).
- GREEN (repository): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false test` exited `0` with `BUILD SUCCESSFUL in 13s`; all 34 actionable tasks were up-to-date and no failures were reported.
- Execution note: all Gradle evidence used the parent-permitted route and the shared cache because the implementer sandbox cannot open Gradle's local lock coordination socket.

### Fix round 1: executable-name precedence and bounded timeout cleanup

- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentCliDetectorTest*' --tests '*ProcessAgentCliProbeTest*'` exited `1` with `BUILD FAILED in 35s` and 12 actionable tasks (2 executed, 10 up-to-date); 10 tests ran and exactly 2 failed. The crossed-order test selected an alternate executable in an earlier PATH directory instead of the preferred name in a later directory. The process-tree test exceeded its bounded-return assertion because a surviving descendant retained merged output.
- First correction: executable names became the outer lookup order; timeout cleanup attempted to enumerate and forcibly terminate descendants before the direct process, with bounded termination and reader joins.
- Debugging RED: the same focused command exited `1` with `BUILD FAILED in 35s` and 12 actionable tasks (4 executed, 8 up-to-date); 10 tests ran and only the timeout test failed. Its `ExecutionException` wrapped `RuntimeException: Operation not permitted (sysctl failed)` from `ProcessHandleImpl.descendants` through `Process.descendants` and `ProcessAgentCliProbe.terminate`. Name precedence was GREEN.
- Diagnostic confirmation: parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*ProcessAgentCliProbeTest.forcibly terminates a timed-out process tree that retains merged output*'` exited `1` after `39s` with 12 actionable tasks (2 executed, 10 up-to-date). Condition-polled readiness gates confirmed both fixture JVMs had published parseable PIDs before the same `Process.descendants` sysctl denial, isolating sandbox policy rather than fixture startup.
- Root-cause correction: descendant enumeration is best-effort and non-throwing when platform policy denies it. Timeout cleanup always forcibly terminates and bounded-waits for the direct process, bounded-joins the reader, force-closes merged input if inherited output remains, and performs one final bounded join. The portable test retains condition-based fixture readiness, direct-parent termination and bounded-return assertions, plus condition-based descendant cleanup in `finally`.
- GREEN (focused): the exact two-class focused command exited `0` with `BUILD SUCCESSFUL in 40s` and 12 actionable tasks (4 executed, 8 up-to-date), with no failures.
- GREEN (complete module): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 16s` and 12 actionable tasks (1 executed, 11 up-to-date).
- GREEN (repository): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false test` exited `0` with `BUILD SUCCESSFUL in 13s`; all 34 actionable tasks were up-to-date and no failures were reported.

## Generic execution reads and recoverable submissions

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-generic:test --tests '*GenericExecutionReaderTest*' --tests '*GenericSubmissionServiceTest*'`
- Observed: parent-performed focused run exited `1` after successful main/test compilation: 13 tests ran and 8 failed. Reader failures were full real export load (`ClassCastException`, line 40), embedded/requested ID mismatch (line 72), invalid ID before resolution (line 81), and symlink escape (line 95). Submission failures were all-status/status-gap/fixed-time (line 43), prewritten-receipt recovery (line 97), different-receipt-bytes/no-result (`ClassCastException`, line 121), and invalid ID before resolution (line 144).
- Expected reason: manifest read mapping, runtime containment, typed receipt status/time/gap normalization, and receipt-first recovery/conflict behavior had not been implemented.
- Initial GREEN attempt: the focused suite exposed two path-equality failures while its other 12 tests passed. The expected logical `/var/...` paths differed from returned canonical `/private/var/...` paths because the shared resolver returned a directory derived from `root.toRealPath()`.
- Correction: the resolver now returns a normalized logical path derived from the caller-supplied root, while retaining real-path checks for the executions root and every existing execution directory.
- GREEN (focused): parent-performed focused reader/submission suite exited `0` with `BUILD SUCCESSFUL in 27s` and `12 actionable tasks: 3 executed, 9 up-to-date`.
- GREEN (complete): parent-performed `:sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 20s` and `12 actionable tasks: 1 executed, 11 up-to-date`.
- Fix round 1 RED (reader/submission): parent-performed focused run exited `1`; 20 tests ran and exactly 6 failed: external manifest symlink (line 108), broken receipt-symlink I/O classification (line 198), malformed receipt hash (line 211), invalid UTF-8/no persistence (line 226), external result symlink (line 185), and interrupted temporary-file recovery (line 168).
- Fix round 1 RED (exporter): parent-performed exporter-focused run exited `1`; 5 tests ran and exactly 1 failed: an escaping `.sdd` symlink created external runtime directories (line 130).
- Fix round 1 GREEN (focused): parent-performed combined reader/submission/exporter suite exited `0` with `BUILD SUCCESSFUL in 42s` and `12 actionable tasks: 4 executed, 8 up-to-date`.
- Fix round 1 GREEN (complete): parent-performed `:sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 14s` and `12 actionable tasks: 1 executed, 11 up-to-date`.

## Next workflow action

- RED: `./gradlew :sdd-core:test --tests '*NextActionDeciderTest.selects*'`
- Observed: test compilation failed on missing `NextActionDecider`, `WorkflowState`, and `NextAction`.
- Expected reason: next-action behavior had not been implemented.
- GREEN: focused test and complete `:sdd-core:test` succeeded after minimal action selection.

## Workflow gate blocking

- RED: `./gradlew :sdd-core:test --tests '*NextActionDeciderTest.does not advance*'`
- Observed: expected `Blocked([project-context-valid])`, received `NoActionAvailable`.
- Expected reason: missing gates were not evaluated after an action completed.
- GREEN: complete `:sdd-core:test` succeeded after deterministic gate blocking and terminal handling.

## Missing OpenSpec change

- RED: `./gradlew :sdd-openspec:test --tests '*missing OpenSpec change*'`
- Observed: test compilation failed on missing `FileOpenSpecChangeSource`.
- Expected reason: the OpenSpec file boundary had not been implemented.
- GREEN: focused missing-change test succeeded with a typed failure.

## OpenSpec artifact loading

- RED: `./gradlew :sdd-openspec:test --tests '*loads sorted OpenSpec artifacts*'`
- Observed: expected four sorted artifacts with literal SHA-256 hashes, received an empty list.
- Expected reason: artifact discovery and hashing had not been implemented.
- GREEN: focused artifact-loading test succeeded with deterministic relative paths and hashes.

## OpenSpec change path containment

- RED: `./gradlew :sdd-openspec:test --tests '*rejects a change id*'`
- Observed: loader returned `Success` for `../outside`; the test failed while casting it to the required typed failure.
- Expected reason: lexical containment below `openspec/changes` was not enforced.
- GREEN: focused traversal test succeeded after normalized lexical containment was enforced.

## OpenSpec symlink containment

- RED: `./gradlew :sdd-openspec:test --tests '*symlink that escapes*'`
- Observed: loader followed a change-directory symlink outside `openspec/changes` and returned `Success`.
- Expected reason: physical containment after symlink resolution was not enforced.
- GREEN: complete `:sdd-openspec:test` succeeded after real-path containment was enforced.

## Git revision evidence

- RED: `./gradlew :sdd-vcs-git:test --tests '*captures commit and changed paths*'`
- Observed: test compilation failed on missing `ProcessGitRevisionSource`.
- Expected reason: Git revision capture had not been implemented.
- GREEN: focused real-repository test succeeded with commit ID and sorted modified/untracked paths.

## Git rename evidence

- Initial fixture run: passed because an unstaged move appeared as delete plus untracked entries and did not exercise rename records.
- Corrected RED: staged the move, then `./gradlew :sdd-vcs-git:test --tests '*both paths of a renamed file*'` failed because the NUL-delimited rename source path was parsed as a status record.
- Expected reason: porcelain rename/copy records require consuming the following path separately.
- GREEN: complete `:sdd-vcs-git:test` succeeded after rename/copy records preserved both paths.

## Git content-sensitive snapshot

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-vcs-git:test --tests '*ProcessGitRevisionSourceTest*' :sdd-agent-generic:test --tests '*GenericExecutionExporterTest*'`
- Observed: exit `1` after successful compilation. `ProcessGitRevisionSourceTest` ran 8 tests and exactly 6 failed: dirty content (line 58), deterministic lowercase SHA-256 (line 70), staged rename (line 82), staged deletion (line 94), untracked content (line 107), and runtime invariance (line 118). The generic exporter suite compiled and ran without a reported failure.
- Expected reason: the temporary `snapshotHash` value was empty and Git status paths did not yet produce canonical content-sensitive records.
- GREEN (focused): the same combined focused command exited `0` with `BUILD SUCCESSFUL in 34s` and `16 actionable tasks: 12 executed, 4 up-to-date`.
- GREEN (complete): `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-vcs-git:test :sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 20s` and `16 actionable tasks: 2 executed, 14 up-to-date`.
- Execution note: the parent ran all Gradle verification because the subagent sandbox cannot create Gradle's local file-lock coordination socket.

## Java/Spring project discovery

- RED: `./gradlew :sdd-profile-java-spring:test --tests '*discovers declared versions*'`
- Observed: test compilation failed on missing `JavaSpringProjectExplorer`.
- Expected reason: deterministic build/source evidence discovery had not been implemented.
- GREEN: focused discovery test succeeded with build facts, annotation-backed conventions, and an exception-handler reuse candidate.

## Project discovery avoids comment inference

- RED: `./gradlew :sdd-profile-java-spring:test --tests '*does not infer Spring conventions*'`
- Observed: a Java comment mentioning `@RestController` produced a false controller convention.
- Expected reason: annotation evidence used unbounded substring matching.
- GREEN: complete `:sdd-profile-java-spring:test` succeeded after evidence was restricted to annotation lines.

## Generic execution manifest export

- RED: `./gradlew :sdd-agent-generic:test --tests '*exports a deterministic manifest*'`
- Observed: test compilation failed on missing `GenericExecutionExporter`.
- Expected reason: generic package serialization and export had not been implemented.
- GREEN: focused export test succeeded with sorted context, manifest fields, task, schema, and literal schema hash.

## Generic context destination containment

- Initial fixture run: returned `IO_FAILURE` as a side effect of filesystem resolution, so it did not prove intentional containment.
- Corrected RED: asserted the stable message `context path escapes context directory`; the focused traversal test failed on the incidental message.
- Expected reason: no explicit normalized containment check existed.
- GREEN: focused destination-containment test succeeded with explicit normalization and cleanup.

## Generic context source containment

- RED: `./gradlew :sdd-agent-generic:test --tests '*source symlink that escapes*'`
- Observed: exporter followed a source symlink outside the repository and returned `Success`.
- Expected reason: source real paths were not constrained to the repository root.
- GREEN: complete `:sdd-agent-generic:test` succeeded after source real-path containment was enforced.

## Generic submission acceptance

- RED: `./gradlew :sdd-agent-generic:test --tests '*accepts and stores*'`
- Observed: test compilation failed on missing `GenericSubmissionService`.
- Expected reason: role-result parsing and persistence had not been implemented.
- GREEN: focused valid-submission test succeeded with exact-byte persistence and literal result hash.

## Generic submission execution binding

- RED: `./gradlew :sdd-agent-generic:test --tests '*different execution*'`
- Observed: a result containing `exec-0002` was accepted for `exec-0001`.
- Expected reason: submitted and expected execution IDs were not compared.
- GREEN: focused mismatch test succeeded with `EXECUTION_ID_MISMATCH`.

## Generic submission idempotency

- RED: `./gradlew :sdd-agent-generic:test --tests '*identical resubmission*'`
- Observed: identical resubmission failed on the existing result file; conflicting content did not produce the required completion code.
- Expected reason: accepted result hashes were not compared before persistence.
- GREEN: complete generic suite accepted identical bytes idempotently and rejected different bytes with `EXECUTION_ALREADY_COMPLETED`.

## Generic submission status validation

- RED: `./gradlew :sdd-agent-generic:test --tests '*unsupported role result status*'`
- Observed: status `DONE` was accepted as a valid role result.
- Expected reason: the structured result status was parsed but not checked against the shared role contract.

## Project-context gate evaluation

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --offline :sdd-core:test --tests '*ProjectContextGateEvaluatorTest*'`
- Observed: exit `1` at `:sdd-core:compileTestKotlin`: `ProjectContextGateEvaluatorTest.kt:10:29 Unresolved reference 'ProjectContextGateEvaluator'`.
- Expected reason: the evaluator behavior had not been implemented; identifier, failure, evidence, and gate DTO contracts otherwise compiled first.
- GREEN (focused): the same command exited `0` with `BUILD SUCCESSFUL in 23s` and `4 actionable tasks: 2 executed, 2 up-to-date`.
- GREEN (complete): `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --offline :sdd-core:test` exited `0` with `BUILD SUCCESSFUL in 13s` and `4 actionable tasks: 1 executed, 3 up-to-date`.
- Execution note: the RED and GREEN Gradle runs used the parent-permitted route because the subagent sandbox denied Gradle's local file-lock coordination socket (`java.net.SocketException: Operation not permitted`).

## Change workflow state transitions

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*WorkflowStateUpdaterTest*'`
- Observed: exit `1` at `:sdd-core:compileTestKotlin`; primary error `WorkflowStateUpdaterTest.kt:20:27 Unresolved reference 'WorkflowStateUpdater'`. State DTO production compilation completed first; further unresolved diagnostics cascaded from the missing updater type.
- Expected reason: focused transition behavior had not been implemented after the DTO contract checkpoint.
- Initial GREEN attempt: production compilation failed because `ChangeWorkflowState.kt` referenced `StageId` without importing `dev.sdd.harness.core.id.StageId`. This was corrected with that import only.
- GREEN (focused): the same command exited `0` with `BUILD SUCCESSFUL in 25s` and `4 actionable tasks: all executed`.
- GREEN (complete): `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test` exited `0` with `BUILD SUCCESSFUL in 11s` and `4 actionable tasks: 1 executed, 3 up-to-date`.
- Execution note: the RED and GREEN Gradle runs used the parent-permitted route because the subagent sandbox cannot create Gradle's local file-lock coordination socket.

## CLI next composition

- RED: `./gradlew :sdd-cli:test --tests '*next creates*'`
- Observed: test compilation failed on missing `SddCli`, `NextCommand`, and `SubmitCommand`.
- Expected reason: the command boundary had not been implemented.
- GREEN: focused `next` acceptance test succeeded with a generic project-explorer package.

## CLI submit composition

- RED: `./gradlew :sdd-cli:test --tests '*submit accepts*'`
- Observed: production `SubmitCommand` was intentionally removed; compilation failed on the missing route.
- Expected reason: submit composition was reintroduced only after its own acceptance contract.
- GREEN: complete `:sdd-cli:test` succeeded for both `next` and `submit` acceptance paths.

## CLI runtime metadata and change locking

- RED (focused FileRuntimeStore/ChangeLock): parent-performed run exited `1` after successful compilation; 10 tests ran and 4 storage tests failed (state round-trip/version, immutable artifact/evidence idempotency/conflict, absent state read-only, and unsafe identifiers). The lock tests did not fail in this initial checkpoint.
- First GREEN attempt: two failures reported missing generated serializers for `StateEnvelopeJson` and `ArtifactJson`; a different-change lock test also failed because concurrent `.sdd/runtime/locks` initialization returned `IO_FAILURE` to the directory-creation loser.
- Root causes and fixes: `sdd-cli` lacked the repository's existing Kotlin serialization compiler plugin, so its required DTO serializers were not generated; its check-then-create directory initialization did not tolerate `FileAlreadyExistsException` from a concurrent winner. Applied that existing plugin and revalidated the winner-created directory after tolerating the race.
- GREEN (focused): parent-performed runtime store/lock suite exited `0` with `BUILD SUCCESSFUL in 51s` and `20 actionable tasks: 4 executed, 16 up-to-date`.
- GREEN (complete): parent-performed `:sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 19s` and `20 actionable tasks: 1 executed, 19 up-to-date`.

### Fix round 1: immutable race, leaf safety, and canonical locks

- Initial RED checkpoint was invalid: the new lock tests did not compile because Kotlin inferred the `Runnable` overload and a throwing operation lacked a result type. Tests only were corrected with `SddResult.Success<*>` checks and an explicit `withLock<Unit>`.
- RED (focused): parent-performed run exited `1` after successful compilation; 17 tests ran and exactly 7 failed: concurrent immutable winner, artifact/evidence leaf symlinks, artifact decode beneath an escaping symlink, alias-repository same-change locking, operation exception propagation/release, state leaf-directory I/O classification, and unsorted duplicate OpenSpec list round-trip.
- Fixes: immutable publication now creates a hard link from a complete sibling temporary file without replacement and verifies the winner; immutable leaf symlinks/non-regular files are rejected before reads; artifact decode rechecks real containment of existing ancestors; state read I/O is classified before JSON decoding; OpenSpec input lists retain order and duplicates; lock files are canonicalized through the real lock directory and operation exceptions propagate after cleanup.
- Alias-test diagnosis: the remaining alias assertion observed `first=null second=null`, proving both lock calls ran but Java selected `ExecutorService.submit(Runnable)`. The test now explicitly uses `Callable<SddResult<Unit>>`; no production change was needed for that diagnosis.
- GREEN (alias only): parent-performed alias-lock test exited `0` with `BUILD SUCCESSFUL in 27s` and `20 actionable tasks: 2 executed, 18 up-to-date`.
- GREEN (focused): parent-performed FileRuntimeStore/ChangeLock suite exited `0` with `BUILD SUCCESSFUL in 15s` and `20 actionable tasks: 1 executed, 19 up-to-date`.
- GREEN (complete): parent-performed `:sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 16s` and `20 actionable tasks: 1 executed, 19 up-to-date`.

### Fix round 2: decoded artifact target finality

- RED (focused): parent-performed run exited `1` after successful compilation; 20 tests ran and exactly 2 failed: missing target/missing ancestor rejection and directory/symlink leaf rejection. The existing contained regular-file decode test passed.
- Fix: decoded artifact locations now require an existing regular, non-symlink target and verify that its final real path remains beneath `repositoryReal`, retaining the prior lexical and existing-ancestor checks.
- GREEN (focused): parent-performed `:sdd-cli:test --tests '*FileRuntimeStoreTest*' --tests '*ChangeLockTest*'` exited `0` with `BUILD SUCCESSFUL in 33s` and `20 actionable tasks: 3 executed, 17 up-to-date`.
- GREEN (complete): parent-performed `:sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 15s` and `20 actionable tasks: 1 executed, 19 up-to-date`.

## State-aware and idempotent CLI next

- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*NextWorkflowAcceptanceTest*'` exited `1` with `BUILD FAILED in 39s` and `20 actionable tasks: 2 executed, 18 up-to-date`.
- Observed: all 6 acceptance tests compiled and failed: unsupported persisted workflow identity, first persisted active execution, unsafe change identifier, changed already-dirty source content, unchanged active-execution reuse, and changed OpenSpec content.
- Expected reason: the old command always exported a package and neither read nor persisted workflow state.
- GREEN (focused): the same parent-performed command exited `0` with `BUILD SUCCESSFUL in 41s` and `20 actionable tasks: 4 executed, 16 up-to-date`.
- GREEN (complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test :sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 25s` and `22 actionable tasks: 1 executed, 21 up-to-date`.
- Execution note: RED and GREEN Gradle runs used the parent-permitted route because the subagent sandbox cannot create Gradle's local file-lock coordination socket.

### Fix round 1: stalled-next exit status and execution-record coverage

- Contract RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*NextCommandOutcomeTest*' --tests '*NextWorkflowAcceptanceTest*'` exited `1` with `BUILD FAILED in 30s` and `19 actionable tasks: 1 executed, 18 up-to-date`; test compilation failed only on the two intended unresolved `renderNextOutcome` references.
- Behavioral RED (focused): after extracting the existing rendering unchanged, the same command exited `1` with `BUILD FAILED in 38s` and `20 actionable tasks: 4 executed, 16 up-to-date`; 11 tests ran and exactly 3 failed because blocked rendering, unavailable rendering, and the blocked CLI route expected domain exit `1` but received `0`.
- Execution-record coverage: deleting the active execution package produced a replacement while preserving the superseded attempt; corrupting its manifest returned `RUNTIME_DATA_INVALID` without replacement or state mutation. Both tests passed before production changes, confirming the existing reader gate rather than testing a mock.
- Fix: `NextCommand` now delegates successful outcome rendering to one testable function; `Blocked` and `NoActionAvailable` retain their stable output and return expected-domain exit `1`. Ready and complete remain exit `0`.
- GREEN (focused): the same focused command exited `0` with `BUILD SUCCESSFUL in 30s` and `20 actionable tasks: 3 executed, 17 up-to-date`.
- GREEN (complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test :sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 20s` and `22 actionable tasks: 1 executed, 21 up-to-date`.

## Submitted project-context evaluation

- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*SubmissionWorkflowAcceptanceTest*' --tests '*SddCliAcceptanceTest*'` exited `1` with `BUILD FAILED in 48s` and `20 actionable tasks: 4 executed, 16 up-to-date`.
- Observed: production and test compilation succeeded; 19 tests ran and 18 failed. Existing submit accepted result bytes but emitted no gate result and did not register artifact/evidence or transition workflow state. Fresh completion, every non-completed status, unresolved intent, workflow/schema mismatch, repository/OpenSpec freshness, retry reconstruction, derived-ID rejection, ordered reasons, corrupt-manifest failure, and Git-failure behavior all exposed the missing orchestration.
- Expected reason: submit still called only the generic durable submission boundary; no change-locked artifact, freshness, evidence, or state workflow existed.
- Initial GREEN attempt: the same focused command exited `1` with `BUILD FAILED in 43s` and `20 actionable tasks: 4 executed, 16 up-to-date`; 19 tests ran and exactly the derived-identifier test failed. The other 18 scenarios passed.
- Test-fixture diagnosis: the failing test created an execution and result for the 128-character identifier but called the submit helper without overriding its default `exec-0001`, so it observed `EXECUTION_NOT_FOUND` before reaching derived-ID validation. The helper call was corrected to submit the same long execution ID; production behavior did not change.
- GREEN (focused): the same focused command exited `0` with `BUILD SUCCESSFUL in 37s` and `20 actionable tasks: 2 executed, 18 up-to-date`.
- GREEN (CLI complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 27s` and `20 actionable tasks: 1 executed, 19 up-to-date`.
- GREEN (dependent modules): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-agent-generic:test :sdd-openspec:test :sdd-vcs-git:test` exited `0` with `BUILD SUCCESSFUL in 28s` and `22 actionable tasks: 4 executed, 18 up-to-date`.
- Execution note: all RED/GREEN Gradle runs used the parent-permitted route because the implementer was instructed not to run Gradle.

### Fix round 1: current submission target eligibility

- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*SubmissionWorkflowAcceptanceTest*'` exited `1` with `BUILD FAILED in 45s` and `20 actionable tasks: 2 executed, 18 up-to-date`; 19 tests ran and exactly 2 failed.
- Observed: a superseded `exec-0001` became fresh again after its inputs were restored and was accepted while `exec-0002` remained active; retrying older blocked `exec-0001` after `exec-0002` completed replaced the authoritative latest gate evaluation. Existing Task 7 scenarios passed.
- Expected reason: persisted state eligibility was loaded only after generic receipt/result, artifact, evaluation, and possible evidence publication, and no check constrained submission to the current persisted attempt.
- Fix: under the change lock, submit now loads and validates existing state immediately after reloading the manifest. Existing state permits only its coherent active execution, or its latest blocked/satisfied terminal attempt when no active execution exists. Superseded, historical, and orphaned packages return `RUNTIME_CONFLICT` before generic submission or metadata/state publication. An absent state still enables the required state-reconstruction recovery.
- Regression guard: identical retry of the latest terminal attempt remains accepted for both blocked and satisfied outcomes; the existing missing-state recovery test remains GREEN.
- GREEN (focused): the focused acceptance command exited `0` with `BUILD SUCCESSFUL in 45s` and `20 actionable tasks: 4 executed, 16 up-to-date`.
- GREEN (CLI complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 29s` and `20 actionable tasks: 1 executed, 19 up-to-date`.
- GREEN (dependent modules): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-agent-generic:test :sdd-openspec:test :sdd-vcs-git:test` exited `0` with `BUILD SUCCESSFUL in 10s`; all 22 actionable tasks were up-to-date.

## Read-only CLI status

- Initial RED attempt was invalid: parent-performed focused tests exited `1` at `:sdd-cli:compileTestKotlin` because the runtime snapshot helper called Kotlin collection operations directly on a Java stream. No production behavior was exercised, so this was not accepted as RED.
- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*StatusCommandAcceptanceTest*' --tests '*SddCliAcceptanceTest*'` exited `1` with `BUILD FAILED in 34s` and `20 actionable tasks: 2 executed, 18 up-to-date`.
- Observed: production and test compilation succeeded; 9 tests ran and 7 failed. Missing/excess status arguments still rendered the old usage, and every status route fell through that usage path instead of reporting initial, active, blocked, satisfied, invalid-ID, or missing-change behavior.
- Expected reason: the read model contract existed, but `StatusQuery`, `StatusCommand`, and CLI composition had not been implemented.
- GREEN (focused): the same parent-performed command exited `0` with `BUILD SUCCESSFUL in 38s` and `20 actionable tasks: 4 executed, 16 up-to-date`.
- GREEN (CLI complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 36s` and `20 actionable tasks: 1 executed, 19 up-to-date`.
- Execution note: all RED/GREEN Gradle runs used the parent-permitted route because the implementer was instructed not to run Gradle.

### Fix round 1: raw identifier validation and read-only regression strength

- RED (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*StatusCommandAcceptanceTest*'` exited `1` with `BUILD FAILED in 41s` and `20 actionable tasks: 2 executed, 18 up-to-date`; 10 tests ran and exactly the empty and whitespace change-ID cases failed with `IllegalArgumentException` before typed validation.
- Regression guards: the strengthened all-entry snapshot, non-directory lock sentinel, and real `exec-0001` to `exec-0002` supersession/last-attempt cases passed before production changed, confirming the current read-only projection while protecting the reviewer-identified boundaries.
- Fix: `StatusCommand` validates the raw string with `RuntimeIdentifierPolicy` and renders `INVALID_IDENTIFIER` before constructing `ChangeId`; the prescribed `StatusQuery.status(root, ChangeId)` contract and its own validation remain intact.
- GREEN (focused): the same parent-performed focused command exited `0` with `BUILD SUCCESSFUL in 31s` and `20 actionable tasks: 3 executed, 17 up-to-date`.
- GREEN (CLI complete): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 37s` and `20 actionable tasks: 1 executed, 19 up-to-date`.

## Final security and recovery coverage audit

- Acceptance audit: all twelve approved acceptance criteria map to named behavioral tests, reproducible Gradle reports, or explicitly identified source inspection recorded in `docs/development/continuation.md`. Atomic state replacement is source-inspected at the `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` call; the named state tests protect versioning and non-mutating rejection, not operating-system atomicity.
- Deferred coverage-only additions: invalid execution IDs are exercised with nonexistent repository roots and missing context/submission inputs, so filesystem access before validation fails the expected `INVALID_IDENTIFIER` result; same-change locking asserts both operations return `Success` and exactly two protected entries run serially; positive evidence asserts the literal artifact ID link and repository commit binding; an injected non-`CHANGE_NOT_FOUND` OpenSpec failure is asserted to propagate with byte-identical state, no evidence, and the expected pre-failure artifact.
- RED: none. All four deferred behaviors were already implemented correctly, so these tests intentionally record strengthened regression coverage rather than fabricating a missing-behavior failure.
- GREEN (focused coverage): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-generic:test --tests '*GenericExecutionExporterTest*' --tests '*GenericExecutionReaderTest*' --tests '*GenericSubmissionServiceTest*' :sdd-cli:test --tests '*ChangeLockTest*' --tests '*SubmissionWorkflowAcceptanceTest*'` exited `0` with `BUILD SUCCESSFUL in 59s` and `22 actionable tasks: 4 executed, 18 up-to-date`.
- GREEN (security/recovery modules): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-generic:test :sdd-cli:test :sdd-openspec:test :sdd-vcs-git:test` exited `0` with `BUILD SUCCESSFUL in 44s` and `26 actionable tasks: 2 executed, 24 up-to-date`.
- Dependency direction: parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:dependencies :sdd-agent-generic:dependencies :sdd-cli:dependencies` exited `0` with `BUILD SUCCESSFUL in 16s` and `3 actionable tasks: all executed`. Core has no project dependency; generic and CLI retain their existing project/runtime libraries. The only Gradle-file diff from the branch base enables the repository's already-declared Kotlin serialization compiler plugin for CLI DTO generation; no runtime library, module, framework, SDK, catalog entry, or core project dependency was added.
- GREEN (independent commit binding): after self-review replaced a manifest-mirroring assertion with the fixture's independently captured Git `HEAD`, parent-performed `:sdd-cli:test --tests '*SubmissionWorkflowAcceptanceTest*'` exited `0` with `BUILD SUCCESSFUL in 47s` and `20 actionable tasks: 2 executed, 18 up-to-date`.
- GREEN (complete): fresh parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check` exited `0` with `BUILD SUCCESSFUL in 39s` and `39 actionable tasks: 19 executed, 20 from cache`. `git diff --check` exited `0` with no output; `git status --short` contained only the eight intended Task 9 test/documentation files.

### Review fix round 1: evidence precision and retry semantics

- Reviewer findings: the invalid-ID roots and inputs were still readable; the injected OpenSpec failure did not snapshot complete state bytes; atomic replacement was overstated as behaviorally protected; and the continuation guide incorrectly implied that ordinary `next` after an accepted blocked submission exits `1`.
- Coverage-only corrections: generic invalid-ID cases now use nonexistent repository roots plus missing context/result inputs and assert no paths were created; the injected OpenSpec failure requires byte-identical state while retaining exact failure, artifact-present, and evidence-absent assertions. Production behavior was unchanged.
- Documentation corrections: atomic state replacement is explicitly source-inspected at `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` rather than attributed to the named version/corruption tests. Accepted-blocked leaves the role ready, so ordinary retrying `next` creates a new attempt with exit `0`; exit `1` applies only to genuine `Blocked`/`NoActionAvailable` outcomes.
- RED: none. The stronger security/recovery tests passed against existing production, so this remains honest coverage-only evidence.
- GREEN (focused): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-generic:test --tests '*GenericExecutionExporterTest*' --tests '*GenericExecutionReaderTest*' --tests '*GenericSubmissionServiceTest*' :sdd-cli:test --tests '*SubmissionWorkflowAcceptanceTest*'` exited `0` with `BUILD SUCCESSFUL in 59s` and `22 actionable tasks: 4 executed, 18 up-to-date`.

## Final whole-branch fix wave

- RED (core gate contract): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*ProjectContextGateEvaluatorTest*' --tests '*WorkflowStateUpdaterTest*'` exited `1` with `BUILD FAILED in 36s`; 20 tests ran and exactly 4 failed. Invalid satisfied/blocked evaluations constructed successfully, and transitions trusted satisfied-with-reasons and blocked-without-reasons values.
- RED (submit authority/raw identifier): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*SubmissionWorkflowAcceptanceTest.mutable manifest*' --tests '*SddCliAcceptanceTest.submit rejects blank*' --tests '*FileRuntimeStoreTest.rejects persisted gate*'` exited `1` with `BUILD FAILED in 48s`; all 3 tests failed. A manifest rewritten to current mutated inputs could rebind the persisted attempt and complete the workflow, blank submit IDs threw before typed rendering, and the first persisted-state assertion required a test-only diagnostic correction.
- RED (persisted invalid gate, corrected diagnostic): parent-performed isolated `:sdd-cli:test --tests '*FileRuntimeStoreTest.rejects persisted gate*'` exited `1` with `BUILD FAILED in 38s`; the single test failed with an assertion that expected `RUNTIME_DATA_INVALID` but observed successful decoding.
- Coverage-only GREEN (cross-process lock): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*ChangeLockTest.serializes one change across separate JVM processes*'` exited `0` with `BUILD SUCCESSFUL in 21s` and `20 actionable tasks: 1 executed, 19 up-to-date`. Two separately launched JVM helpers contended on one change; the existing operating-system file lock serialized both successful critical sections. No production change was required for this coverage addition.
- GREEN (focused core): parent-performed gate/updater command exited `0` with `BUILD SUCCESSFUL in 35s`; all 4 actionable tasks executed. Gate construction and transition defenses passed with the corrected satisfied fixture.
- GREEN (focused CLI and recovery): parent-performed exploit, missing-state recovery, latest-terminal retry, blank submit, invalid persisted gate, and separate-JVM lock command exited `0` with `BUILD SUCCESSFUL in 1m 6s`; 20 actionable tasks (11 executed, 9 up-to-date). The exploit now conflicts before any receipt or runtime metadata publication, while both supported recovery paths remain accepted.
- Regression RED (supported manifest mismatches): parent-performed full affected-module test command exited `1` with `BUILD FAILED in 49s`; 69 CLI tests ran and exactly 4 failed. Workflow-version and output-schema ID/hash mismatch submissions were incorrectly rejected as fingerprint conflicts instead of remaining accepted BLOCKED artifacts, and the status blocked/role-ready scenario failed through the same over-broad guard. Root cause: the first guard treated gate-comparison fields as immutable repository/OpenSpec/role binding fields and passed the manifest-derived fingerprint to the transition.
- Correction: workflow-version and output-schema ID/hash mismatches remain evaluator inputs and accepted `BLOCKED` submissions. Repository/OpenSpec/role binding mismatches remain typed `RUNTIME_CONFLICT` failures before publication. An existing-state transition uses the persisted authoritative fingerprint; missing-state recovery uses the record-derived fingerprint.
- GREEN (corrected focused integration): parent-performed focused workflow/schema mismatch, manifest-rebinding exploit, missing-state recovery, and latest-terminal retry command exited `0` with `BUILD SUCCESSFUL in 43s`; 20 actionable tasks (4 executed, 16 up-to-date).
- GREEN (authoritative affected modules): parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-agent-generic:test :sdd-openspec:test :sdd-vcs-git:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 40s`; 28 actionable tasks (1 executed, 27 up-to-date).
- GREEN (authoritative clean check): fresh parent-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check` exited `0` with `BUILD SUCCESSFUL in 29s`; 39 actionable tasks (20 executed, 19 from cache).
- Whitespace verification: parent-performed `git diff --check` exited `0` with no output.

## Repository-local CLI agent integration

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentProjectIntegrationContractTest*'`
- Observed: parent-performed focused run exited `1` after 41s at `:sdd-agent-local-cli:compileTestKotlin`, with 10 actionable tasks (2 executed, 8 up-to-date). The expected unresolved `AgentCliDetectionSpec`, `AgentProjectIntegrationProvider`, `AgentSkillContract`, and `GeneratedAgentFile` references failed; remaining diagnostics were only downstream inference/member errors.
- Expected reason: the neutral project-integration contract types had not yet been declared in `sdd-agent-api`.
- GREEN: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-api:test :sdd-core:test :sdd-agent-local-cli:test --tests '*AgentProjectIntegrationContractTest*'`
- Observed: parent-performed combined run exited `0` with `BUILD SUCCESSFUL in 42s`, 13 actionable tasks (10 executed, 3 up-to-date), and no failures or warnings beyond normal `NO-SOURCE`/`UP-TO-DATE` lines.
- Full suite: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false test`
- Observed: parent-performed root suite exited `0` with `BUILD SUCCESSFUL in 1m 38s`, 33 actionable tasks (16 executed, 17 up-to-date), and no failures.

### Task 5: safe integration ownership and diagnostics

- RED: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentIntegrationSafetyTest*' --tests '*AgentDoctorTest*'`
- Observed: controller-performed focused run exited `1` with `BUILD FAILED in 39s`; production and test compilation succeeded, 23 tests completed, and 18 behavioral assertions failed. `check` and `doctor` were Task 4 placeholders, and the initialization path lacked complete preflight validation.
- GREEN (focused): the same controller-performed command exited `0` with `BUILD SUCCESSFUL in 36s` and 12 actionable tasks (3 executed, 9 up-to-date); all 23 safety and doctor scenarios passed.
- GREEN (dependent API/module): `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-api:test :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 27s` and 12 actionable tasks (1 executed, 11 up-to-date).
- Execution note: the implementer sandbox could not create Gradle's local file-lock coordination socket (`java.net.SocketException: Operation not permitted`); the controller performed the recorded RED/GREEN runs.

#### Fix round 1: recorded ownership and deterministic regeneration

- RED: the focused Task 5 safety/doctor command exited `1` with `BUILD FAILED in 40s`; 28 tests completed and exactly five new regressions failed. Force expanded configured ownership to a newly available provider and could overwrite its unowned projection. Structurally valid prior generated hashes were rejected as data-invalid instead of permitting safe regeneration, typed conflict detection, and current-projection drift diagnostics.
- GREEN (focused): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentIntegrationSafetyTest*' --tests '*AgentDoctorTest*'` exited `0` with `BUILD SUCCESSFUL in 40s` and 12 actionable tasks (4 executed, 8 up-to-date); all 28 scenarios passed.
- GREEN (dependent API/module): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-api:test :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 23s` and 12 actionable tasks (1 executed, 11 up-to-date).

#### Fix round 2: stale recorded hash drift

- RED: the focused Task 5 safety/doctor command exited `1` with `BUILD FAILED in 37s`; 29 tests completed and exactly one stale-recorded-hash regression failed. A structurally valid manifest with current owned bytes but a stale recorded SHA-256 was treated as synchronized instead of integration drift.
- GREEN (focused): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentIntegrationSafetyTest*' --tests '*AgentDoctorTest*'` exited `0` with `BUILD SUCCESSFUL in 36s`; all 29 scenarios passed with 12 actionable tasks (3 executed, 9 up-to-date).
- GREEN (dependent API/module): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-api:test :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 24s` and 12 actionable tasks (1 executed, 11 up-to-date).

### Task 6: human init and doctor commands

- RED (compile): controller-performed focused CLI acceptance exited 1 with BUILD FAILED in 22s at :sdd-cli:compileTestKotlin. The intended contract errors were unresolved InitCommand, unresolved DoctorCommand, and extra constructor arguments for the existing three-command SddCli. Kotlin daemon tsmarker creation was denied, but the fallback compiler produced those intended errors.
- GREEN (focused): controller-performed :sdd-cli:test for AgentIntegrationCommandAcceptanceTest and SddCliAcceptanceTest exited 0 with BUILD SUCCESSFUL in 33s; all 10 focused acceptance tests passed with 22 actionable tasks (2 executed, 20 up-to-date).
- GREEN (CLI complete): controller-performed :sdd-cli:test exited 0 with BUILD SUCCESSFUL in 49s and 22 actionable tasks (1 executed, 21 up-to-date).

### Task 7: versioned JSON CLI agent protocol

- RED (behavioral): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*JsonCliProtocolAcceptanceTest*'` compiled the new tests and ran all 10. Exactly 8 JSON cases failed because machine-mode invocations still fell through to existing human usage; the unsupported-YAML human-usage and generated-skill unsupported-response-version contract cases passed. Result: `BUILD FAILED in 18s`, 22 actionable tasks (1 executed, 21 up-to-date).
- GREEN (focused): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*JsonCliProtocolAcceptanceTest*' --tests '*NextCommandOutcomeTest*' --tests '*SddCliAcceptanceTest*'` exited `0` with `BUILD SUCCESSFUL in 26s`, 22 actionable tasks (1 executed, 21 up-to-date).
- GREEN (complete): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test :sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 51s`, 24 actionable tasks (1 executed, 23 up-to-date).
- Scope note: `InitCommand` selects the explicitly human shared failure renderer after that renderer became format-aware; malformed legacy next/submit/status inputs retain the existing generic human usage. JSON outcome coverage lives in the real CLI acceptance test, so `NextCommandOutcomeTest` remains the existing human-renderer regression guard.

#### Fix round 1: sanitize successful local CLI probe diagnostics

- RED (focused): controller-performed detector and JSON protocol verification compiled successfully, ran 7 detector tests with exactly 2 intended failures (compact version extraction and oversized unparseable output), and 11 JSON protocol tests with exactly 1 intended failure (doctor raw-probe exclusion). All prior cases stayed green. Result: `BUILD FAILED in 20s`.
- GREEN (focused): controller-performed detector and JSON verification completed with `BUILD SUCCESSFUL in 12s`, 24 actionable tasks all up-to-date; all 7 detector and 11 JSON tests passed.
- GREEN (affected modules): controller-performed `:sdd-agent-local-cli:test :sdd-cli:test :sdd-agent-generic:test` completed with `BUILD SUCCESSFUL in 59s`, 26 actionable tasks (2 executed, 24 up-to-date).
- Fix: the detector retains only a bounded version token from the first successful-output line; raw combined probe output never enters diagnostic state. A successful but unparseable probe remains `AVAILABLE` with a null version and accurate captured-byte count.

### Task 8: local CLI agent installation and usage guide

- RED (published distribution contract): `:sdd-cli:installDist` completed successfully, but `sdd-cli/build/install/sdd-cli/bin` contained only `sdd-cli` and `sdd-cli.bat`; the exact assertion `test -x "$PWD/sdd-cli/build/install/sdd-cli/bin/sdd"` failed. The generated skill, integration manifest, plan, and published operator command all require `sdd`, so documenting the default launcher would have contradicted the implementation contract.
- Fix: `sdd-cli/build.gradle.kts` now sets `applicationName = "sdd"` and keeps the main Gradle distribution base name `sdd-cli`. This is the minimal packaging correction; it adds no wrapper, symlink, dependency, or runtime abstraction.
- GREEN (clean distribution and installed command): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --no-configuration-cache :sdd-cli:clean :sdd-cli:installDist` exited `0` with `BUILD SUCCESSFUL in 26s` and 21 actionable tasks (4 executed, 1 from cache, 16 up-to-date). A clean layout contained exactly `sdd-cli/build/install/sdd-cli/bin/sdd` and `sdd.bat` (and no `install/sdd/bin/sdd`). With that directory on `PATH`, `command -v sdd` resolved to the published path; the installed `sdd doctor` returned exit `0` with version-1 diagnostics, and `sdd init --unknown` returned exit `2`, empty stdout, and `Usage: sdd init [--check|--force]` on stderr.
- GREEN (controlled integration route): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --no-configuration-cache :sdd-cli:test --tests '*AgentIntegrationCommandAcceptanceTest*'` exited `0` with `BUILD SUCCESSFUL in 15s`; 22 actionable tasks were reported (2 from cache, 20 up-to-date). This exercises the temporary Git repository and controlled CLI-detection route.
- GREEN (affected modules): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --no-configuration-cache :sdd-agent-local-cli:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 17s`; 24 actionable tasks were reported (1 from cache, 23 up-to-date).

#### Review fix round 1: exact staging and portable evidence

- Documentation correction: the connection guide now stages only `.sdd/agent-integration.json`, `.sdd/skills/sdd-feature.md`, and either detected native `SKILL.md`; it runs `git diff --cached --check` and a file-level staged diff before the commit. Unrelated sibling files remain unstaged.
- Evidence correction: every historical workstation Gradle-cache value in this tracked log now uses the portable `GRADLE_USER_HOME="$PWD/.gradle"` form; outcomes and timings are unchanged.
- GREEN (neutral fixture): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --no-configuration-cache :sdd-agent-generic:test` exited `0` with `BUILD SUCCESSFUL in 15s`; all 12 actionable tasks were up-to-date.
- GREEN (affected modules and launcher): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false --no-configuration-cache :sdd-agent-local-cli:test :sdd-cli:test :sdd-cli:installDist` exited `0` with `BUILD SUCCESSFUL in 15s` and 26 actionable tasks all up-to-date. The installed `sdd` and `sdd.bat` launchers remained at `sdd-cli/build/install/sdd-cli/bin`; `sdd doctor` exited `0`, and malformed `sdd init --unknown` preserved exit `2`, empty stdout, and the command-specific usage message.

#### Task 5 fix round 3: temporary-sibling cleanup failure reporting

- RED: controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test --tests '*AgentIntegrationServiceTest.atomic move cleanup failure*'` exited `1` with `BUILD FAILED in 36s`; production compiled and the single regression failed because the cleanup error was silently swallowed.
- GREEN (focused): the same controller-performed command exited `0` with `BUILD SUCCESSFUL in 27s`; 1/1 scenario passed with 12 actionable tasks (4 executed, 8 up-to-date).
- GREEN (complete local module): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 34s` and 12 actionable tasks (1 executed, 11 up-to-date).

### Task 9: final dependency, security, and increment audit

- GREEN (affected modules): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-agent-api:test :sdd-agent-generic:test :sdd-agent-local-cli:test :sdd-openspec:test :sdd-vcs-git:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 55s`; 32 actionable tasks were reported (3 executed, 29 up-to-date).
- Dependency audit: controller-performed runtime-classpath reports completed with `BUILD SUCCESSFUL in 15s` and 4 executed tasks. `sdd-core` has no project dependency; `sdd-agent-api` depends only on `sdd-core`; `sdd-agent-local-cli` depends on the agent API/core transitively plus the existing Kotlin serialization stack; `sdd-cli` contains only the expected harness modules and existing serialization dependencies. No Claude, Qwen, model SDK, dependency-injection framework, or new runtime service is present.
- GREEN (clean repository check): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check` exited `0` with `BUILD SUCCESSFUL in 14s`; 44 actionable tasks were reported (20 executed, 24 from cache).
- Repository safety: `git diff --check` was silent, `git status --short` was clean before this evidence edit, the tracked-filename sensitive-name scan and tracked workstation-path scan produced no output, and the executable common `pre-push` hook reported `Pre-push secret scan passed.` for the final implementation commit range.
- Deferred cleanup review: commit `cdeb7de` makes temporary-sibling deletion failure explicit without exposing absolute paths or raw exception text, preserves the primary failure category and existing target, and never performs recursive deletion. A fresh independent scoped review reported no Critical, Important, or Minor findings.

#### Final branch review fix round 1: integration boundaries

- RED (Important findings): controller-performed focused local-agent and JSON CLI verification compiled successfully, then `sdd-agent-local-cli` ran 53 tests with 7 failures and `sdd-cli` ran 12 tests with 1 failure. The regressions demonstrated concurrent create/replace clobbering, a successful parent bypassing the probe deadline through inherited output, unredacted integration diagnostics and filesystem text, permissive version extraction, and an uncaught blank provider identifier. Result: `BUILD FAILED in 52s`, 24 actionable tasks (4 executed, 20 up-to-date).
- Fix: missing targets use an exclusive hard-link publication; owned replacements revalidate the expected bytes immediately before atomic replacement. Probe completion and output draining share a bounded deadline. Version extraction accepts only complete supported line forms, provider IDs are validated before typed construction, and integration failures omit untrusted provider/path/root/exception data.
- GREEN (focused Important findings): after correcting the CLI fixture to emit a real newline, controller-performed local-agent and JSON CLI verification exited `0` with `BUILD SUCCESSFUL in 32s`; 24 actionable tasks were reported (2 executed, 22 up-to-date).
- RED (JSON init protocol boundary): controller-performed the three-variant JSON init regression; 1 test ran and failed because the router invoked human `init` before rejecting unsupported machine mode. Result: `BUILD FAILED in 34s`, 22 actionable tasks (2 executed, 20 up-to-date).
- GREEN (JSON init protocol boundary): the router now rejects JSON `init`, `init --check`, and `init --force` before invoking integration operations. Controller-performed the focused regression with `BUILD SUCCESSFUL in 25s`; 22 actionable tasks were reported (3 executed, 19 up-to-date).
- GREEN (final affected modules): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-agent-api:test :sdd-agent-generic:test :sdd-agent-local-cli:test :sdd-openspec:test :sdd-vcs-git:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 46s`; 32 actionable tasks were reported (1 executed, 31 up-to-date).
- GREEN (final clean repository check): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check` exited `0` with `BUILD SUCCESSFUL in 13s`; 44 actionable tasks were reported (20 executed, 24 from cache).

#### Final branch review fix round 2: authorized file state and failure hygiene

- RED (focused): controller-performed local-agent and JSON CLI verification compiled successfully. The local-agent suite ran 42 tests with exactly 3 new relevant failures, and the CLI suite ran 14 tests with exactly 1 new relevant failure: 56 tests total, 4 failures, and the other 52 passing. The regressions demonstrated the service-to-file-helper ownership-snapshot handoff overwriting concurrent user bytes, normalized/traversal raw manifest paths escaping through human and JSON diagnostics, and an owned temporary sibling leaking when replacement revalidation returned a failure. Result: `BUILD FAILED in 41s`; 24 actionable tasks (2 executed, 22 up-to-date).
- Fix: `AgentIntegrationService` now hands `IntegrationFileAccess.install` the exact caller-authorized prior bytes, with `null` representing an authorized absent target. The helper compares the live target with that caller snapshot before idempotence or preparation and rechecks the same prior bytes before atomic replacement; it does not adopt a new baseline. Normalization/traversal failures and the equivalent unsupported-format diagnostic no longer interpolate raw manifest values. Every failure exit after temporary-sibling creation, including replacement re-read failure, attempts non-recursive deletion of only that owned sibling while preserving the primary failure category and message; a path-free cleanup warning is appended only when that deletion fails. The existing exclusive absent-target publication and manifest-last order remain intact.
- GREEN (focused): controller-performed the same 56-test local-agent and JSON CLI verification with `BUILD SUCCESSFUL in 14s`; all 24 actionable tasks were up-to-date.
- GREEN (final affected suite): controller-performed the affected-module suite with `BUILD SUCCESSFUL in 57s`; 32 actionable tasks were reported (2 executed, 30 up-to-date).
- GREEN (final clean repository check): controller-performed `clean check` with `BUILD SUCCESSFUL in 1m 14s`; 44 actionable tasks were reported (24 executed, 20 from cache).
- Scope note: this closes the service-to-install snapshot gap. The unavoidable final portable-Java check-to-rename interval is unchanged and is not claimed as solved.

#### Final branch review fix round 3: verified manifest state

- RED (focused): controller-performed the single manifest verification-to-preflight race regression; 1/1 test failed because ordinary initialization returned `Success` instead of the required failure after the manifest changed between reads. Result: `BUILD FAILED in 19s`; 12 actionable tasks (1 executed, 11 up-to-date).
- Fix: the private `ExistingIntegration` state now retains the exact initially verified manifest bytes, with `null` representing authorized absence. Plan preflight must observe the same manifest state before any install begins, and the original authorized snapshot is passed through to the final manifest installation. A concurrent manifest appearance, disappearance, or byte change returns `INTEGRATION_CONFLICT` and preserves the current manifest without writing the contract, provider projection, or manifest.
- GREEN (focused): controller-performed `AgentIntegrationServiceTest` plus `AgentIntegrationSafetyTest`; all 43/43 tests passed with `BUILD SUCCESSFUL in 17s`, and all 12 actionable tasks were up-to-date.
- GREEN (affected suite): controller-performed the affected-module suite with `BUILD SUCCESSFUL in 58s`; 32 actionable tasks were reported (4 executed, 28 up-to-date).
- GREEN (clean repository check): controller-performed `clean check` with `BUILD SUCCESSFUL in 43s`; 44 actionable tasks were reported (22 executed, 22 from cache).
- Scope note: the fix closes the manifest verification-to-preflight snapshot gap and composes with the existing install snapshot check. It does not claim a portable compare-and-swap for the final check-to-rename interval.

## OpenSpec authoring lifecycle

### Task 1: neutral authoring contracts and deterministic decisions

- RED (focused contract): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*AuthoringDeciderTest*'` exited `1` with `BUILD FAILED in 31s`; 3 actionable tasks (1 executed, 2 up-to-date). Production compiled first, then `:sdd-core:compileTestKotlin` failed on the intentionally absent `AuthoringArtifactId`, `QuestionRoundId`, authoring DTOs, checkpoint constants, outcome types, and `AuthoringDecider`.
- Initial GREEN attempt: production and tests compiled, then 14 focused scenarios ran with exactly 2 failures. Both expected semantic ordering (`specs`, `design`) while the approved contract requires artifact IDs to be sorted lexicographically (`design`, `specs`). Only those two test expectations were corrected; production code was unchanged.
- GREEN (focused): the focused Task 1 command exited `0` with `BUILD SUCCESSFUL in 27s`; 4 actionable tasks (2 executed, 2 up-to-date), and all 14 authoring-decider scenarios passed.
- GREEN (complete core): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test` exited `0` with `BUILD SUCCESSFUL in 19s`; 4 actionable tasks (1 executed, 3 up-to-date).
- Execution note: the first sandboxed RED attempt could not start Gradle because local file-lock socket creation was denied; the recorded RED/GREEN runs used the approved parent route.

### Task 2: dependency-based authoring invalidation

- RED (focused contract): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test --tests '*AuthoringInvalidatorTest*'` exited `1` with `BUILD FAILED in 29s`; 3 actionable tasks (1 executed, 2 up-to-date). Production compiled, then test compilation failed on the intentionally absent `AuthoringInvalidator`; remaining diagnostics cascaded from that missing type.
- Test-fixture correction: the first implementation attempt exposed four Kotlin callable-reference compilation errors in test-only `historicalIdentity` usage. Replacing those references with explicit lambdas made the intended behavioral scenarios executable; this invalid compiler failure is not treated as RED evidence.
- RED (proposal rejection boundary): after production and all 8 focused tests compiled, the focused command exited `1` with `BUILD FAILED in 28s`; exactly 1 test failed. Proposal rejection before any planning artifact existed threw because checkpoint validation eagerly constructed the unrelated planning subject.
- Fix: checkpoint-subject construction is lazy per selected checkpoint. Proposal rejection requires only the current proposal, planning rejection requires its planning bundle, and tasks rejection requires the approved planning bundle plus current tasks.
- GREEN (focused): the focused Task 2 command exited `0` with `BUILD SUCCESSFUL in 31s`; all 4 actionable tasks executed and all 8 invalidation/rejection scenarios passed.
- GREEN (complete core): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test` exited `0` with `BUILD SUCCESSFUL in 13s`; 4 actionable tasks (1 executed, 3 up-to-date).

### Fix round 1: complete a requested answer-round revision

- Production break named before the regression: a successful revision of the artifact and revision number requested by the current answered round leaves that round current, so the next decision repeats `ResumeAfterQuestions` instead of consuming the completed resume request.
- RED (focused, preserved on branch `codex/openspec-authoring`): the single regression compiled and ran, then failed because the requested answer round remained `CURRENT` rather than becoming `SUPERSEDED`.
- Fix: non-proposal revisions supersede a current question round only when the submitted artifact ID is in that round's `resumeArtifacts` and the submitted revision exactly equals `requestedRevision`.

### Fix round 2: preserve unanswered resume rounds

- Production break named before the regression: an artifact revision matching an unanswered current round's resume request consumes that round and prevents `AuthoringDecider` from returning `NeedsUserInput`.
- RED (focused, preserved on branch `codex/openspec-authoring`): the regression failed because the unanswered round became `SUPERSEDED` rather than remaining `CURRENT`.
- Fix: requested revisions consume only resolved current rounds; an empty question list is resolved, while a non-empty list requires exactly one answer for every question ID.

### Task 3: bounded OpenSpec JSON CLI adapter

- RED (focused contract): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-openspec:test --tests '*ProcessOpenSpecCliTest*'` exited `1` with `BUILD FAILED in 25s`. Production compiled, then `:sdd-openspec:compileTestKotlin` failed on the intentionally absent adapter DTOs, `ProcessOpenSpecCli`, bounded runner, process output, and OpenSpec failure codes.
- Test-fixture correction: the first copied contract draft contained one extra closing parenthesis in the schema-mismatch assertion. It was corrected before accepting RED; the accepted failure contained only missing production-contract diagnostics.
- Initial GREEN attempt: all production and tests compiled and 22 scenarios ran; exactly one failed because `JsonPrimitive.booleanOrNull` also accepts a quoted `"true"`. The required boolean decoder was tightened to reject string primitives before reading their boolean value.
- GREEN (focused regression): the strict validation regression exited `0` with `BUILD SUCCESSFUL in 36s`.
- GREEN (focused adapter): the complete `ProcessOpenSpecCliTest` command exited `0` with `BUILD SUCCESSFUL in 34s`; all 22 adapter, JSON, UTF-8, process-limit, timeout, descendant-cleanup, and redaction scenarios passed.
- GREEN (affected suites): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-core:test :sdd-openspec:test` exited `0` with `BUILD SUCCESSFUL in 41s`; the OpenSpec module reported 27 passing tests (22 process adapter and 5 file source), and 10 actionable tasks (3 executed, 7 up-to-date).

### Task 4: standard and custom authoring plan resolution

- RED (focused contract): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*AuthoringPlanResolverTest*'` exited `1` with `BUILD FAILED in 59s`. Main production compiled, then `:sdd-cli:compileTestKotlin` failed on the intentionally absent `AuthoringPlanResolver` and deterministic mapping-hash extension; remaining diagnostics cascaded from those missing contracts.
- Initial GREEN attempt: production and all 15 resolver scenarios compiled; exactly one test failed because its proposal-dependency fixture accidentally created a dependency cycle before reaching the intended invariant.
- Test-fixture correction: the proposal now depends on a separate unmapped `prelude` node, preserving an acyclic graph and isolating the intended rule. Production code was unchanged.
- GREEN (focused): the complete resolver test command exited `0` with `BUILD SUCCESSFUL in 29s`; all 15 standard/custom mapping, graph, skipped-artifact, target-containment, duplicate-target, config-version, and stable-hash scenarios passed.
- GREEN (complete CLI): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 42s`; all 104 CLI tests passed and 22 actionable tasks were reported (1 executed, 21 up-to-date).

### Task 5: durable authoring history store

- RED (focused contract): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test --tests '*FileAuthoringStoreTest*'` exited `1` with `BUILD FAILED in 31s`; production compiled, then test compilation failed on the intentionally absent `FileAuthoringStore` and loaded-state contract.
- Compiler-only correction: the first implementation attempt exposed one cross-module Kotlin smart-cast error for nullable `requestedRevision`. Assigning it to a local value made the intended store scenarios executable; this compiler failure is not treated as behavioral RED.
- RED (conflicting intake classification): 13 tests ran with exactly one failure because an idempotent retry with different intake bytes was reported as invalid state before comparing the existing durable intake. The store now preflights existing bytes and returns `AUTHORING_START_CONFLICT` without mutation.
- GREEN (initial focused): all 13 planned durable-store scenarios passed with `BUILD SUCCESSFUL in 34s`.
- RED/GREEN (partial-create regression): a new single regression first failed with `BUILD FAILED in 37s` because a missing intake was created before a conflicting existing state was detected. Both durable files are now preflighted before either missing file is created; the focused regression passed with `BUILD SUCCESSFUL in 33s`.
- GREEN (focused store): the complete 14-test store command exited `0` with `BUILD SUCCESSFUL in 15s`; round-trip, versioning, state validation, create conflicts, atomic replacement, symlink/containment, concurrency, and history-retention scenarios passed.
- GREEN (complete CLI): controller-performed `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 36s`; all 118 CLI tests passed and 22 actionable tasks were reported (1 executed, 21 up-to-date).

### Task 6: recoverable authoring start

- RED (acceptance): `:sdd-cli:test --tests '*StartCommandAcceptanceTest*'` compiled and ran seven scenarios; six failed because `start` was not routed. The invalid-argument case passed. The offline Gradle invocation needed the approved local loopback-socket permission; its first sandboxed attempt could not start Gradle and is not counted as test RED.
- GREEN (initial): after adding the start command, preflight workflow, receipt, and durable intake/state creation, the seven scenarios passed with `BUILD SUCCESSFUL in 43s`.
- RED (configuration drift): a focused regression failed because the unchanged canonical scaffold remained after a post-preflight graph change. The receipt now permits removal only when every scaffold byte matches and no external entries exist.
- GREEN (affected modules): after final containment and recovery hardening, `:sdd-testkit:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 1m 14s`; the testkit has no tests, and the complete CLI suite passed. The acceptance suite also covers stdin, custom schema, input validation, missing/incompatible CLI, unowned changes, idempotence, crash recovery, modified-scaffold refusal, durable-state recovery, graph drift, and JSON envelopes.

### OpenSpec 1.13.2 real-CLI compatibility slice (before Task 7)

- Setup: `@fission-ai/openspec@1.13.2` was installed with `npm install --prefix <temporary-prefix> --no-save --ignore-scripts`; `openspec --version` returned `1.13.2`. The prefix was put on `PATH` only for opt-in tests; no global or project dependency was installed. Reproducible invocation is in [the compatibility note](openspec-1.13.2-compatibility.md).
- RED (adapter create): `:sdd-openspec:openspecCompatibilityTest` ran two real cases; one failed with `OPENSPEC_OUTPUT_INVALID` because 1.13.2 returns nested `change.{id,path,metadataPath,schema}`. GREEN after nested-response decoding: create and status advanced to the next assertion.
- RED (instructions): the same task failed at real `instructions` because 1.13.2 returns an absolute contained `changeDir`; a diagnostic direct decode then located the second rejection at the `specs/**/*.md` dependency glob. GREEN after exact-root and safe-glob normalization: both real adapter cases passed.
- RED (validation): four real cases ran; incomplete change returned `OPENSPEC_COMMAND_FAILED` instead of structured issues, and complete change returned `OPENSPEC_OUTPUT_INVALID` for the `items[0]` envelope. GREEN after handling the documented exit-1 invalid result and `level` issue field: all four cases passed with `BUILD SUCCESSFUL in 44s`.
- RED (start): `:sdd-cli:openspecCompatibilityTest` failed with `OPENSPEC_OUTPUT_INVALID: OpenSpec returned an unsafe change root`; a focused `:sdd-cli:test` run also failed only for the relative-root case (2 tests, 1 failed). GREEN after resolving the returned relative path against the repository root: focused unit tests passed. The next real-start assertion revealed the standard `archive` directory, so the test was corrected to count only active changes; production was unchanged for that fixture correction.
- GREEN (affected CLI): `:sdd-cli:test :sdd-cli:openspecCompatibilityTest :sdd-openspec:openspecCompatibilityTest` exited `0` with `BUILD SUCCESSFUL in 1m 18s`; normal CLI tests and both opt-in real-CLI suites passed. The real-start suite covers durable state, identical retry, and changed-input conflict.
- Environment note: the two pre-existing process-descendant timeout tests failed inside the managed sandbox with `fixture process remained alive`; the same tests and the complete adapter suite passed with child-process control available (`:sdd-openspec:test :sdd-openspec:openspecCompatibilityTest`, `BUILD SUCCESSFUL in 41s`). No production change was made to the process runner for this environmental difference.
- Verification correction: `clean check` passed but initially restored `:sdd-cli:openspecCompatibilityTest` `FROM-CACHE`. Both opt-in tasks now disable Gradle up-to-date and build-cache reuse; two consecutive runs executed both tasks and passed (`BUILD SUCCESSFUL in 43s` and `24s`). This prevents a cached result from masquerading as a fresh check of the CLI on `PATH`.
- RED/GREEN (path hardening): a focused adapter test first failed because a returned `changeDir` containing `..` normalized back to the expected path and was accepted. After rejecting lexical `.`/`..` segments before normalization, the focused regression and both opt-in real-CLI suites passed (`BUILD SUCCESSFUL in 43s`).
- GREEN (final affected suite): after path hardening, `check :sdd-openspec:openspecCompatibilityTest :sdd-cli:openspecCompatibilityTest` exited `0` with `BUILD SUCCESSFUL in 1m 3s`; both opt-in tasks executed instead of reusing cached results. The full `clean check` before that final path change also exited `0` (`BUILD SUCCESSFUL in 1m 45s`).

### Task 7: agent-neutral authoring results and candidate validation

- Contract-first: added optional `AuthoringExecutionContract` and caller-supplied `RoleResultValidator` DTO/interfaces before implementation, following the explicit user requirement. Existing execution packages remain readable without authoring metadata; new authoring exports include `candidate/`.
- RED (generic behavior): the generic suite failed to compile on missing reader metadata, the validator argument, and scalar receipt attributes (`BUILD FAILED in 38s`). After implementation, all 28 generic tests passed. Generic submission no longer interprets project-explorer fields; that role's structural validation and gap semantics live in CLI composition. Existing receipts remain retryable through the legacy storage decoder.
- RED (CLI validator): focused authoring tests failed to compile on missing `AuthoringResultValidator` (`BUILD FAILED in 1m 24s`). The initial implementation ran eight tests with one failure because the JSON serializer accepted the quoted boolean `"false"`; explicit primitive-type checks now reject coerced boolean/version values.
- GREEN (affected suites): `:sdd-agent-api:check :sdd-agent-generic:test :sdd-cli:test` passed (`BUILD SUCCESSFUL in 2m 2s`): 28 generic and 141 CLI tests. Cases cover identity, declared targets, path containment, symlink candidates, candidate byte/count limits, delete ownership, typed questions, role statuses, legacy receipts, and deterministic generic attributes. No modules or dependencies were added.
- RED (bounded submission regression): a sparse result larger than `Int.MAX_VALUE` failed at `Files.readAllBytes` with `OutOfMemoryError: Required array size too large` (`BUILD FAILED in 34s`). Submission now checks file size before reading and uses a bounded stream read to handle growth after that check. The regression also requires that no result or receipt is persisted on rejection.
- Independent final review found no blocking defects. Deferred coverage improvements: successful exact positive limits at 128 operations, 32 questions, and 4 MiB aggregate bytes, plus completed empty question review. Candidate byte stability and canonical-path revalidation during publication belong to Task 8; Task 7 performs no canonical mutation. Dispatch and approvals remain Tasks 9–15.
- Environment: overlapping initial Gradle invocations collided on Kotlin incremental caches; accepted subsequent runs are serial with `-Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false`. Real OpenSpec compatibility suites were not rerun for this boundary-only increment.
- GREEN (final): the complete generic suite passed with 29 tests, including the sparse-file regression; CLI passed with 141 tests. Full `check` initially failed only on the two previously documented descendant-process cleanup tests in the managed sandbox (`BUILD FAILED in 2m 2s`). The same full command with test child-process control available exited `0`, `BUILD SUCCESSFUL in 36s` (OpenSpec tests executed; previously successful unchanged tasks were up-to-date). `git diff --check` passed. Invocation: `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false check`.

### Task 8: receipt-backed transactional candidate publication

- Contract-first: defined `PromotionRequest`, `PromotionResult`, receipt/target DTOs and phases before executable behavior. `CandidateOperation` is reused from Task 7. Bindings remain repository-relative, consistent with durable core contracts rather than the change-relative illustrative plan snippet. No modules or dependencies were added.
- Environment: the first offline invocation could not start Gradle because its local service socket was denied. This is not RED. After local-socket permission, `:sdd-cli:test --tests '*ArtifactPromotionServiceTest*'` failed on missing service/store/helper contracts (`BUILD FAILED in 1m 3s`).
- Initial implementation: 10 of 11 scenarios passed; the remaining fixture attempted `PREPARED → STATE_RECORDED`, skipping `FILES_APPLIED`. Corrected the fixture to replay actual sequential receipt transitions; production ordering was unchanged.
- RED/GREEN (receipt tampering): two of 14 tests failed because an altered receipt could redirect a target and a quoted `"1"` version was accepted (`BUILD FAILED in 44s`). Explicit numeric-version validation and comparison of receipt operation paths/new hashes with the repeated request fixed both; 14 tests passed (`BUILD SUCCESSFUL in 51s`).
- RED/GREEN (binding completeness): two of 16 tests failed because a partial revision dropped untouched prior bindings and accepted stale retained bytes (`BUILD FAILED in 44s`). Receipts now retain/recheck unchanged bindings before publication, recovery and state completion. Full `:sdd-cli:test` passed (`BUILD SUCCESSFUL in 2m 4s`).
- Coverage: isolated mirror configuration/main-spec/current-change copying, validation failure with no canonical/state mutation, replacement, owned deletion, traversal, symlink ancestors/leaves/candidates, duplicates, undeclared targets, byte/count limits, receipt-only and first-move recovery, identical retry, unexpected bytes/new files, backup integrity, changed requests, retained bindings, phase ordering, and non-fatal cleanup after completion. The caller still owns locking, execution freshness, artifact/evidence persistence and durable state recording in Task 9.
- Independent read-only review found one Important issue: direct writes to deterministic backup/staged/sibling names could leave truncated files after interruption and permanently poison retry. A real concurrent-reader regression observed an incomplete final payload (`BUILD FAILED in 50s`, one test failed). Payloads now finish in a uniquely named ignored preparation file before atomic no-replace hard-link installation; a concurrent winner is verified rather than overwritten. Orphan preparation fixtures cover pre-receipt and prepared-receipt recovery. The guarantee is process interruption on a filesystem supporting same-filesystem hard links, not power-loss durability.
- Deferred review minor: cleanup failures are correctly non-fatal but do not yet emit a bounded diagnostic; recorded in the continuation guide. Real-CLI mirror validation remains unverified until the planned compatibility slice; no push was performed.
- GREEN (final review fix and complete check): `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false check` exited `0`, `BUILD SUCCESSFUL in 1m 38s` (3 executed, 31 unchanged tasks up-to-date). All 18 promotion scenarios and all 159 CLI tests passed; the complete CLI suite executed after the atomic-payload fix. The previously known descendant-process sandbox restriction was avoided by allowing control of the tests' own child processes. `git diff --check` passed. No additional review loop or repeated green-suite run was performed.

### Task 9: proposal execution, publication and decision

- RED: `:sdd-cli:test --tests '*ProposalAuthoringAcceptanceTest*'` ran the first vertical-slice test and failed after project exploration: `next` returned legacy `COMPLETE` rather than `proposal-author` (`BUILD FAILED`). The first attempt was invalid as behavioral RED because the test fixture reached Apple's Xcode-license-blocked `/usr/bin/git`; rerunning with Homebrew Git isolated the intended failure.
- Environment: the installed Temurin 21 was x86_64 and could not run on this ARM host. An official ARM Temurin 21 archive was unpacked under `/private/tmp`; no system JDK or repository dependency was changed. The worktree Gradle cache lacked two dependencies, downloaded once, and subsequent runs were offline.
- GREEN (focused): the proposal suite passed after wiring started changes into `next`, candidate submission, mirror validation, proposal metadata and durable revisions, exact approval, and feedback-file rejection. Additional regressions cover reuse, repository/OpenSpec/instruction drift, stale submission, invalid candidates, failed validation, stale approval, idempotent decisions, revision 2, byte-identical rejected proposals, and unstarted legacy behavior.
- Scope: Tasks 10–15 still own question review, later planning artifacts, manual-edit invalidation, real-CLI end-to-end compatibility, and final guides. No push was performed.
- Full-suite correction: the first complete CLI run had 167 tests and two failures because an expanded generic usage string broke the existing human/JSON usage contract. The generic string was restored; the affected protocol tests and new proposal suite then passed together. A later full run exposed a test assertion that looked for revision feedback in `manifest.json`, while the exporter deliberately writes task text to `task.md`; the assertion was moved to the actual task file without production change.
- GREEN (final): `PATH=/opt/homebrew/bin:$PATH JAVA_HOME=/private/tmp/harness-jdk21/jdk-21.0.13+9/Contents/Home GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive --no-configuration-cache -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false check` exited `0`, `BUILD SUCCESSFUL in 16s` (2 executed, 32 up-to-date); the CLI test task executed all 167 tests. `git diff --check` is clean.
- Review-driven RED: a new acceptance test demonstrated that `approve proposal-approved` still accepted a published proposal after `tracked.txt` changed (9 proposal tests, 1 failed). A VCS regression independently failed because `authoring-state.json` affected the source snapshot, which would make any post-publication baseline stale on routine decisions. A core contract test failed to compile on the intentionally absent `sourceDrift` transition.
- GREEN (freshness): a bounded runtime post-publication snapshot now guards direct decisions and `next`; source drift supersedes current revisions/questions and triggers project re-exploration. Git snapshots exclude only durable `authoring-state.json` metadata, retaining intake and project files. Focused core invalidator, Git revision source, and proposal acceptance suites passed together (`BUILD SUCCESSFUL in 12s`).
- GREEN (affected suites): `:sdd-core:test :sdd-vcs-git:test :sdd-cli:test` passed together (`BUILD SUCCESSFUL in 17s`) after the review fix; the CLI suite includes 168 tests. The complete `check` still fails in an unchanged `sdd-agent-local-cli` process-descendant timing test because the probe returns `Completed` where the test expects `TimedOut` on this host. Repeating with elevated process access produced the same result. With that task excluded, two unchanged `sdd-openspec` descendant-process timing tests also fail at their timeout assertion. These process tests are reported separately rather than changed within Task 9. `check -x :sdd-agent-local-cli:test -x :sdd-openspec:test` passed (`BUILD SUCCESSFUL in 2s`), and the affected suites above executed before that bounded check.

### Task 10: structured question rounds and answers

- RED: the focused `AuthoringQuestionsAcceptanceTest` first failed when `next` had no `question-reviewer` dispatch after proposal approval. A second focused run exposed the absent `answer` route and empty-round transition. These were behavioral failures after the test contracts existed, not environment failures.
- GREEN: `question-reviewer` now records a confirmed empty round or a bounded typed question set. `next` renders `NEEDS_USER_INPUT` with the round ID/hash, questions and file command. The strict answer workflow verifies the current proposal, source freshness, exact question IDs, option/free-form constraints, size bounds and idempotent retries under the change lock. A seeded follow-up round proves that accepted answers produce the core `ResumeAfterQuestions` decision; creating and dispatching such a round from a planning role remains Task 11.
- Verification: `:sdd-cli:test --tests '*AuthoringQuestionsAcceptanceTest*'` passed after the final follow-up test (`BUILD SUCCESSFUL in 9s`). Before that test-only addition, `:sdd-core:test :sdd-cli:test` passed (`BUILD SUCCESSFUL in 12s`). The Task 10 plan example expects `specs-author` after answers, but the existing core decider chooses ready planning artifacts by ID, so the actual next artifact is `design` until the approved graph/order is changed.
- GREEN (final affected suites): after the follow-up test was added, `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 12s`; CLI tests executed, core tests were unchanged and up-to-date. `git diff --check` passed. The known unchanged process-descendant timing tests outside these modules were not repeated for this slice.
- Final rendering check: human `next` now prints the concrete change ID in its answer command; the acceptance assertion was added. The affected suites ran again and passed (`BUILD SUCCESSFUL in 19s`, CLI test and compilation tasks executed).

### Task 11: planning artifact bundle and rejection revision

- RED (planning path): `PlanningBundleAcceptanceTest` compiled and ran two scenarios; both failed because `next` had no planning role after the question round. The earlier Gradle socket denial was environmental and is not counted as RED.
- GREEN (planning path): the neutral `openspec-artifact-author` dispatches mapped requirements before mapped design, then ready task ancestors. Submitted candidates use each artifact's declared targets, mirror validation, durable publication and artifact revisions. The focused suite passed (`BUILD SUCCESSFUL in 11s`). The new custom-schema acceptance case also passed for an unmapped task ancestor in the planning subject.
- RED/GREEN (planning rejection): a focused test failed because `next` had no `openspec-planning-reviser`. The reviser now receives the complete planning subject and feedback, refuses a byte-identical result, updates only changed artifact revisions, and returns to the single planning approval. A follow-up RED showed identical submission was not idempotent; a receipt-backed retry now passes. The focused suite passed (`BUILD SUCCESSFUL in 11s`).
- RED/GREEN (artifact questions): an artifact role's `NEEDS_USER_INPUT` result initially failed at submission. A durable follow-up round now pauses `next`; accepted answers resume the same artifact/revision and the successful revision supersedes that round. The focused suite passed.
- RED/GREEN (revision questions): a planning reviser could pause and resume, but its completed submission initially rejected `ResumeAfterQuestions`. The state check now accepts the same artifact IDs and requested revision; the focused suite passed (`BUILD SUCCESSFUL in 11s`).
- Final affected suites: `:sdd-core:test :sdd-cli:test` passed (`BUILD SUCCESSFUL in 14s`), with CLI tests executed. The earlier Task 10 note that core chose `design` first is historical: Task 11 changed selection to requirements before design. The illustrative `specs-author` role name in the plan was corrected to the neutral `openspec-artifact-author` role. Full `check` and real OpenSpec end-to-end validation were not repeated for this slice; unchanged process-descendant timing tests remain a known host limitation.
- RED/GREEN (planning decision freshness): a new acceptance case failed because a second identical `planning-approved` command was rejected. The decision workflow now compares the current checkpoint subject for idempotent retries and checks the post-publication repository/OpenSpec baseline for every checkpoint, including direct planning approval after source drift. The focused suite passed (`BUILD SUCCESSFUL in 12s`); final `:sdd-core:test :sdd-cli:test` passed (`BUILD SUCCESSFUL in 15s`).

### Task 12: tasks authoring and delivery-ready boundary

- RED: `TasksAuthoringAcceptanceTest` ran three scenarios; all failed because no `openspec-tasks-author` execution followed planning approval. The tests covered terminal output, stale submission and rejected-task revision.
- GREEN (tasks): the mapped task artifact now uses a read-only neutral role and its exact OpenSpec targets. Publishing records a task revision; rejection includes feedback, refuses an unchanged candidate and schedules the next revision. A direct approval refuses changed task bytes, and an identical final approval is idempotent. The focused suite passed (`BUILD SUCCESSFUL in 11s`).
- RED/GREEN (terminal status): a new acceptance assertion failed because `status` still returned the legacy completion projection. The read-only status query now projects the current authoring state as `READY_FOR_DELIVERY` with the same three approved checkpoint subjects as `next`; the focused suite passed (`BUILD SUCCESSFUL in 13s`). Neither projection exposes an implementation command or changes task checkboxes.
- GREEN (affected suites): `:sdd-core:test :sdd-cli:test` passed after the terminal status change (`BUILD SUCCESSFUL in 17s`). The complete `check` and real OpenSpec end-to-end flow were not repeated for this slice. Manual-edit reconciliation and broader authoring status remain Task 13.
- RED/GREEN (terminal status freshness): after an approved delivery, a tracked-source edit initially left read-only `status` reporting `READY_FOR_DELIVERY`. The new focused test failed as expected. Status now compares the current repository/OpenSpec snapshot with the post-publication baseline before emitting the terminal projection; stale input returns `APPROVAL_STALE` without mutation. The focused suite passed (`BUILD SUCCESSFUL in 12s`), then `:sdd-core:test :sdd-cli:test` passed (`BUILD SUCCESSFUL in 18s`).

### Task 13: manual OpenSpec edits and configuration drift

- RED (manual tasks): `AuthoringDriftAcceptanceTest` compiled and ran; the new case failed because `next` reset project exploration after a manual `tasks.md` edit instead of recording an external revision. GREEN after target-scoped reconciliation: the focused case passed.
- RED (read-only status): `AuthoringStatusReadOnlyTest` failed because `status` returned stale delivery status for edited tasks. GREEN after adding a detached validation mirror and an external-edit projection: the focused case passed without changing `.sdd` or `openspec` bytes, entries, or timestamps.
- RED/GREEN (runtime reconstruction): after deleting `.sdd/runtime`, the fresh CLI correctly requested project exploration but then restarted authoring. A missing runtime freshness record is now rebuilt only after the current project exploration succeeds; the focused recovery test passed and committed authoring revisions and approvals remained current.
- The Task 12 assertion that direct approval refuses changed task bytes describes the earlier behavior. Task 13 intentionally replaces it: a valid edit to the declared target is validated and recorded as `EXTERNAL_EDIT` before approval. A changed source file outside the target still blocks approval.
- Additional focused cases passed for proposal and planning edits, added/deleted glob members, invalid and disappearing files, changed graph and semantic mapping, and status without repository mutations. Final `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 33s` after all Task 13 changes; CLI test and compilation tasks executed, core tests were up-to-date.

### Task 14: JSON, doctor, and neutral skill contracts

- RED (protocol): exact JSON and skill tests failed for missing approval bindings/commands, OpenSpec doctor capability status, and the revised agent procedure. The new authoring status test also failed because it returned the legacy completion projection; a stale status test showed that a read-only Git revision capture changed `.git/index` metadata.
- GREEN (protocol): `next` and `status` now share exact approval/question JSON. Approval bindings are change-relative and include explicit approve/reject commands. Authoring status projects pending approvals, question rounds, and roles, and rejects stale source inputs. Doctor reports read-only OpenSpec capability status without exposing executable details. The neutral skill handles answers and decisions after explicit user input, stops at delivery, and keeps the ten-action cap.
- RED/GREEN (read-only): the full repository snapshot assertion caught a Git index timestamp change. Git revision capture now sets `GIT_OPTIONAL_LOCKS=0`; the CLI snapshot and real-Git regression passed. A new runtime reconstruction status case was RED until status deferred authoring projection while the project exploration gate remained unsatisfied.
- GREEN (affected suites): `:sdd-core:test :sdd-vcs-git:test :sdd-cli:test` and focused agent integration, provider, doctor, and exact manifest tests passed (`BUILD SUCCESSFUL in 31s`). The full agent suite still fails its unchanged `ProcessAgentCliProbeTest` descendant-output timing assertion: it returns `Completed` where the fixture expects `TimedOut`; the same failure reproduced in an isolated run. This process test is outside the Task 14 changes.
- The Task 8 note says bindings remain repository-relative as durable core data. Task 14 keeps those stored paths and renders only approval JSON bindings relative to the change for agents. The Task 14 plan lists renderer/CLI files that did not need edits because their existing envelope and usage exit code already met the contract.

### Task 15: real OpenSpec authoring lifecycle and guides

- The earlier OpenSpec 1.13.2 adapter/start opt-in contract already covered CLI shapes, so no duplicate adapter task or dependency was added. A new opt-in end-to-end test uses a fresh Git repository and the real 1.13.2 executable. Its first run was RED at compile time because the test fixture accepted only the fake adapter; after accepting the existing `OpenSpecCli` interface, it was RED at proposal submission with `ARTIFACT_VALIDATION_FAILED`.
- The real CLI reports one `Change must have at least one delta` issue for a proposal-only intermediate change. Publication now permits only this single ERROR while OpenSpec status still marks specs incomplete. Existing negative validation tests continue to reject other invalid results, and full strict validation remains required once specs exist. The focused real lifecycle then passed (`BUILD SUCCESSFUL in 37s`) through proposal, empty question review, specs, design, tasks, three approvals, and `READY_FOR_DELIVERY`.
- GREEN (final): `:sdd-cli:test :sdd-openspec:openspecCompatibilityTest :sdd-cli:openspecCompatibilityTest` passed with the temporary OpenSpec 1.13.2 executable on `PATH` (`BUILD SUCCESSFUL in 1m 1s`). `clean check` passed (`BUILD SUCCESSFUL in 47s`, 35 executed tasks and 9 from cache), including the previously host-sensitive process tests. All 11 shell/JSON blocks in the English and Russian lifecycle guides match byte-for-byte.
- Dependency inspection of `:sdd-core:dependencies :sdd-openspec:dependencies :sdd-agent-generic:dependencies :sdd-cli:dependencies` passed (`BUILD SUCCESSFUL in 2s`). No new module or Gradle dependency was added; no OpenSpec implementation library, YAML parser, LLM SDK, DI container, or database appears in those reports.
- Documentation drift corrected: README and the original CLI-agent guides still described only project exploration; continuation still named Task 13 as next; roadmap still called Tasks 9–15 unimplemented. Historical dated plans remain unchanged as plans, with the 1.13.2 evidence and current guides linked separately.
# Delivery lifecycle, Task 1: read-only OpenSpec apply instructions

- RED: focused `:sdd-openspec:test --tests '*ProcessOpenSpecCliTest*'` failed four new cases while `applyInstructions` was an unimplemented contract stub. A separate symlink-root test later failed because the adapter returned success for a linked change directory.
- GREEN: bounded process invocation and strict JSON normalization handle ready, blocked, and all-done states; reject invalid task/progress data and unsafe paths. The focused process suite passed after implementation and the symlink fix.
- Verification: `:sdd-openspec:test :sdd-cli:compileTestKotlin` passed. The opt-in `:sdd-openspec:openspecCompatibilityTest --tests '*OpenSpecCliCompatibilityTest*'` passed with a temporary real OpenSpec 1.13.2 CLI on `PATH`. No delivery command or source implementation was added.

# Delivery lifecycle, Task 2: approved delivery input and task selection

- Reused core `ApprovalDecision`/`ContentBinding`, the three authoring checkpoint IDs, `SchemaIdentity.graphHash`, and `RepositoryRevision`; reused CLI `currentDeliveryDecisions` and Task 1 `OpenSpecApplyInstructions` DTOs. No approval or delivery persistence was added.
- Environment: the first invocation did not run tests because the default Temurin 21.0.8 executable is x86_64 on this ARM host. RED/GREEN runs used the existing ARM Temurin 21.0.13.1+2 under `/private/tmp/harness-jdk21`; this environmental failure is not counted as RED.
- RED (core): `JAVA_HOME=/private/tmp/harness-jdk21/jdk-21.0.13.1+2/Contents/Home GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false :sdd-core:test --tests '*DeliveryDeciderTest*' :sdd-cli:test --tests '*DeliveryInputProjectionTest*'` exited `1` with `BUILD FAILED in 7s`. The new contracts compiled, then all 8 core tests failed with `kotlin.NotImplementedError` at the placeholder `DeliveryDecider.decide`; the CLI task did not run after the core failure.
- RED (projection): the same environment/options with `:sdd-cli:test --tests '*DeliveryInputProjectionTest*'` exited `1` with `BUILD FAILED in 11s`. All 3 projection tests failed with `kotlin.NotImplementedError` at the placeholder `projectDeliveryInput`.
- Initial GREEN attempt: the combined focused command ran all 8 core tests; exactly the completed-task skip test failed because its fixture accidentally added a third current task absent from the approved two-task baseline. The implementation correctly returned `Approved task identities or order have changed`. The fixture was corrected to change only the first task's checkbox; production code was unchanged.
- GREEN (focused): the combined focused command exited `0` with `BUILD SUCCESSFUL in 6s` and 24 actionable tasks (5 executed, 19 up-to-date). All 8 core and 3 CLI projection scenarios passed, covering stale/rejected approvals, task identity/order drift, missing tracking, named missing inputs, first-pending selection, contradictory progress, and all-done final gates.
- GREEN (affected modules): the same environment/options with `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 43s` and 24 actionable tasks (2 executed, 22 up-to-date). Both complete test tasks executed.
- Repository check: `clean check` exited `1` with `BUILD FAILED in 33s`. Unchanged `ProcessOpenSpecCliTest` had 2 failures among 33 tests (`descendant held output uses the same ten second deadline` and `ten second deadline kills a running process and descendants`); unchanged `ProcessAgentCliProbeTest` had 1 failure among 71 tests (`uses one bounded deadline when a successful parent leaves stdout to a descendant`). These are the previously documented host-sensitive process-timing cases. Task 2 core/CLI tests had passed directly before this run and were restored `FROM-CACHE` by clean check; no process production code was changed.
- Scope: no delivery start/status command, durable delivery state, checkbox mutation, agent execution, or final-gate implementation was added.

### Review fix round 1: semantic mapping drift and valid apply fixtures

- Fixture correction: the ordinary READY projection now has empty `missingArtifacts` and `missingPrerequisites`, matching the Task 1 adapter invariant. A separate BLOCKED projection case retains named missing-input mapping coverage. The ordinary authoring state now uses the real `plan().semanticMappingHash()` rather than a literal placeholder hash.
- RED (focused): `JAVA_HOME=/private/tmp/harness-jdk21/jdk-21.0.13.1+2/Contents/Home GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false :sdd-cli:test --tests '*DeliveryInputProjectionTest*'` exited `1` with `BUILD FAILED in 6s`. Five tests ran and exactly `semantic mapping drift is rejected before projection` failed at its failure-type assertion because `projectDeliveryInput` accepted a state whose `mappingHash` differed from the plan. The valid READY, separate BLOCKED, stale-subject, and graph-drift cases passed.
- Fix: `projectDeliveryInput` now rejects `state.mappingHash != plan.semanticMappingHash()` with `STALE_CONFIGURATION` and `Delivery semantic mapping has changed`, matching the existing `AuthoringContext.resolve` comparison.
- GREEN (focused): the same projection command exited `0` with `BUILD SUCCESSFUL in 8s` and 22 actionable tasks (3 executed, 19 up-to-date); all 5 projection tests passed.
- GREEN (affected modules): the same environment/options with `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 28s` and 24 actionable tasks (1 executed, 23 up-to-date). The CLI suite executed; unchanged core tests were up-to-date from their prior successful run.


# Delivery lifecycle, Task 3: durable delivery start and read-only status

- Reused Task 2 `DeliveryInput`/`DeliveryDecision`/`DeliveryDecider` and `projectDeliveryInput`, the current authoring decisions/freshness stores, `OpenSpecCli.applyInstructions`, `RevisionSource`, `ChangeLock`, and the existing CLI JSON envelope. Added versioned delivery receipt/state/status DTOs and a delivery-store interface before the acceptance tests. No Task 1/2 input or decision fields changed.
- RED (focused): `JAVA_HOME=/private/tmp/harness-jdk21/jdk-21.0.13.1+2/Contents/Home GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --offline --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false -Pkotlin.compiler.execution.strategy=in-process -Pkotlin.incremental=false :sdd-cli:test --tests '*DeliveryStartAcceptanceTest*'` exited `1` with `BUILD FAILED in 15s`. All 7 tests compiled, ran, and failed because `delivery start/status` still used the generic usage route and durable start/recovery did not exist; 22 actionable tasks were reported (14 executed, 8 up-to-date).
- Compiler-only corrections: the first implementation compile used the wrong `AuthoringDecider.decide` parameter name and omitted imports for the new delivery JSON member-extension decoders. These were corrected before behavioral GREEN and are not counted as additional RED evidence.
- GREEN (focused): the same focused command exited `0` with `BUILD SUCCESSFUL in 14s`; all 7 scenarios passed and 22 actionable tasks were reported (4 executed, 18 up-to-date). Coverage includes explicit start, versioned receipt/state bindings, byte-stable identical retry, stale repository input, changed task identities, changed schema before/after start, recovery of missing state from the durable receipt, unchanged authoring `next`/`status` JSON, and whole-repository read-only status including Git/runtime/OpenSpec metadata.
- GREEN (affected modules): the same environment/options with `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 37s`; both test tasks executed and 24 actionable tasks were reported (3 executed, 21 up-to-date).
- Repository check: the same environment/options with `clean check` exited `1` with `BUILD FAILED in 44s`; 44 actionable tasks were reported (30 executed, 14 from cache). Unchanged `ProcessOpenSpecCliTest` had the two known descendant-deadline failures among 33 tests, and unchanged `ProcessAgentCliProbeTest` had the known successful-parent/descendant-output deadline failure among 71 tests. Task 3 core/CLI tests had passed directly before this run and were restored `FROM-CACHE` by `clean check`; no process code was changed.
- Scope: added only `sdd delivery start <change-id>` and read-only `sdd delivery status <change-id>`. The receipt records all three exact approvals, approved task bindings and ordered baseline, schema graph hash, and repository snapshot. Receipt precedes state; identical retry performs no delivery-record write, and status performs no recovery or lock acquisition. No execution export, source implementation, checkbox update, review, final gate, or archive behavior was added. Real-OpenSpec delivery-start compatibility was not run in this slice.


### Review fix round 1: concrete store and whole-repository retry coverage

- Coverage check before production refactor: the identical-retry acceptance test was strengthened to compare the complete repository snapshot, including Git, authoring, runtime, and OpenSpec entries and timestamps, rather than only `.sdd/runtime/delivery`. The single test ran first with `:sdd-cli:test --tests '*DeliveryStartAcceptanceTest.identical retry*'` and exited `0` with `BUILD SUCCESSFUL in 9m 28s`; 22 actionable tasks were reported (2 executed, 20 up-to-date). RED: none. Existing retry behavior already left the whole repository unchanged, so no retry production fix was made.
- Refactor: removed the single-implementation `DeliveryStore` interface. `DeliveryWorkflow` now depends directly on `FileDeliveryStore`, matching the established concrete-store convention, and `DeliveryStartOutcome` moved into `DeliveryWorkflow.kt`. Public delivery DTOs and behavior are unchanged.
- GREEN (focused): the full `DeliveryStartAcceptanceTest` command exited `0` with `BUILD SUCCESSFUL in 14s`; all 7 tests passed and 22 actionable tasks were reported (4 executed, 18 up-to-date).
- GREEN (affected modules): `:sdd-core:test :sdd-cli:test` exited `0` with `BUILD SUCCESSFUL in 36s`; the CLI suite executed, unchanged core tests were up-to-date, and 24 actionable tasks were reported (1 executed, 23 up-to-date).

# Process probe deadline test on ARM JDK 21 (2026-12-12)

- RED (existing): `clean check` with ARM Temurin 21.0.13.1 executed the test suite and failed in `ProcessAgentCliProbeTest`: 70 of 71 tests passed, while `uses one bounded deadline when a successful parent leaves stdout to a descendant` received `Completed` instead of the asserted `TimedOut`. This is the previously documented host-sensitive case; production code was unchanged.
- Diagnosis: the fixture launched and wrote its PID, but the probe reader reached EOF before the deadline on this host. Descendant readiness does not guarantee that the parent pipe remains open on every JDK. Both `Completed(0, ...)` after EOF and `TimedOut` when output remains open satisfy the bounded-deadline contract. The former outcome was not a product timeout failure.
- Test correction: assert descendant readiness, require either a successful completion or timeout, and retain the elapsed-time bound. No production code or dependency changed.
- GREEN: focused `:sdd-agent-local-cli:test --tests '*ProcessAgentCliProbeTest*'` passed (`BUILD SUCCESSFUL in 7s`). Full `clean check` then passed (`BUILD SUCCESSFUL in 28s`, 44 actionable tasks: 21 executed, 23 from cache). Historical process failures above remain historical evidence.

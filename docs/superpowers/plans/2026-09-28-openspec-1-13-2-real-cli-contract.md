# OpenSpec 1.13.2 Real-CLI Contract Implementation Plan

- Status: approved and executed 2026-09-28; [verification evidence](../../development/openspec-1.13.2-compatibility.md)

> **Required skill:** Use `superpowers:executing-plans` to implement this plan task by task. Apply `superpowers:test-driven-development` to each behavior change and `superpowers:verification-before-completion` before claiming success.

**Goal:** Before authoring Task 7, prove that the existing OpenSpec adapter and `sdd start` work with the actual OpenSpec CLI 1.13.2; repair only incompatibilities demonstrated by a failing test.

**Architecture:** Keep `OpenSpecCli` as the existing boundary. Add opt-in, tagged contract tests that launch a pinned real CLI in isolated temporary repositories. The ordinary test suite remains offline and deterministic. No new module, version-specific adapter, runtime dependency, or automatic OpenSpec installation.

**Tech Stack:** Kotlin/JVM 21, Gradle, JUnit Platform, Node.js, `@fission-ai/openspec@1.13.2` installed in a temporary npm prefix.

**Spec:** [Approved authoring lifecycle design](../specs/2026-09-11-openspec-authoring-lifecycle-design.md); [agreed roadmap](../../roadmap.md), stage 1. This plan extracts the real-CLI portion of [authoring Task 15](2026-09-12-openspec-authoring-lifecycle.md) and moves it before Task 7. The historical plan and RED/GREEN record remain intact.

## Global constraints

- Run the pinned CLI from a temporary npm prefix on `PATH`; do not install globally or add it as a project dependency. Assert the executable's reported version before running contract tests. If installation is unavailable, report the test as **not run**, never green.
- Test against actual CLI output. Fake-runner tests remain useful unit tests but cannot establish 1.13.2 compatibility. Capture minimal, redacted JSON evidence for the contract; never commit machine paths, credentials, or full environment dumps.
- Use a fresh temporary project per scenario. Do not run `openspec new change` against this repository. Keep test-created changes within their fixture roots and clean them up through JUnit temporary-directory lifecycle.
- Preserve the current public DTOs and interfaces unless a real incompatibility demands a minimal change. Do not implement Task 7, 1.9.x compatibility, experimental `work`, delivery lifecycle, or CLM in this slice.
- For each production change: write the smallest failing test, run it and record RED, implement narrowly, then rerun to GREEN. A test that passes on the existing code is evidence of compatibility, not a reason to manufacture a failure.
- Before any later push, inspect the exact staged diff and scan it for secrets and tokens. This plan does not authorize a push.

## Review focus

1. Capability discovery and JSON parsing on 1.13.2: `schemas`, `new change`, `status`, `instructions`, and `validate` must match the normalized DTO contract without relying on undocumented fields.
2. Paths and identities: a CLI-returned relative `changeRoot` must resolve inside the fixture repository, while traversal, symlinks, and identity mismatch remain rejected.
3. Failure semantics: malformed/nonzero CLI responses must remain typed and redacted; a validation finding is not silently reported as success.
4. `sdd start`: preflight must not leave extra changes; successful start, same-input retry, and changed-input conflict must preserve existing state guarantees.
5. Test ergonomics: ordinary `test` needs no Node/OpenSpec; the opt-in task must fail clearly if 1.13.2 is missing or is the wrong version.

## Task 1: establish the real adapter contract

**Files:** Modify `sdd-openspec/build.gradle.kts`; create `sdd-openspec/src/test/kotlin/dev/sdd/harness/openspec/OpenSpecCliCompatibilityTest.kt`; modify `ProcessOpenSpecCli.kt` and `OpenSpecCliJson.kt` only for test-proven defects.

1. Add a JUnit tag `openspec-compatibility`, exclude it from the module's normal `test`, and register `openspecCompatibilityTest` that runs only the tag. Use the existing JUnit Platform setup; do not add a test library unless compilation proves it necessary.
2. Write an opt-in fixture that verifies `openspec --version` identifies 1.13.2 and creates a temporary OpenSpec project. Assert `ProcessOpenSpecCli.capabilities()` and `schemas()` expose the expected spec-driven schema. Run the tagged task and retain its failing result (RED) if the adapter contract fails; distinguish a missing CLI from a product defect.
3. Extend that fixture to call `createChange`, `status`, and `instructions` for proposal, design, and tasks. Assert change identity, schema identity, contained change root, artifact graph, and generated/dependency paths against the real JSON. Run RED for each genuine mismatch before adjusting the decoder or process call; rerun GREEN.
4. Exercise `validate` with (a) an incomplete change and (b) a valid spec-driven change whose proposal, design, tasks, and spec delta satisfy 1.13.2's rules. Assert structured result and issue handling, not prose output. Use the official 1.13.2 schema as the fixture authority; if the expected valid fixture differs from assumptions, inspect `openspec instructions` and correct the fixture rather than weakening the assertion.
5. Verify the existing adapter unit tests and both normal and opt-in module test tasks. Record exact CLI version, commands, RED/GREEN outcomes, and any observed JSON shape in a short compatibility note under `docs/`.

## Task 2: prove the actual `sdd start` path

**Files:** Modify `sdd-cli/build.gradle.kts`; create `sdd-cli/src/test/kotlin/dev/sdd/harness/cli/StartOpenSpecCompatibilityTest.kt`; modify `sdd-cli/src/main/kotlin/dev/sdd/harness/cli/application/StartWorkflow.kt` only if a real test demonstrates a defect.

1. Add the same opt-in tag/task pattern to `sdd-cli`; keep normal `test` offline. Construct `StartCommand` or the CLI entry point using `ProcessOpenSpecCli` against a new temporary repository and a minimal goal. Reuse the approved start contract and existing test fixture conventions.
2. Assert successful start creates exactly one canonical OpenSpec change, `openspec/changes/<id>/.openspec.yaml`, `.sdd/changes/<id>/intake.md`, and readable authoring state with the expected schema and goal binding. Check no preflight change remains. Run the tagged test and record RED before any production edit. The relative-root comparison in `StartWorkflow.validateCreated` is a likely failure hypothesis, not permission to edit before a failing test.
3. If that failure appears, normalize a relative returned path against the repository root while retaining canonical-path containment and symlink checks. Add focused unit cases for relative accepted, absolute accepted, and escaping path rejected; run each RED/GREEN cycle.
4. In the same real-CLI fixture, repeat identical start and assert idempotent recovery; change the goal or schema and assert typed conflict without mutating existing files. Keep these assertions independent of unstable CLI prose.
5. Run `:sdd-cli:test`, `:sdd-cli:openspecCompatibilityTest`, and the adapter's opt-in task. Note any difference between direct adapter behavior and complete workflow behavior.

## Task 3: reconcile evidence and the authoring sequence

**Files:** Update the new compatibility note, `docs/roadmap.md`, and the authoring plan only with a small forward-pointing note if necessary. Update README only if the test invocation needs a user-facing entry point.

1. Summarize the tested 1.13.2 command/JSON contract, tested failure modes, exact test command, and any bounded unsupported behavior. Mark Task 15's real-CLI check as performed earlier by this slice; retain its remaining guide/release work and preserve prior text as history.
2. Run the ordinary relevant test suite plus both opt-in compatibility tasks from the pinned CLI environment. Check `git diff --check`, then inspect the changed-file list and diff for accidental fixture data or secrets. Do not call the slice complete if a real-CLI task was skipped.
3. Confirm the next actionable authoring item is Task 7. Stop and request review before expanding scope to later roadmap stages.

## Execution handoff

Review this plan before implementation. Once accepted, execute Tasks 1–3 in this worktree with explicit RED/GREEN evidence. If actual OpenSpec 1.13.2 behavior invalidates a design assumption, document the observed contract and seek a narrow spec decision before changing public API or workflow semantics.

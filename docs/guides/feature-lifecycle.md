# Feature authoring with the SDD harness

English | [Русский](feature-lifecycle.ru.md)

The harness coordinates a change from a reviewed goal through project exploration, proposal, questions, requirements, design, tasks, and three explicit decisions. The current end state is `READY_FOR_DELIVERY`. Source implementation, automated review, OpenSpec apply, and archive are outside this workflow.

## Install and connect

Use JDK 21, Git, Node.js 20.19.0 or newer, and OpenSpec CLI **1.13.2** for this verified example. OpenSpec 2.3.0 is published, but no 2.x release has passed this harness's real-CLI suite. For npm-based OpenSpec 2.x installation, use Node.js 22.20.0 or newer. Check the [version note](../development/openspec-version-and-project-findings.md) before changing the CLI. Install at least one supported local agent CLI, Claude Code or Qwen Code, using its official instructions. Their authentication stays with the agent, never in the repository.

From the harness checkout:

```bash
npm install --global @fission-ai/openspec@1.13.2
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
openspec --version
```

Then, from the target Git repository root:

```bash
sdd init
sdd init --check
sdd doctor
sdd --format json doctor
```

`sdd init` creates a neutral procedure in `.sdd/skills/sdd-feature.md` and small native projections for detected Claude Code and Qwen Code clients. `doctor` checks agent integration and OpenSpec capabilities without creating a change. Review generated files before committing them; see the [connection guide](install-and-connect-cli-agents.md) for its exact file list and safe regeneration procedure. Run the commands below from the target repository root with the harness binary on `PATH`.

## Start a feature

Write and review `feature-goal.md` with the desired behavior and constraints. Choose a unique change ID, here `add-cache`.

```bash
sdd start add-cache --goal-file feature-goal.md
sdd status add-cache
sdd --format json next add-cache
```

`start` asks OpenSpec to create the canonical change and records the goal in `.sdd/changes/add-cache/intake.md`. An identical retry is safe; changed goal or schema bytes are a conflict. The first `READY` role is `project-explorer`. Its execution package is under the returned `executionDirectory`; read `task.md`, `manifest.json`, `output.schema.json`, and the supplied context before doing any work. The project explorer reads the repository and returns structured context with no unresolved `userIntentGaps` to satisfy the gate.

For a connected CLI agent, launch `claude` or `qwen` at the target repository root and invoke `/sdd-feature add-cache`. The neutral skill runs JSON doctor/status/next, respects the execution manifest and normal client permission prompts, and processes at most ten `next` outcomes per invocation. It must stop for explicit user answers and decisions.

## Draft, inspect, and decide

`next` returns `READY` with `executionId`, `roleId`, `executionDirectory`, and `resultCandidate`. The role writes draft OpenSpec bytes **only** below that execution's `candidate/` directory, then writes the structured result JSON at `resultCandidate`. The manifest limits readable inputs and writable outputs. For a proposal, a completed result has this shape; substitute the returned execution ID:

```json
{"formatVersion":1,"executionId":"<execution-id>","status":"COMPLETED","artifactIds":["proposal"],"operations":[{"type":"WRITE","path":"proposal.md","candidate":"candidate/proposal.md"}],"questions":[],"summary":"Draft proposal"}
```

```bash
sdd --format json submit <execution-id> <result-candidate>
sdd --format json next add-cache
```

`submit` checks candidate ownership, bounded sizes, OpenSpec validation, and input freshness before publishing canonical files. Do not write directly to `openspec/changes/add-cache/`. A successful submission can still leave a blocked gate; inspect the next outcome rather than assuming progress. Before specs exist, OpenSpec 1.13.2 reports the single expected “no delta” finding for an otherwise valid partial change; the harness permits only that finding at this stage. Once specs exist, full change validation must succeed.

After the proposal is published, `next` returns `APPROVAL_REQUIRED` with the checkpoint, change-relative file bindings and hashes, plus exact approve/reject commands. Show the draft and bindings to the user. Only the user's explicit decision permits either command:

```bash
sdd approve add-cache proposal-approved
sdd reject add-cache proposal-approved --feedback-file feedback.md
```

Rejection feedback must be nonempty. A rejection creates a new revision request; the next role must change the draft bytes. The same rule applies at each checkpoint.

## Questions and answers

After proposal approval, `question-reviewer` returns either `COMPLETED` with no questions or `NEEDS_USER_INPUT` with typed questions. Other artifact authors may also pause for questions. `next` supplies `roundId`, `roundHash`, the complete ordered question list, and answer schema version 1. Present every question and wait for the user's answers. Write one answer for every question, using the values returned by `next`:

```json
{"formatVersion":1,"roundId":"<round-id>","roundHash":"<round-hash>","answers":[{"questionId":"<question-id>","value":"<user-answer>"}]}
```

```bash
sdd answer add-cache --file answers.json
sdd --format json next add-cache
```

Keep `answers.json` outside the repository or in ignored `.sdd/runtime/`; adding it as a tracked source change can invalidate the current execution. An identical retry is safe. Missing answers, a stale round hash, or changed answers are rejected. The harness resumes the paused role when appropriate.

## Requirements, design, and tasks

The neutral `openspec-artifact-author` follows the current OpenSpec schema graph. For the checked `spec-driven` schema, requirements (`specs/<capability>/spec.md`) precede `design.md`; the harness then asks for `planning-approved`. Read each execution's declared targets and dependencies instead of assuming a fixed filename for custom schemas. Requirements must contain real delta requirements and scenarios so OpenSpec validation can pass.

```bash
sdd --format json next add-cache
sdd approve add-cache planning-approved
sdd reject add-cache planning-approved --feedback-file feedback.md
```

Planning rejection dispatches one `openspec-planning-reviser` for the rejected bundle. It may keep unchanged bindings but must revise at least one target. After planning approval, `openspec-tasks-author` drafts `tasks.md`; the user inspects and decides:

```bash
sdd --format json next add-cache
sdd approve add-cache tasks-approved
sdd reject add-cache tasks-approved --feedback-file feedback.md
```

After tasks approval, `next` and `status` report `READY_FOR_DELIVERY` with the three approved checkpoint bindings. Task checkboxes remain unchecked. The harness does not run implementation, tests for the feature, source review, OpenSpec apply, or archive.

A separate early delivery slice can be started explicitly with `sdd delivery start <change-id>` and inspected with read-only `sdd delivery status <change-id>`. These commands bind the current approvals and ordered tasks to a versioned local receipt; they do not execute a task or change the authoring skill's stopping point. See the [delivery plan](../superpowers/plans/2026-11-29-delivery-lifecycle.md) for the remaining gates.

## Edits, drift, and interrupted runs

Use `sdd --format json status add-cache` for read-only inspection. A valid manual edit to a declared OpenSpec target can be reconciled by `next` or the decision command as an external revision. Invalid, missing, or unexpected files remain conflicts. A source edit outside the change, or a changed schema graph/configuration, invalidates the current execution or approval; follow the fresh `next` outcome after resolving the change. Never edit `.sdd/runtime/` by hand.

If interrupted before submission, invoke `next` again; it reuses a still-fresh execution. If interrupted during publication, retry the **same** `submit` with the same execution ID and result bytes. The receipt resumes from the first incomplete step. A fresh clone without runtime freshness data may require project exploration again before authoring continues.

After upgrading the harness or a CLI, run `sdd init --check` and `sdd doctor`. Review any integration drift before regeneration, and rerun the opt-in compatibility tasks against the exact OpenSpec executable on `PATH`:

```bash
./gradlew :sdd-openspec:openspecCompatibilityTest :sdd-cli:openspecCompatibilityTest
```

The normal test suite does not run those real-CLI tasks. Their passing result proves the checked OpenSpec 1.13.2 adapter/start and lifecycle contract, including the final delivery boundary; it does not prove another OpenSpec version or an implementation/review workflow.

# Install and Connect Local CLI Agents

English | [Русский](install-and-connect-cli-agents.ru.md)

This guide connects the SDD harness to Claude Code and/or Qwen Code in one Git repository. The agent stays in control of its own process and permissions; it invokes `sdd`, while the harness remains the authority for workflow state, gates, evidence, and completion.

## Prerequisites

- JDK 21
- Git
- OpenSpec CLI 1.13.2 for the verified harness workflow (the npm installation of this baseline needs Node.js 20.19.0+). OpenSpec 2.3.0 is published but has not passed this harness's real-CLI checks; its npm installation needs Node.js 22.20.0+. See the [version note](../development/openspec-version-and-project-findings.md).
- Claude Code and/or Qwen Code, installed and authenticated through their official process

Use only the vendor documentation for installation and sign-in. Do not place credentials in the repository or generated integration files.

- [Claude Code terminal installation](https://code.claude.com/docs/en/terminal-guide)
- [Claude Code login](https://code.claude.com/docs/en/quickstart)
- [Qwen Code installation](https://qwenlm.github.io/qwen-code-docs/en/users/quickstart/)
- [Qwen Code authentication](https://qwenlm.github.io/qwen-code-docs/en/users/configuration/auth/)

## Install the harness from source

From a clean harness checkout, build and install its local distribution. The `PATH` export applies to the current shell; add an equivalent shell configuration only if that is appropriate for your machine.

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd doctor
```

The distribution supplies `sdd` (and `sdd.bat` on Windows) in `sdd-cli/build/install/sdd-cli/bin`. `sdd doctor` is read-only. Before a repository is connected it reports the missing integration and recommends `sdd init`; it can also report whether the `sdd` command is visible on `PATH` and whether each supported local CLI is available.

## Connect a target repository

Run the following at the root of the repository to connect. `sdd init` detects the installed `claude` and `qwen` commands; at least one supported CLI must be available. If neither is detected, finish that CLI's official installation/authentication and run the command again.

```bash
cd /absolute/path/to/target-repository
git diff --cached --name-only
sdd init
git diff -- .sdd .claude .qwen
sdd init --check
sdd doctor
git add .sdd/agent-integration.json .sdd/skills/sdd-feature.md
if test -f .claude/skills/sdd-feature/SKILL.md; then
  git add .claude/skills/sdd-feature/SKILL.md
fi
if test -f .qwen/skills/sdd-feature/SKILL.md; then
  git add .qwen/skills/sdd-feature/SKILL.md
fi
git diff --cached --check
git diff --cached --name-only
git diff --cached
git commit -m "chore: connect OpenSpec SDD harness"
```

Before running `sdd init`, inspect the complete staged filename list. If it has any output, stop and resolve or review that existing staged work before continuing. After the exact owned-file adds, inspect the complete unscoped staged filename list and diff. They must contain exactly `.sdd/agent-integration.json`, `.sdd/skills/sdd-feature.md`, and only the native `SKILL.md` files that actually exist; stop rather than commit if any other path appears. `git diff --cached --check` verifies staged whitespace, while the complete unscoped diff verifies staged content. The exact adds leave unrelated `.sdd`, `.claude`, and `.qwen` sibling settings unstaged. A successful `sdd init --check` means the generated integration is synchronized and does not write files. `sdd doctor` is also read-only: it describes provider detection, integration drift, and a suggested corrective command.

The committed integration consists of:

```text
.sdd/
  agent-integration.json
  skills/
    sdd-feature.md

.claude/
  skills/
    sdd-feature/
      SKILL.md

.qwen/
  skills/
    sdd-feature/
      SKILL.md
```

`.sdd/agent-integration.json` is the version-1 ownership manifest. It records the generator metadata, the neutral contract, detected-provider projections, and SHA-256 hashes; it contains no credentials, environment values, absolute executable paths, or local CLI versions. `.sdd/skills/sdd-feature.md` is the complete vendor-neutral `/sdd-feature` procedure. Each native `SKILL.md` is a small generated projection that identifies its provider and contract hash, then tells its client to load that neutral procedure. Only the detected providers are generated, so one or both native directories may be absent.

## Run from Claude Code

At the target repository root:

```text
claude
/sdd-feature <change-id>
```

## Run from Qwen Code

At the target repository root:

```text
qwen
/sdd-feature <change-id>
```

`<change-id>` must identify an existing, contained directory under `openspec/changes/`. Start a new feature with `sdd start <change-id> --goal-file <reviewed-goal-file>` before invoking the skill. The supported authoring flow reaches `READY_FOR_DELIVERY` after proposal, questions, requirements, design, tasks, and three explicit decisions. See the [complete feature guide](feature-lifecycle.md); source implementation and review remain outside this workflow.

## What the skill does

The skill uses the versioned machine protocol rather than parsing human-oriented output:

```text
sdd --format json doctor
sdd --format json status <change-id>
sdd --format json next <change-id>
sdd --format json submit <execution-id> <result-candidate>
sdd --format json answer <change-id> --file <answers-file>
sdd --format json approve <change-id> <checkpoint>
sdd --format json reject <change-id> <checkpoint> --feedback-file <path>
```

Each response is one UTF-8 JSON object on standard output with `formatVersion: 1`, a command name, and either `ok: true` plus an outcome or `ok: false` plus a typed failure. Successful commands exit `0`, domain failures exit `1`, and invalid command shape exits `2`. The response version is part of the contract: the skill stops if it receives an unsupported response format version.

For a `READY` outcome, `next` supplies a repository-relative execution directory, execution ID, role ID, and result candidate. The skill reads that execution package, verifies its manifest and output schema, works under the manifest's permissions, writes draft artifacts only below its `candidate/` directory and the result JSON at the returned result candidate, then submits it. It never infers completion from a model response.

After every submission it asks `next` again. It counts `next` outcomes and processes at most ten actions in one `/sdd-feature` invocation. At that limit it stops cleanly and prints the exact continuation command:

```text
/sdd-feature <change-id>
```

It presents questions and exact approval bindings, waits for the user's explicit answer or decision, then uses `answer`, `approve`, or `reject` as directed. It stops at `READY_FOR_DELIVERY`, a conflict or permission failure, stale/invalid/corrupt inputs, an unsupported response format, or the ten-action limit. It does not run apply or edit source files.

An accepted `submit` can still report a blocked gate. That is a durable, successful submission (exit `0`), not workflow advancement: an artifact is recorded, no positive evidence is created, and the action remains incomplete. Ask `next` again and follow the returned outcome. Normally it is `READY` and makes a new attempt; exit `1` from `next` is reserved for genuine blocked or no-action-available outcomes.

## Permissions and safety

Neither generated skill pre-approves client tools or weakens Claude Code or Qwen Code permission prompts. Keep normal client approvals enabled, inspect the execution manifest's permissions, and approve only the requested scope. The skill must not directly edit the integration manifest, native skills, workflow definitions, runtime state, evidence, or OpenSpec artifacts unless an execution manifest explicitly permits it.

## Recover an interrupted run

Start with read-only inspection:

```bash
sdd --format json status <change-id>
sdd --format json doctor
```

If interruption occurred before submission and the active package still matches the current repository and OpenSpec inputs, rerunning `/sdd-feature <change-id>` causes `next` to reuse that execution. If interruption occurred while submitting, rerun the same `sdd --format json submit <execution-id> <result-candidate>` command; identical durable records resume at the first missing record rather than duplicating them. Then run the skill again. Do not hand-edit `.sdd/runtime`, artifacts, evidence, or state files to recover. If inputs changed, the harness may reject stale input or create a fresh attempt; follow its typed outcome.

## Upgrade, regenerate, and resolve drift safely

After upgrading the harness, inspect the integration before changing it:

```bash
sdd init --check
sdd doctor
git diff -- .sdd .claude .qwen
```

For an unmodified, structurally valid prior integration, run `sdd init` to regenerate the compiled projections and then repeat `sdd init --check`. If it reports a conflict or drift, preserve the local bytes, review the manifest and diff, and decide whether the generated content or a deliberate local change should win. `sdd init --force` is a repair tool, not a routine upgrade command: it can replace only files in the valid manifest's recorded ownership plan, rejects symlink escapes, preserves neighboring files, and never deletes integration files. Review its diff and commit only the intended repair.

`sdd init --check` and `sdd doctor` do not create directories, locks, temporary files, or timestamps. A missing/changed generated file is drift; malformed or unsupported manifest metadata is a typed data failure. Both conditions require inspection rather than manual repair of generated ownership data.

## Troubleshooting

- **No supported local CLI:** install and authenticate Claude Code or Qwen Code through the official links above, open a new shell if needed, and rerun `sdd init`.
- **Provider is configured but missing:** the committed skill remains valid for teammates; install that provider locally if you need to invoke it. `sdd init --check` remains read-only.
- **Drift or conflict:** run `sdd init --check`, `sdd doctor`, and `git diff -- .sdd .claude .qwen`; follow the safe regeneration procedure above rather than using `--force` reflexively.
- **Permission denied:** report the denied scope and wait for the appropriate user decision. Do not broaden permissions yourself.
- **Malformed runtime state or result:** stop and retain the typed failure. Inspect with `status` and recover by rerunning the same safe command only when its inputs are still valid.

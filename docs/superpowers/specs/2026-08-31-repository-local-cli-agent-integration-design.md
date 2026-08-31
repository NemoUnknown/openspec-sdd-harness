# Repository-Local CLI Agent Integration Design

- Status: Approved
- Date: 2026-08-31
- Scope: first increment of the full OpenSpec feature lifecycle

## Context

The harness currently exports vendor-neutral execution packages and accepts structured results through `sdd submit`. It deliberately does not launch an LLM. Claude Code, Qwen Code, and future CLI agents can already participate manually, but the repository does not install native agent instructions, expose a stable machine-readable CLI protocol, or verify that generated integration files remain synchronized.

This increment adds repository-local integration for agent-driven execution. The CLI agent remains the controlling process and invokes the harness. The harness remains the only authority for workflow state, gates, evidence, and action completion.

The larger feature lifecycle is split into three independently testable increments:

1. repository-local CLI integration foundation, specified here;
2. OpenSpec authoring lifecycle: proposal, questions, design, and tasks;
3. delivery lifecycle: implementation, review, correction loops, and final gates.

Documentation grows with those increments. It must never present a planned lifecycle stage as implemented behavior.

## Goals

- Install a single repository-local `/sdd-feature <change-id>` skill for every detected supported CLI agent.
- Support Claude Code and Qwen Code without importing either SDK or exposing either vendor to core or workflow modules.
- Generate all agent-specific files deterministically from one neutral contract and keep the contract plus projections in Git.
- Add a versioned JSON output mode so an agent can drive `doctor`, `status`, `next`, and `submit` without parsing human prose.
- Detect integration drift without changing repository bytes.
- Make installation, regeneration, diagnosis, and the currently supported workflow usable from a fresh checkout.
- Preserve the existing human CLI output and exit-code contract.

## Non-Goals

- The harness does not launch, resume, or supervise Claude or Qwen processes.
- This increment does not implement proposal, questions, design, tasks, implementation, or review stages.
- It does not add a declarative third-party provider DSL, plugin loader, MCP server, LLM SDK, or model API.
- It does not install the `sdd` executable into a user directory automatically.
- It does not store agent credentials, environment variables, absolute executable paths, or local CLI versions in committed files.
- It does not delete integration files automatically.
- It does not pre-approve Claude or Qwen tools or weaken their normal permission prompts.

## Architectural Decision

Add a concrete `sdd-agent-local-cli` module. Keep neutral project-integration contracts in `sdd-agent-api`; keep Claude/Qwen detection and rendering in the new concrete module; keep parsing, presentation, and application composition in `sdd-cli`.

Do not reuse `AgentAdapter.execute`. That interface represents harness-driven execution, while this increment is explicitly agent-driven. Mixing repository installation into execution adapters would give one interface two unrelated responsibilities.

The resulting dependency direction is:

```text
sdd-cli --> sdd-agent-local-cli --> sdd-agent-api --> sdd-core
   |                                      ^
   +--> sdd-agent-generic ----------------+
   +--> sdd-openspec
   +--> sdd-vcs-git
```

`sdd-core`, workflows, OpenSpec adapters, and VCS adapters never reference Claude, Qwen, native skill paths, or agent detection.

## Repository Layout

After initializing a repository with both supported agents, the committed layout is:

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

`.sdd/skills/sdd-feature.md` is the complete vendor-neutral procedure. Native `SKILL.md` files contain only supported frontmatter, a generated ownership marker, the neutral contract hash, and an instruction to load and follow the neutral contract with the supplied `change-id`.

Both Claude Code and Qwen Code officially support version-controlled project skills at these locations. Claude Code recommends `.claude/skills/<skill-name>/SKILL.md`; Qwen Code uses `.qwen/skills/<skill-name>/SKILL.md`. Both expose skills as slash commands. See [Claude Code skills](https://code.claude.com/docs/en/slash-commands) and [Qwen Code skills](https://github.com/QwenLM/qwen-code/blob/main/docs/users/features/skills.md).

## Neutral Integration Contracts

`sdd-agent-api` adds focused contracts with named consumers in `sdd-agent-local-cli`:

```kotlin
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

The implementation plan may split these declarations into smaller files, but it must preserve their responsibilities:

- a provider declares trusted executable candidates and version arguments;
- detection is performed by the installer, not by arbitrary provider shell text;
- rendering is deterministic and has no filesystem side effects;
- the installer validates and writes every returned relative path.

Claude and Qwen providers are compiled, trusted Kotlin implementations. Adding another agent in this V1 model requires another provider implementation and tests. A repository-defined provider descriptor is deliberately deferred.

## CLI Surface

Add these human commands:

```text
sdd init
sdd init --check
sdd init --force
sdd doctor
```

Add a global machine-output selector while preserving existing human routes:

```text
sdd --format json doctor
sdd --format json status <change-id>
sdd --format json next <change-id>
sdd --format json submit <execution-id> <result-file>
```

Human output remains the default. Existing `next`, `submit`, and `status` wording and exit codes must not change.

Machine mode writes exactly one UTF-8 JSON document to stdout. Expected domain failures are JSON documents too and keep a nonzero exit code. Usage errors keep exit code `2`; successful commands keep exit code `0`; expected domain failures keep exit code `1`. Unexpected process failures are not converted into success-shaped output.

Every machine response uses a versioned envelope:

```json
{
  "formatVersion": 1,
  "command": "next",
  "ok": true,
  "outcome": {
    "type": "READY",
    "changeId": "sample-change",
    "executionId": "exec-0001",
    "roleId": "project-explorer",
    "executionDirectory": ".sdd/runtime/executions/exec-0001",
    "resultCandidate": ".sdd/runtime/outbox/exec-0001.json",
    "reused": false
  }
}
```

Expected failures use the same envelope shape:

```json
{
  "formatVersion": 1,
  "command": "next",
  "ok": false,
  "failure": {
    "code": "CHANGE_NOT_FOUND",
    "message": "Change 'sample-change' was not found"
  }
}
```

The JSON contract uses repository-relative normalized paths. It never serializes the local installation path of `sdd`, `claude`, or `qwen`.

## Agent-Driven Data Flow

The `/sdd-feature <change-id>` skill follows this loop:

1. Require one valid `change-id`.
2. Run JSON `doctor`, then JSON `status`.
3. Run JSON `next`.
4. For a `READY` outcome, read only the returned execution package: `task.md`, `manifest.json`, `output.schema.json`, and its copied context.
5. Verify that the execution ID, output contract, and permission data agree before performing the role.
6. Perform the role under the agent's normal tool-approval model and the logical permissions in the manifest.
7. Write the result candidate only to the repository-relative path returned by the harness.
8. Run JSON `submit`.
9. Ask the harness for the next action instead of inferring workflow advancement from model output.
10. Stop at completion or an explicit stop condition.

One skill invocation may process at most ten actions. The committed integration manifest contains this limit. The skill stops cleanly at the limit and prints the exact command needed to continue.

The action limit is a guard in the agent procedure, not a replacement for deterministic harness gates. Workflow state remains safe even if an agent stops early or ignores the loop.

## Stop Conditions

The skill must stop without attempting a workaround when it observes:

- `NEEDS_USER_INPUT`: present the questions and wait for the user's answer;
- an approval action: present the subject and wait for explicit approval;
- `SPEC_CONFLICT` or `DESIGN_CONFLICT`: explain the durable conflict;
- `PERMISSION_ERROR`: report the denied scope;
- stale execution input, invalid JSON, corrupt runtime state, or an immutable-record conflict;
- an unsupported response format version;
- the ten-action invocation limit;
- workflow completion.

An accepted-but-blocked submission is not workflow completion. The skill asks the harness for the next action and obeys the returned outcome.

The skill may not modify `.sdd/agent-integration.json`, generated native skills, workflow definitions, runtime state, evidence, or OpenSpec artifacts unless a future execution manifest explicitly grants the relevant operation. It may not run `sdd init --force`.

## Detection

Detection is deterministic and shell-free:

1. Parse the current `PATH` into directories.
2. Search for exact provider executable names (`claude` and `qwen` in V1).
3. Normalize and validate a regular executable file.
4. Run the provider's fixed `--version` probe with `ProcessBuilder`.
5. Enforce a five-second timeout and bounded stdout/stderr capture.

Detection results distinguish:

- available and version-readable;
- available but version probe failed;
- configured but missing locally;
- available but not configured;
- unsupported because no provider executable exists.

Absolute executable paths and local versions are diagnostic output only. They are never written into generated repository files.

Tests inject PATH entries and a process runner. They do not require a real Claude or Qwen installation.

## Manifest

`.sdd/agent-integration.json` uses `formatVersion: 1` and contains only portable data:

```json
{
  "formatVersion": 1,
  "generatorVersion": "1",
  "command": "sdd",
  "maxActionsPerInvocation": 10,
  "contract": {
    "path": ".sdd/skills/sdd-feature.md",
    "sha256": "<lowercase-sha256>"
  },
  "providers": [
    {
      "id": "claude-code",
      "projectionVersion": "1",
      "files": [
        {
          "path": ".claude/skills/sdd-feature/SKILL.md",
          "sha256": "<lowercase-sha256>"
        }
      ]
    }
  ]
}
```

Providers and file entries are sorted by stable ID and normalized path. Hashes cover exact generated bytes. Unknown manifest versions fail without mutation.

The first `sdd init` configures all detected supported agents. A later `sdd init` preserves configured providers and may add newly detected providers. A provider missing on one developer's machine remains configured because another contributor may use it. V1 does not automatically remove providers or files.

## Installation and Drift Rules

Before writing, the installer computes and validates the complete installation plan. Every path must be relative, normalized, contained beneath the real repository root, and free of symlink escapes.

Writes use complete temporary siblings followed by atomic replacement where supported. The manifest is written last. A crash before the manifest write leaves detectable drift and can be repaired by a later explicit `sdd init`.

File behavior is:

- missing target: create it;
- byte-identical target: idempotent success;
- owned generated target matching its prior recorded hash: update to the new deterministic projection;
- modified owned target or unrelated target at the same path: `INTEGRATION_CONFLICT`;
- `sdd init --force`: replace only the exact contract and provider files declared by the computed plan;
- neighboring files and directories are never removed or rewritten.

`sdd init --check` is strictly read-only. It must not create `.sdd`, `.claude`, `.qwen`, locks, temporary files, or parent directories, and it must not change timestamps. It reports missing files, byte drift, hash mismatch, unsupported versions, and unsafe paths with a nonzero exit code.

## Doctor

`sdd doctor` is read-only and reports:

- harness and integration format versions;
- whether `sdd` is the executable being invoked from PATH;
- configured provider IDs;
- detected executable and version status;
- missing or newly available providers;
- contract and projection drift;
- the next safe corrective command.

Human output is concise. JSON doctor output uses the common response envelope and stable symbolic statuses.

## Error Model

Add stable failure codes only where callers need to distinguish recovery:

- `NO_SUPPORTED_AGENT_FOUND`;
- `AGENT_DETECTION_FAILED`;
- `INTEGRATION_CONFLICT`;
- `INTEGRATION_DRIFT`;
- `INTEGRATION_DATA_INVALID`.

Filesystem failures continue to use `IO_FAILURE`; invalid runtime identifiers continue to use `INVALID_IDENTIFIER`. Error messages may include repository-relative paths but not command environment values, credentials, captured process output that may contain secrets, or absolute executable paths in committed artifacts.

## Security Boundaries

- No shell interpolation is used for detection or version probes.
- Providers supply compiled executable names and argument lists, not repository-authored commands.
- Every generated path is contained and symlink-checked before mutation.
- Native skill files contain Markdown only. They do not bundle executable scripts.
- Skills do not grant agent tools or bypass the agent's permission system.
- Generated files contain no environment variables, tokens, credentials, home paths, or executable paths.
- Process output is size-limited and used for diagnostics only.
- `--force` never broadens the owned-file set and never deletes unrelated content.
- The repository's pre-push secret guard remains mandatory before every push.

## Testing Policy

All production behavior follows confirmed RED, minimal GREEN, and affected-suite verification. Tests prefer real temporary repositories and files. Fake process behavior is limited to PATH lookup, version success/failure, timeout, and bounded output because invoking installed third-party CLIs would make tests machine-dependent.

Required coverage:

1. fake PATH containing Claude creates the manifest, neutral contract, and only the Claude projection;
2. fake PATH containing Claude and Qwen creates both projections in stable order;
3. repeated init is byte-identical and does not rewrite unchanged files;
4. `init --check` changes no filesystem entry or timestamp;
5. modified generated content, unrelated target files, traversal, and symlink escapes are rejected;
6. `--force` repairs only computed owned files and preserves neighbors;
7. no supported executable produces `NO_SUPPORTED_AGENT_FOUND` without creating repository files;
8. failed, slow, and oversized version probes are typed and bounded;
9. doctor distinguishes configured, available, missing, and available-but-unconfigured states;
10. existing human command output remains compatible;
11. JSON output has contract tests for success, domain failure, and usage error;
12. native skill snapshots contain the command loop, stop conditions, action limit, and prohibition on bypassing the harness;
13. complete dependency and build verification adds no LLM SDK, DI container, framework, or new runtime service;
14. a secret scan runs before every pushed commit.

## Documentation Deliverables

Create `docs/guides/install-and-connect-cli-agents.md` with an executable path from a fresh machine to the currently supported agent-driven workflow:

1. install JDK 21 and Git;
2. build the harness distribution with the checked-in Gradle wrapper;
3. place the `sdd` launcher in the user's PATH;
4. run `sdd init` in a target repository;
5. review and commit the generated files;
6. run `sdd init --check` and `sdd doctor`;
7. start Claude Code or Qwen Code at the repository root;
8. run `/sdd-feature <change-id>`;
9. inspect status, recover from interruption, regenerate after a harness update, and resolve drift safely;
10. troubleshoot missing CLIs, permissions, unsupported versions, and malformed runtime data.

Update `README.md` and `docs/development/continuation.md` with links and the exact supported lifecycle boundary.

Create the structure for `docs/guides/feature-lifecycle.md` only when increment 2 begins. After increment 2 it documents proposal through tasks. After increment 3 it becomes the complete installation-to-review tutorial requested for the full feature lifecycle. No section may describe an unimplemented stage as available.

## Acceptance Criteria

1. `sdd-agent-local-cli` exists and dependency direction remains acyclic.
2. Claude and Qwen integration providers implement the same neutral API.
3. `sdd init` installs all detected supported project skills without vendor logic in core or workflows.
4. Generated common and native skill files are deterministic, committed, and verifiable with `sdd init --check`.
5. `sdd doctor` is read-only and provides actionable human and JSON diagnostics.
6. Claude and Qwen can invoke the same `/sdd-feature <change-id>` procedure from their native project-skill locations.
7. JSON `doctor`, `status`, `next`, and `submit` responses are versioned and machine-readable while existing human output remains compatible.
8. Drift, path escape, symlink escape, collision, unsupported versions, and detection failure are typed and non-mutating.
9. No generated or persisted integration file contains a secret, absolute executable path, local version, or environment value.
10. The installation and connection guide can be followed without chat history or an IDE.
11. Focused RED/GREEN evidence and a complete clean build are recorded.
12. The full lifecycle remains explicitly split into the approved later OpenSpec and delivery increments.

## Continuation Boundary

After this specification is implemented and verified, the next design covers the OpenSpec authoring lifecycle: proposal, questions, design, tasks, approval gates, durable artifacts, and the JSON outcomes needed by the same `/sdd-feature` skill. The final design then covers implementation and review. Neither later design may introduce vendor-specific workflow logic.

# OpenSpec CLI 1.13.2: real-contract evidence

Status: adapter and `sdd start` contract verified against OpenSpec CLI 1.13.2 on 2026-09-28; the complete authoring flow through `READY_FOR_DELIVERY` was verified on 2026-11-29. This does not establish compatibility with 1.9.x or any other CLI version.

The opt-in suite uses `@fission-ai/openspec@1.13.2` from a temporary npm prefix on `PATH` and fresh temporary repositories. The normal Gradle `test` task excludes its `openspec-compatibility` tag. Both opt-in tasks disable up-to-date and build-cache reuse so an earlier run cannot certify a different executable. The CLI version check returned `1.13.2`; no executable location or machine-specific JSON is committed here.

## Observed command contract

| Command | Observed 1.13.2 shape | Harness normalization |
|---|---|---|
| `schemas --json` | Array with `name`, `artifacts` | `OpenSpecSchema` |
| `new change <id> --schema spec-driven --json` | `change.{id,path,metadataPath,schema}`, `root.path` | Checked contained change root and `CreatedOpenSpecChange` |
| `status --change <id> --json` | `changeName`, `schemaName`, `artifacts` with `requires` and status | `OpenSpecChangeStatus` |
| `instructions <artifact> --change <id> --json` | Absolute `changeDir`, relative `outputPath`, dependency paths that may be globs | Contained `OpenSpecInstructions`; a safe glob remains a pattern in `dependencyFiles` |
| `validate <id> --type change --strict --json` | `items[0]` with `id`, `type`, `valid`, and issues using `level`; invalid change exits 1 | `OpenSpecValidation`, including structured invalid findings |
| `instructions apply --change <id> --json` | `state`, ordered `tasks`, `progress`, and context paths; missing arrays are absent for ready state | `OpenSpecApplyInstructions` with strict state/progress checks and contained paths |

The apply-instructions compatibility case passed against real OpenSpec 1.13.2 for blocked, ready, and all-done states. This is read-only adapter evidence; harness delivery execution and archive are still unimplemented.

The adapter test observed RED for the old flat create response, absolute instructions change directory, a glob dependency, and both validation response shapes before narrow changes made the four real-CLI cases GREEN. The exact Gradle XML reports and scratch logs are local, ignored test evidence; no absolute fixture paths are needed in this document.

To reproduce without a global installation, install the pinned npm package to a fresh temporary prefix and run:

```bash
cli_prefix=$(mktemp -d)
npm install --prefix "$cli_prefix" --no-save --ignore-scripts @fission-ai/openspec@1.13.2
PATH="$cli_prefix/node_modules/.bin:$PATH" openspec --version
PATH="$cli_prefix/node_modules/.bin:$PATH" ./gradlew :sdd-openspec:openspecCompatibilityTest
```

The real `sdd start` acceptance test exercises preflight, one canonical change, `.openspec.yaml`, intake and state creation, identical retry, and changed-goal/schema conflict without rewriting durable files. The CLI also creates an empty `openspec/changes/archive` directory; that is not a second active change. A missing CLI, skipped tagged test, or different version is **not** compatibility evidence.

Run both opt-in tasks after putting the pinned executable on `PATH`:

```bash
PATH="$cli_prefix/node_modules/.bin:$PATH" ./gradlew \
  :sdd-openspec:openspecCompatibilityTest :sdd-cli:openspecCompatibilityTest
```

Observed verification: the four adapter tests and two real-start tests passed, and `:sdd-cli:test` passed. The complete `:sdd-openspec:test` passed when run with permission to control child processes. OpenSpec was never installed globally. The test commands are opt-in because the ordinary suite must remain offline and not require Node.

The two existing process-tree timeout tests fail under this task's sandbox because their child-process liveness assertions remain true after termination. The same two tests passed in an unsandboxed diagnostic run. This is recorded as a verification-environment constraint, not a product fix or a reason to disable them.

The added opt-in CLI test uses a fresh Git repository and the real OpenSpec 1.13.2 executable. It runs `start`, project exploration, proposal publication and approval, empty question review, specs and design publication, planning approval, tasks publication and approval, then checks `READY_FOR_DELIVERY` with unchecked task boxes. This caught a real partial-change mismatch: `openspec validate --type change --strict --json` reports its single “Change must have at least one delta” error before specs exist. The harness now permits only that specific finding while OpenSpec status still marks specs incomplete. Once a spec file exists, full strict validation must pass; all other findings continue to block publication.

Unsupported: 1.9.x and other CLI versions, custom or experimental OpenSpec schemas, `openspec/work`, implementation, source review, apply, and archive. The full lifecycle test exercises the no-questions branch; typed question and answer branches remain covered by deterministic CLI acceptance tests.

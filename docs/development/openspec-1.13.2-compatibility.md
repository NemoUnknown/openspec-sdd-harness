# OpenSpec CLI 1.13.2: real-contract evidence

Status: adapter and `sdd start` contract verified against OpenSpec CLI 1.13.2 on 2026-09-28. This does not establish compatibility with 1.9.x or any other CLI version.

The opt-in suite uses `@fission-ai/openspec@1.13.2` from a temporary npm prefix on `PATH` and fresh temporary repositories. The normal Gradle `test` task excludes its `openspec-compatibility` tag. Both opt-in tasks disable up-to-date and build-cache reuse so an earlier run cannot certify a different executable. The CLI version check returned `1.13.2`; no executable location or machine-specific JSON is committed here.

## Observed command contract

| Command | Observed 1.13.2 shape | Harness normalization |
|---|---|---|
| `schemas --json` | Array with `name`, `artifacts` | `OpenSpecSchema` |
| `new change <id> --schema spec-driven --json` | `change.{id,path,metadataPath,schema}`, `root.path` | Checked contained change root and `CreatedOpenSpecChange` |
| `status --change <id> --json` | `changeName`, `schemaName`, `artifacts` with `requires` and status | `OpenSpecChangeStatus` |
| `instructions <artifact> --change <id> --json` | Absolute `changeDir`, relative `outputPath`, dependency paths that may be globs | Contained `OpenSpecInstructions`; a safe glob remains a pattern in `dependencyFiles` |
| `validate <id> --type change --strict --json` | `items[0]` with `id`, `type`, `valid`, and issues using `level`; invalid change exits 1 | `OpenSpecValidation`, including structured invalid findings |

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

Unsupported in this slice: 1.9.x compatibility, custom or experimental OpenSpec schemas, `openspec/work`, and the authoring steps after `sdd start`. Continue with Task 7 of the approved authoring plan next.

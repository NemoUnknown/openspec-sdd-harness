# Continuation Guide

## Prerequisites

- JDK 21
- Git
- Network access to Maven Central on the first build

Use the checked-in Gradle wrapper. IntelliJ IDEA is optional; no step depends on an IDE or chat history.

## Start a fresh session

1. Read the architecture, ADR, and implementation plan linked from `README.md`.
2. Run `git status --short --branch` and preserve unrelated changes.
3. Run `GRADLE_USER_HOME="$PWD/.gradle" ./gradlew --no-daemon --non-interactive -Dorg.gradle.vfs.watch=false clean check`.
4. Continue from the first unchecked plan item or create a new approved spec for the next vertical slice.

Repository-owned files override remembered chat context.

## Modules

- `sdd-core`: IDs, failures, workflow decisions, revision contracts.
- `sdd-agent-api`: role, permission, execution-package, and adapter contracts.
- `sdd-agent-generic`: atomic package export and structured submission.
- `sdd-openspec`: safe OpenSpec change-file boundary.
- `sdd-vcs-git`: Git revision and changed-path evidence.
- `sdd-profile-api`: profile and discovery contracts.
- `sdd-profile-java-spring`: deterministic Java/Spring evidence discovery.
- `sdd-cli`: argument routing and concrete composition.
- `sdd-testkit`: real repository fixtures and deterministic test support.

## Runtime layout

```text
.sdd/runtime/executions/<execution-id>/
  task.md
  manifest.json
  output.schema.json
  context/
  result.json
  submission.json
```

Runtime content is ignored by Git. Durable design, decisions, plans, and RED/GREEN evidence remain versioned.

## First-increment evidence map

1. Multi-module wrapper build: `clean check` and `projects`.
2. Nine requested modules: `settings.gradle.kts` and `projects`.
3. Neutral core/API dependency direction: dependency reports.
4. `next` package creation: `SddCliAcceptanceTest.next creates a generic project explorer execution`.
5. Stable manifest fields and hashes: `GenericExecutionExporterTest`.
6. Path and symlink containment: OpenSpec and generic exporter security tests.
7. Matching structured submission: `GenericSubmissionServiceTest` and CLI acceptance test.
8. Mismatch and invalid status rejection: generic submission tests.
9. Idempotent identical submission: generic submission idempotency test.
10. Observed RED history: `docs/development/red-green-log.md`.
11. No forbidden frameworks or SDKs: dependency reports.
12. Fresh-session continuation: this guide and repository-owned design documents.


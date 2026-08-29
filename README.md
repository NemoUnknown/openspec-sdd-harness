# SDD Harness

Agent-agnostic Kotlin/JVM workflow harness around OpenSpec. The current vertical slice drives a repository-local `project-exploration` workflow from a reproducible execution package through artifact registration, gate evidence, persisted completion, and read-only status reporting.

## Build and run

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
sdd-cli/build/install/sdd-cli/bin/sdd next <change-id>
sdd-cli/build/install/sdd-cli/bin/sdd submit <execution-id> <result.json>
sdd-cli/build/install/sdd-cli/bin/sdd status <change-id>
```

## Project memory

- [Architecture](docs/superpowers/specs/2026-08-28-agent-agnostic-openspec-sdd-harness-design.md)
- [ADR](docs/architecture/adr/0001-hybrid-agent-agnostic-harness.md)
- [Artifact/evidence/gate state design](docs/superpowers/specs/2026-08-28-artifact-evidence-gate-state-design.md)
- [Artifact/evidence/gate state implementation plan](docs/superpowers/plans/2026-08-28-artifact-evidence-gate-state.md)
- [First-increment implementation plan](docs/superpowers/plans/2026-08-28-agent-agnostic-openspec-sdd-harness.md)
- [Continuation guide](docs/development/continuation.md)
- [RED/GREEN evidence](docs/development/red-green-log.md)

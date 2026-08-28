# SDD Harness

Agent-agnostic Kotlin/JVM workflow harness around OpenSpec. The first vertical slice exports a reproducible `project-explorer` execution package and accepts a structured result.

## Build and run

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
sdd-cli/build/install/sdd-cli/bin/sdd next <change-id>
sdd-cli/build/install/sdd-cli/bin/sdd submit <execution-id> <result.json>
```

## Project memory

- [Architecture](docs/superpowers/specs/2026-08-28-agent-agnostic-openspec-sdd-harness-design.md)
- [ADR](docs/architecture/adr/0001-hybrid-agent-agnostic-harness.md)
- [Implementation plan](docs/superpowers/plans/2026-08-28-agent-agnostic-openspec-sdd-harness.md)
- [Continuation guide](docs/development/continuation.md)
- [RED/GREEN evidence](docs/development/red-green-log.md)


# SDD Harness

Agent-agnostic Kotlin/JVM workflow harness around OpenSpec. The current vertical slice drives a repository-local `project-exploration` workflow from a reproducible execution package through artifact registration, gate evidence, persisted completion, and read-only status reporting.

## Build and run

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd init
sdd init --check
sdd doctor
sdd next <change-id>
sdd submit <execution-id> <result.json>
sdd status <change-id>
```

For a fresh-machine installation, safe synchronization, supported Claude Code/Qwen Code project skills, and the current workflow boundary, see [Install and Connect Local CLI Agents](docs/guides/install-and-connect-cli-agents.md) ([Русская версия](docs/guides/install-and-connect-cli-agents.ru.md)).

## Project memory

- [Roadmap развития (контракт 1.13.2 проверен, дальнейшие этапы — проект)](docs/roadmap.md)
- [Architecture](docs/superpowers/specs/2026-08-28-agent-agnostic-openspec-sdd-harness-design.md)
- [ADR](docs/architecture/adr/0001-hybrid-agent-agnostic-harness.md)
- [Artifact/evidence/gate state design](docs/superpowers/specs/2026-08-28-artifact-evidence-gate-state-design.md)
- [Artifact/evidence/gate state implementation plan](docs/superpowers/plans/2026-08-28-artifact-evidence-gate-state.md)
- [First-increment implementation plan](docs/superpowers/plans/2026-08-28-agent-agnostic-openspec-sdd-harness.md)
- [Repository-local CLI agent integration design](docs/superpowers/specs/2026-08-31-repository-local-cli-agent-integration-design.md)
- [Repository-local CLI agent integration plan](docs/superpowers/plans/2026-09-01-repository-local-cli-agent-integration.md)
- [Local CLI agent guide](docs/guides/install-and-connect-cli-agents.md)
- [Инструкция по подключению локальных CLI-агентов](docs/guides/install-and-connect-cli-agents.ru.md)
- [Continuation guide](docs/development/continuation.md)
- [RED/GREEN evidence](docs/development/red-green-log.md)

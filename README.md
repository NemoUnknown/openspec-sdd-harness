# SDD Harness

Agent-agnostic Kotlin/JVM workflow harness around OpenSpec. The authoring lifecycle takes a reviewed feature goal through project exploration, proposal, questions, requirements, design, tasks, and three explicit approvals. It stops at `READY_FOR_DELIVERY`. A separate delivery start and read-only status are available; implementation, review, apply, and archive are not yet implemented.

## Build and run

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd init
sdd init --check
sdd doctor
sdd start <change-id> --goal-file feature-goal.md
sdd next <change-id>
sdd submit <execution-id> <result.json>
sdd approve <change-id> <checkpoint>
sdd reject <change-id> <checkpoint> --feedback-file feedback.md
sdd answer <change-id> --file answers.json
sdd status <change-id>
sdd delivery start <change-id>
sdd delivery status <change-id>
```

For installation and Claude Code/Qwen Code project skills, see [Install and Connect Local CLI Agents](docs/guides/install-and-connect-cli-agents.md) ([Русская версия](docs/guides/install-and-connect-cli-agents.ru.md)). For the complete supported feature flow, see [Feature authoring](docs/guides/feature-lifecycle.md) ([Русская версия](docs/guides/feature-lifecycle.ru.md)). As of 2026-12-12, OpenSpec 2.3.0 is published; the harness's last verified real-CLI baseline remains 1.13.2. See the [version and project findings](docs/development/openspec-version-and-project-findings.md) before upgrading.

For project development with Kimi Code CLI as implementer and Codex as independent reviewer, see [Kimi development handoff](docs/development/kimi-development-handoff.md). Kimi is not currently a built-in `sdd init` provider.

## Project memory

- [Roadmap развития (контракт 1.13.2 проверен, дальнейшие этапы — проект)](docs/roadmap.md)
- [OpenSpec version and project findings](docs/development/openspec-version-and-project-findings.md)
- [Architecture](docs/superpowers/specs/2026-08-28-agent-agnostic-openspec-sdd-harness-design.md)
- [ADR](docs/architecture/adr/0001-hybrid-agent-agnostic-harness.md)
- [Artifact/evidence/gate state design](docs/superpowers/specs/2026-08-28-artifact-evidence-gate-state-design.md)
- [Artifact/evidence/gate state implementation plan](docs/superpowers/plans/2026-08-28-artifact-evidence-gate-state.md)
- [First-increment implementation plan](docs/superpowers/plans/2026-08-28-agent-agnostic-openspec-sdd-harness.md)
- [Repository-local CLI agent integration design](docs/superpowers/specs/2026-08-31-repository-local-cli-agent-integration-design.md)
- [Repository-local CLI agent integration plan](docs/superpowers/plans/2026-09-01-repository-local-cli-agent-integration.md)
- [OpenSpec authoring lifecycle design](docs/superpowers/specs/2026-09-11-openspec-authoring-lifecycle-design.md)
- [OpenSpec authoring lifecycle implementation plan](docs/superpowers/plans/2026-09-12-openspec-authoring-lifecycle.md)
- [Delivery lifecycle design](docs/superpowers/specs/2026-11-29-delivery-lifecycle-design.md)
- [Delivery lifecycle implementation plan](docs/superpowers/plans/2026-11-29-delivery-lifecycle.md)
- [Kimi development handoff](docs/development/kimi-development-handoff.md)
- [Local CLI agent guide](docs/guides/install-and-connect-cli-agents.md)
- [Инструкция по подключению локальных CLI-агентов](docs/guides/install-and-connect-cli-agents.ru.md)
- [Feature authoring guide](docs/guides/feature-lifecycle.md)
- [Инструкция по циклу разработки feature](docs/guides/feature-lifecycle.ru.md)
- [Continuation guide](docs/development/continuation.md)
- [RED/GREEN evidence](docs/development/red-green-log.md)

# ADR 0001: Use a Hybrid Agent-Agnostic Harness Architecture

- Status: Accepted
- Date: 2026-08-28

## Context

The harness must coordinate OpenSpec-based development across agents with different filesystem, shell, structured-output, and tool-calling capabilities. Workflow safety cannot depend on a particular prompt format, chat history, or vendor hook system. Project-specific conventions must remain versioned with the project.

## Decision

Use a standalone Kotlin/JVM engine with repository-owned OpenSpec artifacts and SDD policies. Keep deterministic workflow decisions in the engine, role instructions and schemas in files, and vendor integration behind `sdd-agent-api`. Make the non-executing generic adapter the first supported adapter.

OpenSpec is integrated through its public files and CLI boundary. It is not forked and its internal implementation is not imported into core.

## Consequences

- Any agent capable of reading an execution package and producing the required structured result can participate.
- Workflow state and evidence remain reproducible without chat history.
- Project profiles can preserve local conventions without contaminating core.
- The CLI and schemas require careful backward compatibility because they become the stable coordination boundary.
- Automatic agent execution and stronger sandboxing are deferred, but can be added without changing workflow definitions.


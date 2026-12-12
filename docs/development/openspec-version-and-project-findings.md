# OpenSpec versions and project findings

Checked: 2026-12-12. This is a forward-looking status note. The dated [1.13.2 real-CLI evidence](openspec-1.13.2-compatibility.md), historical designs, plans, and RED/GREEN log retain their original scope.

## Published version versus verified integration

| Item | Status |
|---|---|
| OpenSpec package | `2.3.0` is the latest published npm tag and GitHub release checked on 2026-12-12. `1.16.1` is an earlier release. Recheck the upstream tag when upgrading. |
| Harness real-CLI baseline | Only `1.13.2` has recorded passing adapter/start and end-to-end authoring checks. The apply-instructions adapter was also checked on this version; delivery execution was not. |
| OpenSpec 1.14–2.3 | Compatibility is unverified. Do not equate release availability, a passing `sdd doctor`, or historical unit tests with supported end-to-end operation. |
| Current harness boundary | Authoring reaches `READY_FOR_DELIVERY`; delivery start/status exist. Feature tests, implementation, review, apply, verify, and archive are planned, not implemented. |

For a reproducible authoring run today, follow the guides with pinned OpenSpec 1.13.2. To evaluate 2.x, install it in an isolated prefix and run the opt-in real-CLI contract and lifecycle tests against that exact executable before updating support claims. An npm installation of current OpenSpec needs Node.js 22.20.0 or newer; the official standalone binary avoids a Node runtime requirement. Do not silently replace the pinned example with `@latest`.

## Changes relevant to the harness

- 1.16.0 raised the npm Node.js floor to 22.12.0 and added stricter scenario-step validation. 1.16.1 improved spec parsing and `version --check`. Recheck partial-change validation, especially the harness's narrowly permitted missing-delta finding.
- 1.17.0 improved `openspec update` safety and warned of the coming `/opsx:*` command removal.
- 2.0.0 moved OpenSpec-owned skills to `.agents/skills/`, removed `/opsx:*` commands, and added `openspec update --dry-run`. OpenSpec's workflow concepts remain, but generated integration files changed. The harness's `.sdd/skills/sdd-feature.md` and `.claude`/`.qwen` projections are **harness-owned**, separate from OpenSpec-owned skills. Inspect ownership and diffs before any `openspec update`; do not assume the two generators can rewrite each other's files.
- 2.1.0 introduced global skill installation. For repository-owned OpenSpec skills, `openspec init --scope project --tools claude` is the explicit project scope; the default `init --tools` may install globally. Current npm releases require Node.js 22.20.0+. The global/project choice is about OpenSpec's skills, not `sdd init`.
- 2.2.0 introduced the `/openspec` skill router (`$openspec` in Codex). Existing named skills remain. The harness does not depend on either router or slash-command syntax; it calls the OpenSpec CLI boundary.
- 2.3.0 added lifecycle actions in `openspec/config.yaml`. They are agent instructions at checkpoints, **not** enforced background jobs or quality gates. Treat them as potential overlap with harness checkpoints. They cannot replace harness approvals, validation, evidence, or review without a separately designed and tested change.

### Compatibility slice before changing the baseline

1. Capture the target CLI version and install method, help output, release notes, and isolated JSON outputs for `schemas`, `new change`, `status`, `instructions`, `validate`, and `instructions apply`. Do not put absolute paths or local credentials into fixtures.
2. Run the existing opt-in adapter and full authoring scenarios against the exact CLI executable. Inspect schema graph, partial-change validation, task parsing, output paths, errors, and final `READY_FOR_DELIVERY` state. Add focused regression cases for observed differences, then record RED → GREEN if code changes are required.
3. Test OpenSpec 2.x `init/update` in a disposable repository containing harness-generated integration; inspect `--dry-run`, changed paths, links, and ownership. Do not run migration over an active user's uncommitted skill edits.
4. Update the version matrix, guides, and support claim only after passing evidence. Keep 1.13.2 as a historical verified baseline. Decide separately whether legacy 1.9.x merits support; it is not a prerequisite for evaluating the current release.

## Findings from other chats in this project

These are design inputs from project chats, not evidence that the packages or extensions were merged into this repository. Before implementation, compare each proposal with the current source, tests, and approved delivery plan. Keep new work in separate, small increments rather than rewriting the closed baseline documents.

| Project discussion | Decision to carry forward | Current repository implication |
|---|---|
| “Проектирование инкремента OpenSpec” | An OpenSpec Assistant prepares an executable task and minimal, version-bound context from a short intent; QEE independently verifies the result. Proposal states intent and boundaries, specs observable behavior, design real architecture choices, and each task one checkable outcome. | Treat as a separate task-contract/context slice. Reuse existing OpenSpec schema graph and execution package where possible. Do not claim Assistant or QEE exist in this repo. |
| “Инструмент автономного выполнения” and “Автономная разработка и ревью” | An external control loop may offer supervised and autonomous modes with explicit authority, budget and stop rules. A failed mandatory test leaves a task incomplete; a cycle limit does not permit false success. | Current harness has three human approvals and no autonomous approval mode. Design any mode change separately; never interpret OpenSpec 2.3 lifecycle actions as enforced permissions or automatic approval. |
| “Проектирование quality extension” | Independent QEE verdicts need evidence and traceability. Test-code review should not expand into `application-test.yaml`, DB, or Testcontainers assessment unless requested; execution-environment checks are a distinct scope. Previous prompts and roadmap were closed as a baseline for later increments. | Preserve explicit review scope in a future delivery/QEE contract. Do not add environment gates to Task 4 by implication. |
| “Генерация автотестов по требованиям” | A separate DIMA proposal selects the explicitly requested test set, reuses local API/UI test contexts independently, and may read OpenSpec, Confluence, or OpenAPI through available integrations with source/version evidence. | This is a separate tool proposal. It does not broaden harness's OpenSpec dependency or make an MCP required for Task 4. |
| “Система тестирования навыков” | Skill observation was designed as a standalone tool rather than a harness module. | Do not add a skill-observer module to this roadmap. |
| “Изучение CLM и Jev” | `goal → roadmap → slice → result` remains an optional, experimental long-work model; CLM is only an optional internal capability with no public fallback. | Retain the existing optional roadmap slices; reassess old 1.9.x version assumptions against the 2.x release line. |

## Primary sources

- [OpenSpec releases](https://github.com/Fission-AI/OpenSpec/releases) and [npm version list](https://www.npmjs.com/package/@fission-ai/openspec?activeTab=versions)
- [OpenSpec installation](https://openspec.dev/docs/installation)
- [OpenSpec 1.16 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.16.0), [1.16.1 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.16.1), [1.17 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.17.0), [2.0 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v2.0.0), [2.1 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v2.1.0), [2.2 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v2.2.0), and [2.3 release](https://github.com/Fission-AI/OpenSpec/releases/tag/v2.3.0)

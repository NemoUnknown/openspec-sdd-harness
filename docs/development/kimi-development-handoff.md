# Kimi Code CLI as a development executor

Status: local project workflow, 2026-12-12. This document governs who implements the remaining delivery-lifecycle plan. It does **not** make Kimi a built-in `sdd init` provider, change the agent-neutral harness contracts, or require a Kimi dependency at runtime. The current built-in local providers are Claude Code and Qwen Code.

## Install and sign in

The current Kimi Code CLI is the Node.js package `@moonshot-ai/kimi-code` (Node.js 22.19.0 or later). Install it according to the [official getting-started guide](https://www.kimi.ai/help/kimi-code/cli-getting-started). For a machine-wide install, the documented npm route is:

```bash
npm install -g @moonshot-ai/kimi-code@latest
kimi --version
kimi login
```

`kimi login` starts the official device-code OAuth flow for a Kimi Code account; complete authorization in the browser. Do not copy tokens or API keys into the repository, a prompt, or a test fixture. Kimi stores local credentials outside this repository. A Kimi subscription is a user account matter, not a harness build requirement. The [command reference](https://moonshotai.github.io/kimi-code/en/reference/kimi-command) documents `kimi login` and `kimi -p`.

If the CLI prints repeated `EMFILE: too many open files, watch` errors on macOS, run this task with `KIMI_CODE_WATCH=false` in its environment. This disables automatic reload of local instructions/configuration for that process; start a new Kimi session after changing those files. See the [official watch configuration](https://moonshotai.github.io/kimi-code/en/configuration/config-files.html).

## Roles and boundary

- Kimi implements one bounded task from the [delivery plan](../superpowers/plans/2026-11-29-delivery-lifecycle.md) in a local branch/worktree. It reads the [design](../superpowers/specs/2026-11-29-delivery-lifecycle-design.md), repository instructions, current code, and test conventions first. It creates contracts/DTOs, proves a failing test, implements to GREEN, and records the actual RED/GREEN evidence.
- Kimi leaves code and tests as a reviewable diff. It does not push, publish, merge, or declare its own work accepted. It does not read or print secrets, add credentials, or change unrelated files.
- Codex independently inspects the diff and documentation against the code, reruns the narrow meaningful tests, reviews edge cases and scope, and either accepts the slice or returns concrete corrections. Codex alone decides when to commit or request another Kimi iteration. Before any explicitly requested push, Codex scans the exact outgoing content for secrets and tokens.

## Completed handoff: delivery Task 2

Task 2 implemented the pure approved-input projection and delivery decision. Codex reviewed the diff, returned two corrections (semantic mapping drift and an invalid READY fixture), and independently reran the focused tests without cache before acceptance. The approved task baseline is supplied to the projection; durable capture and retry remain Task 3.

## Completed handoff: delivery Task 3

Task 3 added a versioned start receipt and read-only status. Codex reviewed the diff and returned one simplification (remove a single-use store interface) plus stronger whole-repository retry coverage. The focused acceptance tests were independently rerun without cache before acceptance. Real OpenSpec delivery-start compatibility remains unverified.

## Next handoff: delivery Task 4

Implement **Contract/test-author and RED evidence** from the [plan](../superpowers/plans/2026-11-29-delivery-lifecycle.md). Reuse the generic execution package and named `ProjectProfile` commands. Test test-author input/output contracts and bounded named-command execution before implementation. Accept RED only when the intended test fails; launch, timeout, missing tests, and unrelated environment errors must pause. Leave source implementation, checkbox mutation, review, final gates, and archive to later tasks.

Before implementation, report the exact existing types/files that will be reused. Produce DTOs/interfaces, then a focused failing test with actual failure output, then the minimal implementation and passing focused test. Record evidence in `docs/development/red-green-log.md`. Finish with a short report: changed files, test commands/results, risks and unverified cases. Do not commit or push.

Example invocation from the isolated worktree after sign-in:

```bash
KIMI_CODE_WATCH=false kimi -p 'Implement only Task 4 in docs/superpowers/plans/2026-11-29-delivery-lifecycle.md. Read docs/development/kimi-development-handoff.md and the linked design first. Follow contract-first RED/GREEN. Leave the diff uncommitted and do not push. Report changed files and actual test results.'
```

`kimi -p` runs unattended with file and shell operations automatically approved by the CLI. Use it only in the intended isolated worktree after checking the task text and access scope. This is documented in the [official CLI command reference](https://moonshotai.github.io/kimi-code/en/reference/kimi-command).

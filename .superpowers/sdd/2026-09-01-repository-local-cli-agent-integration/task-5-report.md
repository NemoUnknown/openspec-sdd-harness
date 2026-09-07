# Task 5 Report: Safe Integration Ownership and Diagnostics

## RED evidence

- Controller-performed focused command exited `1` with `BUILD FAILED in 39s`; production and test compilation succeeded, 23 tests completed, and 18 behavioral assertions failed. The unimplemented `check` and `doctor` placeholders returned `INTEGRATION_DATA_INVALID`; Task 4's sequential initialization also allowed collision/ancestor failure after earlier targets could be written.

## GREEN evidence

- Controller-performed focused safety/doctor command exited `0` with `BUILD SUCCESSFUL in 36s` and 12 actionable tasks (3 executed, 9 up-to-date). All 23 safety and doctor scenarios passed.
- Controller-performed dependent verification, `:sdd-agent-api:test :sdd-agent-local-cli:test`, exited `0` with `BUILD SUCCESSFUL in 27s` and 12 actionable tasks (1 executed, 11 up-to-date).

## Implementation

- `check` and `doctor` read only contained regular files; neither route invokes the installation helper or creates repository entries.
- Manifest validation rejects decode failures, unsupported format metadata, invalid lowercase SHA-256 values, unsorted or duplicate provider/file lists, unknown providers, absolute paths, traversal components, and any manifest that differs from the complete in-memory plan regenerated from compiled providers.
- Verification compares every declared byte sequence with the regenerated plan and returns typed drift or data failures without changing bytes, links, directories, or timestamps.
- Initialization preflights every computed target before its first write, preventing a late collision or symlink failure from partially installing an earlier target. The manifest remains the final write.
- Force repair is limited to paths in the regenerated plan. It uses the same no-follow reads, rejects symbolic links, does not remove entries, and preserves neighboring files.

## Self-review

- Reviewed the Task 5 diff against the approved plan and brief: only the local-agent service plus Task 5 safety/doctor tests changed, with evidence in the requested log and this report.
- Confirmed provider reports remain sorted by `AgentId`, keep the configured/detection distinction, and doctor exposes only in-memory command paths.

## Concern for final review

- Resolved in fix round 1: `init --force` now uses exactly the provider set recorded by a valid manifest, so a newly available provider cannot expand repair ownership or overwrite an unowned projection path. Plain non-force initialization retains the approved additive discovery behavior.
- Resolved in fix round 3: temporary-sibling cleanup remains non-recursive, but failure is now observable through a fixed, portable suffix that preserves the primary failure category without exposing paths or raw exception content.

## Fix round 1: recorded ownership and deterministic regeneration

- RED: controller-performed focused verification exited `1` with `BUILD FAILED in 40s`; 28 tests completed and exactly five new regressions failed. Force expanded ownership to a newly available Qwen provider, while a structurally valid prior manifest was rejected as data-invalid rather than supporting safe plain/force regeneration, typed conflict, and drift diagnostics.
- GREEN (focused): controller-performed safety/doctor verification exited `0` with `BUILD SUCCESSFUL in 40s` and 12 actionable tasks (4 executed, 8 up-to-date). All 28 scenarios passed.
- GREEN (dependent API/module): controller-performed `:sdd-agent-api:test :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 23s` and 12 actionable tasks (1 executed, 11 up-to-date).
- Fix: manifest path/provider ownership is structurally validated independently from recorded hashes. Current bytes matching the recorded hash are safe upgrade candidates; locally modified bytes conflict under plain init. Check/doctor report current generated drift, and force uses the recorded provider set only.

## Fix round 2: stale recorded hashes

- RED: controller-performed focused verification exited `1` with `BUILD FAILED in 37s`; 29 tests completed and exactly the stale-recorded-hash regression failed. Structurally valid ownership with current file bytes and a stale recorded SHA-256 was reported as synchronized rather than repairable drift.
- GREEN (focused): controller-performed safety/doctor verification exited `0` with `BUILD SUCCESSFUL in 36s`; all 29 scenarios passed with 12 actionable tasks (3 executed, 9 up-to-date).
- GREEN (dependent API/module): controller-performed `:sdd-agent-api:test :sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 24s` and 12 actionable tasks (1 executed, 11 up-to-date).
- Fix: read-only inspection compares each owned file against both the current deterministic bytes and its recorded hash, emitting each stable plan path once when either comparison drifts.

## Fix round 3: temporary-sibling cleanup failure reporting

- RED: controller-performed focused verification exited `1` with `BUILD FAILED in 36s`; production compiled and exactly one cleanup-failure regression failed because the atomic move path silently swallowed a non-empty temporary-directory cleanup failure.
- GREEN (focused): controller-performed cleanup regression exited `0` with `BUILD SUCCESSFUL in 27s`; 1/1 scenario passed with 12 actionable tasks (4 executed, 8 up-to-date).
- GREEN (complete local module): controller-performed `:sdd-agent-local-cli:test` exited `0` with `BUILD SUCCESSFUL in 34s` and 12 actionable tasks (1 executed, 11 up-to-date).
- Fix: the atomic-move, I/O, and security failure branches preserve their fixed primary category and append `temporary sibling cleanup failed` only if single-path cleanup fails. No cleanup exception text, absolute path, or recursive deletion is used.

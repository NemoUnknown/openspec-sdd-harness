# RED/GREEN Log

This log records the focused command and intended failure observed before each production behavior, followed by its GREEN verification.

## Next workflow action

- RED: `./gradlew :sdd-core:test --tests '*NextActionDeciderTest.selects*'`
- Observed: test compilation failed on missing `NextActionDecider`, `WorkflowState`, and `NextAction`.
- Expected reason: next-action behavior had not been implemented.
- GREEN: focused test and complete `:sdd-core:test` succeeded after minimal action selection.

## Workflow gate blocking

- RED: `./gradlew :sdd-core:test --tests '*NextActionDeciderTest.does not advance*'`
- Observed: expected `Blocked([project-context-valid])`, received `NoActionAvailable`.
- Expected reason: missing gates were not evaluated after an action completed.
- GREEN: complete `:sdd-core:test` succeeded after deterministic gate blocking and terminal handling.

## Missing OpenSpec change

- RED: `./gradlew :sdd-openspec:test --tests '*missing OpenSpec change*'`
- Observed: test compilation failed on missing `FileOpenSpecChangeSource`.
- Expected reason: the OpenSpec file boundary had not been implemented.
- GREEN: focused missing-change test succeeded with a typed failure.

## OpenSpec artifact loading

- RED: `./gradlew :sdd-openspec:test --tests '*loads sorted OpenSpec artifacts*'`
- Observed: expected four sorted artifacts with literal SHA-256 hashes, received an empty list.
- Expected reason: artifact discovery and hashing had not been implemented.
- GREEN: focused artifact-loading test succeeded with deterministic relative paths and hashes.

## OpenSpec change path containment

- RED: `./gradlew :sdd-openspec:test --tests '*rejects a change id*'`
- Observed: loader returned `Success` for `../outside`; the test failed while casting it to the required typed failure.
- Expected reason: lexical containment below `openspec/changes` was not enforced.
- GREEN: focused traversal test succeeded after normalized lexical containment was enforced.

## OpenSpec symlink containment

- RED: `./gradlew :sdd-openspec:test --tests '*symlink that escapes*'`
- Observed: loader followed a change-directory symlink outside `openspec/changes` and returned `Success`.
- Expected reason: physical containment after symlink resolution was not enforced.
- GREEN: complete `:sdd-openspec:test` succeeded after real-path containment was enforced.

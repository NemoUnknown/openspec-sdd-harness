# Разработка feature через SDD Harness

[English](feature-lifecycle.md) | Русский

Harness ведёт change от согласованной цели через исследование проекта, proposal, вопросы, requirements, design, tasks и три явных решения пользователя. Текущая конечная точка — `READY_FOR_DELIVERY`. Реализация исходного кода, автоматический review, OpenSpec apply и archive в этот workflow не входят.

## Установка и подключение

Для этого проверенного примера нужны JDK 21, Git, Node.js 20.19.0 или новее и OpenSpec CLI **1.13.2**. OpenSpec 2.3.0 уже опубликован, но ни одна версия 2.x ещё не прошла real-CLI тесты harness. Для установки OpenSpec 2.x через npm нужен Node.js 22.20.0 или новее. Перед сменой CLI прочитайте [заметку о версиях](../development/openspec-version-and-project-findings.md). Установите хотя бы один поддерживаемый локальный CLI-агент — Claude Code или Qwen Code — по официальной инструкции. Авторизация агента остаётся в его клиенте и не записывается в репозиторий.

В checkout harness:

```bash
npm install --global @fission-ai/openspec@1.13.2
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
openspec --version
```

Затем в корне целевого Git-репозитория:

```bash
sdd init
sdd init --check
sdd doctor
sdd --format json doctor
```

`sdd init` создаёт нейтральную процедуру `.sdd/skills/sdd-feature.md` и небольшие нативные файлы для обнаруженных Claude Code и Qwen Code. `doctor` проверяет интеграцию агентов и возможности OpenSpec, не создавая change. Перед коммитом проверьте созданные файлы; точный список и безопасное обновление описаны в [инструкции по подключению](install-and-connect-cli-agents.ru.md). Дальнейшие команды выполняйте из корня целевого репозитория, где `sdd` доступна через `PATH`.

## Начало feature

Создайте и согласуйте `feature-goal.md` с желаемым поведением и ограничениями. Выберите уникальный change ID, здесь `add-cache`.

```bash
sdd start add-cache --goal-file feature-goal.md
sdd status add-cache
sdd --format json next add-cache
```

`start` поручает OpenSpec создать канонический change и сохраняет цель в `.sdd/changes/add-cache/intake.md`. Повтор с теми же данными безопасен; изменённая цель или schema вызывает конфликт. Первый `READY` назначает роль `project-explorer`. Её пакет находится в возвращённом `executionDirectory`: перед работой прочитайте `task.md`, `manifest.json`, `output.schema.json` и предоставленный контекст. Исследователь читает репозиторий и возвращает структурированный контекст без неразрешённых `userIntentGaps`, чтобы пройти gate.

Для подключённого CLI-агента запустите `claude` или `qwen` в корне целевого репозитория и вызовите `/sdd-feature add-cache`. Нейтральный skill запускает JSON doctor/status/next, соблюдает manifest пакета и обычные запросы разрешений клиента, а за один вызов обрабатывает не более десяти результатов `next`. При вопросах и решениях он ждёт явного ответа пользователя.

## Черновик, проверка и решение

`next` возвращает `READY` с полями `executionId`, `roleId`, `executionDirectory` и `resultCandidate`. Роль записывает черновые байты OpenSpec **только** в `candidate/` своего исполнения, затем сохраняет структурированный JSON-результат по адресу `resultCandidate`. Manifest ограничивает доступные входы и выходы. Для proposal завершённый результат выглядит так; подставьте выданный execution ID:

```json
{"formatVersion":1,"executionId":"<execution-id>","status":"COMPLETED","artifactIds":["proposal"],"operations":[{"type":"WRITE","path":"proposal.md","candidate":"candidate/proposal.md"}],"questions":[],"summary":"Draft proposal"}
```

```bash
sdd --format json submit <execution-id> <result-candidate>
sdd --format json next add-cache
```

`submit` проверяет принадлежность candidate-файлов, лимиты размеров, валидацию OpenSpec и актуальность входов перед публикацией канонических файлов. Не пишите напрямую в `openspec/changes/add-cache/`. Успешный submit ещё может оставить gate заблокированным; смотрите следующий результат, не предполагая продвижение. До появления specs OpenSpec 1.13.2 сообщает единственную ожидаемую находку «нет delta» для промежуточного change; harness допускает только её на этом этапе. После появления specs полная проверка change должна пройти.

После публикации proposal `next` возвращает `APPROVAL_REQUIRED` с checkpoint, путями относительно change, хешами файлов и точными командами approve/reject. Покажите пользователю черновик и bindings. Только его явное решение разрешает соответствующую команду:

```bash
sdd approve add-cache proposal-approved
sdd reject add-cache proposal-approved --feedback-file feedback.md
```

Feedback для отклонения должен быть непустым. Отклонение создаёт запрос новой ревизии; следующая роль должна изменить байты черновика. Это правило действует для каждого checkpoint.

## Вопросы и ответы

После согласования proposal `question-reviewer` возвращает `COMPLETED` без вопросов или `NEEDS_USER_INPUT` с типизированными вопросами. Авторы других артефактов тоже могут приостановиться для вопросов. `next` сообщает `roundId`, `roundHash`, полный упорядоченный список и версию схемы ответов 1. Покажите все вопросы и дождитесь ответов пользователя. Запишите ровно один ответ на каждый вопрос, используя значения из `next`:

```json
{"formatVersion":1,"roundId":"<round-id>","roundHash":"<round-hash>","answers":[{"questionId":"<question-id>","value":"<user-answer>"}]}
```

```bash
sdd answer add-cache --file answers.json
sdd --format json next add-cache
```

Храните `answers.json` вне репозитория или в игнорируемой `.sdd/runtime/`: добавление файла в отслеживаемые исходники может сделать исполнение устаревшим. Повтор с теми же ответами безопасен. Неполные ответы, устаревший hash раунда и изменённые ответы отклоняются. При необходимости harness возобновляет прерванную роль.

## Requirements, design и tasks

Нейтральная роль `openspec-artifact-author` следует текущему графу schema OpenSpec. Для проверенной schema `spec-driven` requirements (`specs/<capability>/spec.md`) идут перед `design.md`; затем harness запрашивает `planning-approved`. Читайте объявленные targets и dependencies каждого исполнения, особенно для пользовательских schemas, вместо предположения о фиксированном имени файла. В requirements нужны настоящие delta requirements и scenarios, чтобы прошла проверка OpenSpec.

```bash
sdd --format json next add-cache
sdd approve add-cache planning-approved
sdd reject add-cache planning-approved --feedback-file feedback.md
```

Отклонение планирования запускает `openspec-planning-reviser` для всего отклонённого набора. Неизменённые bindings можно оставить, но хотя бы один target нужно исправить. После согласования планирования `openspec-tasks-author` создаёт `tasks.md`; пользователь проверяет и принимает решение:

```bash
sdd --format json next add-cache
sdd approve add-cache tasks-approved
sdd reject add-cache tasks-approved --feedback-file feedback.md
```

После согласования tasks команды `next` и `status` сообщают `READY_FOR_DELIVERY` и bindings всех трёх checkpoints. Чекбоксы задач остаются пустыми. Harness не запускает реализацию, тесты feature, review исходников, OpenSpec apply или archive.

Отдельный начальный шаг delivery можно явно запустить командой `sdd delivery start <change-id>` и проверить без записи через `sdd delivery status <change-id>`. Команды связывают текущие решения и упорядоченные задачи с версионированной локальной записью; они не исполняют задачу и не меняют точку остановки authoring skill. Остальные gates описаны в [плане delivery](../superpowers/plans/2026-11-29-delivery-lifecycle.md).

## Ручные правки, drift и прерывания

Для чтения состояния используйте `sdd --format json status add-cache`. Допустимую ручную правку объявленного OpenSpec target команда `next` или команда решения может зарегистрировать как внешнюю ревизию. Некорректные, отсутствующие и неожиданные файлы остаются конфликтами. Изменение исходников вне change либо графа schema/конфигурации делает текущее исполнение или approval устаревшим; после разрешения конфликта следуйте новому результату `next`. Не редактируйте `.sdd/runtime/` вручную.

При прерывании до submit повторите `next`: актуальное исполнение будет использовано повторно. Если публикация прервалась, повторите **тот же** `submit` с тем же execution ID и теми же байтами результата. По receipt процесс продолжится с первого незавершённого шага. В свежем клоне без runtime-данных о свежести может потребоваться новое исследование проекта.

После обновления harness или CLI выполните `sdd init --check` и `sdd doctor`. Проверьте drift интеграции до её повторной генерации и запустите opt-in проверки на том экземпляре OpenSpec, который находится в `PATH`:

```bash
./gradlew :sdd-openspec:openspecCompatibilityTest :sdd-cli:openspecCompatibilityTest
```

Обычный набор тестов не включает эти проверки реального CLI. Успешный результат подтверждает контракт адаптера/start и полного authoring-цикла с OpenSpec 1.13.2 до границы передачи. Он не подтверждает совместимость с другими версиями OpenSpec или workflow реализации/review.

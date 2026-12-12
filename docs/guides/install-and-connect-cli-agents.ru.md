# Установка и подключение локальных CLI-агентов

[English](install-and-connect-cli-agents.md) | Русский

Эта инструкция описывает подключение SDD harness к Claude Code и/или Qwen Code в отдельном Git-репозитории. Агент самостоятельно управляет своим процессом и разрешениями и вызывает `sdd`, а harness остаётся источником истины для состояния workflow, gates, evidence и завершения работы.

## Предварительные требования

- JDK 21
- Git
- OpenSpec CLI 1.13.2 для проверенного сценария harness (установка этой версии через npm требует Node.js 20.19.0+). OpenSpec 2.3.0 уже опубликован, но не прошёл real-CLI проверки harness; его установка через npm требует Node.js 22.20.0+. Подробнее — в [заметке о версиях](../development/openspec-version-and-project-findings.md).
- Claude Code и/или Qwen Code, установленные и авторизованные официальным способом

Для установки и входа используйте только документацию поставщика. Не сохраняйте credentials в репозитории или сгенерированных integration-файлах.

- [Установка Claude Code в терминале](https://code.claude.com/docs/en/terminal-guide)
- [Вход в Claude Code](https://code.claude.com/docs/en/quickstart)
- [Установка Qwen Code](https://qwenlm.github.io/qwen-code-docs/en/users/quickstart/)
- [Авторизация Qwen Code](https://qwenlm.github.io/qwen-code-docs/en/users/configuration/auth/)

## Установка harness из исходного кода

В чистом checkout репозитория harness соберите и установите локальный дистрибутив. Команда `export PATH` действует только в текущей shell-сессии; добавляйте аналогичную настройку в конфигурацию shell, только если это подходит для вашей машины.

```bash
./gradlew clean check
./gradlew :sdd-cli:installDist
export PATH="$PWD/sdd-cli/build/install/sdd-cli/bin:$PATH"
sdd doctor
```

Дистрибутив содержит `sdd` (и `sdd.bat` для Windows) в каталоге `sdd-cli/build/install/sdd-cli/bin`. Команда `sdd doctor` работает только на чтение. До подключения репозитория она сообщает об отсутствующей интеграции и рекомендует `sdd init`; также она показывает, доступна ли команда `sdd` через `PATH` и обнаружен ли каждый поддерживаемый локальный CLI.

## Подключение целевого репозитория

Выполните следующие команды в корне подключаемого репозитория. `sdd init` обнаруживает установленные команды `claude` и `qwen`; должен быть доступен хотя бы один поддерживаемый локальный CLI. Если не обнаружен ни один, завершите официальную установку и авторизацию соответствующего CLI и повторите команду.

```bash
cd /absolute/path/to/target-repository
git diff --cached --name-only
sdd init
git diff -- .sdd .claude .qwen
sdd init --check
sdd doctor
git add .sdd/agent-integration.json .sdd/skills/sdd-feature.md
if test -f .claude/skills/sdd-feature/SKILL.md; then
  git add .claude/skills/sdd-feature/SKILL.md
fi
if test -f .qwen/skills/sdd-feature/SKILL.md; then
  git add .qwen/skills/sdd-feature/SKILL.md
fi
git diff --cached --check
git diff --cached --name-only
git diff --cached
git commit -m "chore: connect OpenSpec SDD harness"
```

Перед `sdd init` проверьте полный список staged-файлов. Если команда `git diff --cached --name-only` выводит хотя бы один путь, остановитесь и сначала разберите или проверьте уже подготовленные изменения. После точечных `git add` снова проверьте полный список staged-файлов и полный diff без фильтра по каталогам. В них должны присутствовать только `.sdd/agent-integration.json`, `.sdd/skills/sdd-feature.md` и реально созданные нативные файлы `SKILL.md`. Если появился любой другой путь, не создавайте commit. `git diff --cached --check` проверяет whitespace-ошибки, а полный diff — содержимое staged-изменений. Точечные `git add` не добавляют соседние настройки из `.sdd`, `.claude` и `.qwen`.

Успешный `sdd init --check` означает, что сгенерированная интеграция синхронизирована; команда не изменяет файлы. `sdd doctor` также работает только на чтение: показывает обнаруженных providers, integration drift и рекомендуемую корректирующую команду.

В commit входят следующие integration-файлы:

```text
.sdd/
  agent-integration.json
  skills/
    sdd-feature.md

.claude/
  skills/
    sdd-feature/
      SKILL.md

.qwen/
  skills/
    sdd-feature/
      SKILL.md
```

`.sdd/agent-integration.json` — ownership manifest версии 1. Он содержит метаданные generator, нейтральный contract, projections обнаруженных providers и SHA-256 hashes. В нём нет credentials, значений environment, абсолютных путей к executable-файлам или локальных версий CLI. `.sdd/skills/sdd-feature.md` содержит полную vendor-neutral процедуру `/sdd-feature`. Каждый нативный `SKILL.md` — небольшая сгенерированная projection, которая указывает provider и contract hash, а затем поручает клиенту загрузить нейтральную процедуру. Файлы создаются только для обнаруженных providers, поэтому один или оба нативных каталога могут отсутствовать.

## Запуск из Claude Code

В корне целевого репозитория:

```text
claude
/sdd-feature <change-id>
```

## Запуск из Qwen Code

В корне целевого репозитория:

```text
qwen
/sdd-feature <change-id>
```

`<change-id>` должен указывать на существующий каталог внутри `openspec/changes/` и не выходить за его пределы. Новую feature сначала запустите командой `sdd start <change-id> --goal-file <reviewed-goal-file>`. Поддерживаемый authoring-цикл доходит до `READY_FOR_DELIVERY` через proposal, вопросы, requirements, design, tasks и три явных решения. Полный порядок приведён в [инструкции по feature](feature-lifecycle.ru.md); реализация и review исходников пока вне workflow.

## Что делает skill

Skill использует версионированный машинный протокол и не разбирает текст, предназначенный для человека:

```text
sdd --format json doctor
sdd --format json status <change-id>
sdd --format json next <change-id>
sdd --format json submit <execution-id> <result-candidate>
sdd --format json answer <change-id> --file <answers-file>
sdd --format json approve <change-id> <checkpoint>
sdd --format json reject <change-id> <checkpoint> --feedback-file <path>
```

Каждый ответ — один UTF-8 JSON object в standard output. Он содержит `formatVersion: 1`, имя команды и либо `ok: true` с outcome, либо `ok: false` с typed failure. Успешные команды возвращают exit code `0`, domain failures — `1`, некорректная форма команды — `2`. Версия ответа является частью contract: skill останавливается при неподдерживаемой версии формата.

Для outcome `READY` команда `next` возвращает repository-relative execution directory, execution ID, role ID и result candidate. Skill читает этот execution package, проверяет manifest и output schema, работает в рамках разрешений manifest, записывает черновые артефакты только в его `candidate/` и JSON-результат по указанному адресу result candidate, затем отправляет его через `submit`. Ответ модели сам по себе никогда не считается подтверждением завершения.

После каждого `submit` skill снова вызывает `next`. Он считает outcomes команды `next` и обрабатывает не более десяти действий за один вызов `/sdd-feature`. После достижения лимита skill корректно останавливается и выводит точную команду продолжения:

```text
/sdd-feature <change-id>
```

Skill показывает вопросы и точные bindings для approval, ждёт явного ответа или решения пользователя, а затем вызывает `answer`, `approve` или `reject` согласно этому решению. Он останавливается на `READY_FOR_DELIVERY`, при конфликте или ошибке разрешений, устаревших/некорректных/повреждённых входах, неподдерживаемой версии формата или лимите десяти действий. Skill не запускает apply и не редактирует исходный код.

Принятый `submit` всё ещё может вернуть заблокированный gate. Это успешная durable submission с exit code `0`, но не продвижение workflow: artifact сохранён, положительный evidence не создан, действие остаётся незавершённым. Снова вызовите `next` и следуйте его outcome. Обычно будет возвращён результат `READY` для новой попытки; exit code `1` от `next` предназначен только для действительно заблокированного состояния или отсутствия доступного действия.

## Разрешения и безопасность

Сгенерированный skill не предоставляет предварительных разрешений инструментам клиента и не ослабляет permission prompts Claude Code или Qwen Code. Не отключайте штатные подтверждения клиента, проверяйте разрешения execution manifest и разрешайте только необходимый scope. Skill не должен напрямую изменять integration manifest, нативные skills, workflow definitions, runtime state, evidence или OpenSpec artifacts, если это явно не разрешено execution manifest.

## Восстановление прерванного запуска

Начните с проверки только на чтение:

```bash
sdd --format json status <change-id>
sdd --format json doctor
```

Если прерывание произошло до `submit`, а active package всё ещё соответствует текущему репозиторию и OpenSpec inputs, повторный `/sdd-feature <change-id>` заставит `next` повторно использовать этот execution. Если прерывание произошло во время `submit`, повторите ту же команду `sdd --format json submit <execution-id> <result-candidate>`: при совпадающих durable records работа продолжится с первой отсутствующей записи без создания duplicates. Затем снова запустите skill.

Не редактируйте вручную `.sdd/runtime`, artifacts, evidence или state-файлы для восстановления. Если inputs изменились, harness может отклонить устаревшие данные или создать новую попытку; следуйте typed outcome.

## Безопасное обновление, повторная генерация и устранение drift

После обновления harness сначала проверьте интеграцию без изменений:

```bash
sdd init --check
sdd doctor
git diff -- .sdd .claude .qwen
```

Если предыдущая integration структурно корректна и не изменена вручную, выполните `sdd init` для повторной генерации compiled projections, затем снова запустите `sdd init --check`. При конфликте или drift сохраните локальные bytes, проверьте manifest и diff и решите, что должно остаться: сгенерированное содержимое или намеренное локальное изменение.

`sdd init --force` — инструмент восстановления, а не стандартная команда обновления. Он может заменять только файлы из ownership plan корректного manifest, отклоняет symlink escapes, сохраняет соседние файлы и никогда автоматически не удаляет integration-файлы. Проверьте diff и добавьте в commit только ожидаемое исправление.

`sdd init --check` и `sdd doctor` не создают каталоги, locks или временные файлы и не обновляют timestamps. Отсутствующий или изменённый сгенерированный файл считается drift; некорректные или неподдерживаемые metadata manifest возвращаются как typed data failure. В обоих случаях сначала изучите состояние, не исправляя сгенерированные ownership-данные вручную.

## Устранение неполадок

- **Не найден поддерживаемый локальный CLI:** установите и авторизуйте Claude Code или Qwen Code по официальным ссылкам выше, при необходимости откройте новую shell-сессию и повторите `sdd init`.
- **Provider настроен, но отсутствует локально:** сохранённый в репозитории skill остаётся рабочим для других участников; установите provider локально, если он нужен вам. `sdd init --check` по-прежнему работает только на чтение.
- **Drift или conflict:** выполните `sdd init --check`, `sdd doctor` и `git diff -- .sdd .claude .qwen`; следуйте безопасной процедуре повторной генерации выше и не используйте `--force` автоматически.
- **Permission denied:** сообщите о запрещённом scope и дождитесь решения пользователя. Не расширяйте разрешения самостоятельно.
- **Некорректный runtime state или result:** остановитесь и сохраните typed failure. Проверьте состояние через `status` и повторяйте ту же безопасную команду только тогда, когда её inputs остаются актуальными.

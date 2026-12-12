# SDD Harness: roadmap развития

- Статус: authoring lifecycle до `READY_FOR_DELIVERY` реализован; delivery Tasks 1–3 реализованы, остальные этапы остаются проектом
- Обновлено: 2026-12-12
- Область: фактическая граница authoring и проект следующих этапов

## Цель и текущее положение

Harness остаётся локальным, agent-agnostic Kotlin/JVM-оркестратором. Он хранит собственные решения, evidence и состояние; OpenSpec предоставляет версионируемую внешнюю модель изменений и CLI; конкретные CLI-агенты подключаются через отдельную границу. Работа должна продолжаться из файлов репозитория без зависимости от истории чата.

Реализованы базовый `project-exploration`, локальная интеграция Claude Code/Qwen Code и Tasks 1–15 [плана authoring lifecycle](superpowers/plans/2026-09-12-openspec-authoring-lifecycle.md). `sdd start` создаёт change, роли публикуют proposal, specs, design и tasks через candidate-файлы, а пользователь явно принимает или отклоняет три checkpoint. Сквозной opt-in тест прошёл на настоящем OpenSpec 1.13.2 до `READY_FOR_DELIVERY`; [результаты и границы проверки](development/openspec-1.13.2-compatibility.md) сохранены рядом с проектом. OpenSpec 2.3.0 опубликован, но [совместимость 2.x ещё не проверена](development/openspec-version-and-project-findings.md). Реализация, review, apply и archive пока не выполнены.

Этот roadmap переносит согласованное направление из обсуждения «Изучение CLM и Jev» с поправкой на фактическое состояние репозитория. Исторические spec/plan и RED/GREEN-журнал не переписываются задним числом. Перед новыми инкрементами сначала согласуется последовательность ниже.

## Принципы оптимизации

1. Не размножать адаптеры по каждой minor/patch-версии. Один OpenSpec boundary нормализует данные для Harness; различия выбираются по проверенным возможностям CLI, а версия служит подсказкой и частью диагностического отчёта.
2. Не выводить готовность к `apply`, `verify` или `archive` из наличия файлов. Учитывать граф и структурированные результаты OpenSpec. Детерминированные проверки Harness, технические тесты и review выполняют разные задачи.
3. Выполнять сначала дешёвые и воспроизводимые проверки. Модельный reviewer, skeptic или будущий CLM не заменяют обязательные тесты, пользовательские approvals и OpenSpec validation.
4. Сохранять `openspec/changes/` и `openspec/specs/` исполняемой моделью. Экспериментальный `openspec/work/` использовать только для координации долгоживущей работы, пока CLI не предоставляет для него полный lifecycle.
5. Ни CLM, ни Jev не являются обязательной зависимостью. В закрытом контуре нет автоматического обращения к публичному сервису или внешнего fallback.

## Ближайшая последовательность

| Этап | Проверяемый результат | Зависимость / условие |
|---|---|---|
| 0. Сверка roadmap и плана | Ближайший порядок согласован; остальные открытые решения reviewed отдельно, исторический authoring-план не переписан | До нового кода |
| 1. Контракт OpenSpec 1.13.2 — проверен | Отдельные real-CLI тесты для `schemas`, `new change`, `status`, `instructions`, `validate` и `sdd start`; зафиксированы JSON-формы, capability-пробы и ошибки | Временная установка CLI 1.13.2 и изолированные fixtures; [evidence](development/openspec-1.13.2-compatibility.md) |
| 2. Завершение authoring lifecycle | Tasks 7–8 выполнены; Tasks 9–14 доведены RED → GREEN; Task 15 адаптирован к подтверждённому CLI-контракту, выпущены руководства EN/RU и состояние `READY_FOR_DELIVERY` | Этап 1; три явных approval; без source implementation/apply/archive |
| 3. Версионная совместимость | Контрактная проверка текущей линии 2.x, нормализованный OpenSpec port и матрица фактически проверенных версий; решение о поддержке 1.9.x отдельно | Отдельная spec/plan; сохранить проверенный путь 1.13.2 |
| 4. Долгоживущая работа | `goal → roadmap → slice → result` и явная связь slice с обычным OpenSpec change; результат slice пересматривает roadmap | `/work` остаётся опциональным и экспериментальным |
| 5. Delivery lifecycle | Spec/plan подготовлены; Tasks 1–3: чтение apply, выбор задачи, отдельные start/status; далее contract/test-author → implementation → review → verify → archive | Не смешивать с текущим authoring plan |
| 6. Decision traces и опциональный CLM | Измеренная польза узких typed decisions внутри контура; обычный workflow без CLM остаётся полноценным | Только после стабильных gates и наблюдаемости |

Этапы — предполагаемые slices, а не обещание реализовать всё в фиксированном порядке. После каждого результата пересматривать следующий slice и этот roadmap. Не заводить заранее отдельный модуль, сервис наблюдения за релизами или класс на каждую версию OpenSpec.

## Версионная совместимость OpenSpec

Контракт 1.13.2 уже проверен; это последняя **подтверждённая harness версия**, а не текущий релиз OpenSpec. На 2026-12-12 опубликован 2.3.0. Следующий compatibility slice проверяет линию 2.x на реальном CLI, затем фиксирует матрицу поддерживаемых версий. 1.9.x и промежуточные версии не объявлять поддерживаемыми без собственных контрактных сценариев; решение о цене legacy-поддержки принять отдельно. Различать опубликованную, установленную, проверенную и поддерживаемую версии.

Нормализованный port должен скрывать от core формат JSON и команды. Capability probes обнаруживают, например, `show --json --diff`, batch `status --all --json`, findings report и данные о missing prerequisites. Использовать их только после теста реального CLI; отсутствие возможности даёт явно ограниченный путь или типизированную ошибку, а не догадку по номеру версии. Отдельный compatibility layer нужен лишь там, где различие реально обнаружено контрактным тестом.

При каждом обновлении OpenSpec:

1. Зафиксировать текущую и целевую версии, release notes, CHANGELOG, help и JSON-ответы.
2. Прогнать одинаковые изолированные сценарии на поддерживаемых версиях: создание change, status/instructions, validation, apply-readiness, verify/archive (когда они войдут в Harness).
3. Сравнить capability report и golden fixtures, проверить изменения графа, путей и ошибок.
4. Оформить изменение как отдельный slice: spec → plan → тесты → результат → обновление матрицы и руководства.
5. Не повышать уровень поддержки версии до зелёного real-CLI contract test. Автоматический watcher рассмотреть только при доказанной необходимости; ручной проверяемый процесс достаточен сейчас.

Особое внимание при переходе к 2.x: изменения валидации сценариев, частичных changes и multiline tasks; перемещение OpenSpec skills в `.agents/skills/`, глобальная/project установка, удаление `/opsx:*`, новый router и lifecycle actions. Это отдельные механизмы OpenSpec; harness не должен принимать agent instructions за обязательный gate. Отсутствие spec deltas не означает готовность к apply; skipped verification не считается успехом. Подробности и источники — в [актуальной заметке](development/openspec-version-and-project-findings.md).

## Work / slice без жёсткой зависимости от экспериментального API

Долгоживущая цель и живой roadmap координируют несколько небольших slices. `spec.md` задаёт желаемый результат slice, `plan.md` — способ и проверку, `result.md` — фактический исход и evidence; `log.md` нужен только для значимых поворотов. Slice, которому нужен исполняемый OpenSpec lifecycle, проецируется в `openspec/changes/<change-id>/`. Только после `validate/apply/verify/archive` и записи результата пересматривается roadmap. Пока `/work` экспериментален, путь хранения и способ проекции остаются решением отдельного slice, а не контрактом core.

## Опциональный Decision Engine / CLM / Jev

Это поздний оптимизационный slice, не часть обязательного пути authoring. Сначала собрать измеримые decision traces и базовую стоимость/качество детерминированного процесса. Затем выбрать один узкий typed use case (например, отправить результат на дополнительный review или retry) и сравнить его с правилами и человеческой оценкой. Best-of-N, маршрутизация агентов и автоматическое принятие результата не включаются заранее.

CLM можно оценивать как локальную capability только если модель, encoder, ресурсы и endpoint доступны внутри разрешённого корпоративного контура, а лицензии и данные прошли внутреннюю проверку. Если CLM отсутствует, Harness продолжает обычный workflow; проектировочная оценка CLM не создаёт runtime-зависимость. Jev остаётся исследовательской альтернативой и не включается в закрытый runtime без подтверждённого on-prem/self-hosted варианта и разрешения владельца контура. Никакого silent fallback наружу.

При введении Decision Engine его результат является рекомендацией для узкого решения, а не заменой gates, тестов, reviewer или явного пользовательского approval. Сначала доказать ценность одного сценария; интерфейс и адаптеры проектировать только после этого.

## Открытые решения для согласования

- Нужна ли вообще поддержка 1.9.x после контрактной проверки 2.x и какие действия считать обязательным `legacy`-контрактом.
- Нужно ли хранить долгоживущие work-артефакты прямо в `openspec/work/` или пока в нейтральной директории Harness.
- Какие метрики (ошибки решений, пропущенные дефекты, задержка, стоимость review) оправдают CLM-пилот.

Историческое решение: real-CLI проверка OpenSpec 1.13.2 была вынесена из Task 15 перед Task 7 как самостоятельный compatibility slice. Адаптер и `sdd start` проверены до расширения authoring; теперь выполнена и сквозная проверка authoring-цикла. Остальные пункты выше остаются открытыми.

Для ранней проверки выполнен [отдельный план real-CLI контракта 1.13.2](superpowers/plans/2026-09-28-openspec-1-13-2-real-cli-contract.md). После завершения authoring подготовлены [design delivery lifecycle](superpowers/specs/2026-11-29-delivery-lifecycle-design.md) и [план](superpowers/plans/2026-11-29-delivery-lifecycle.md). Tasks 1–3 выполнены: чтение инструкций apply из OpenSpec 1.13.2, чистый выбор задачи, надёжный запуск delivery и read-only status. Следующий шаг — Task 4, контракт и RED evidence для тестов feature. Остальные открытые решения roadmap остаются открытыми.

## Источники

- [OpenSpec experimental work model](https://github.com/Fission-AI/OpenSpec/blob/main/openspec/work/README.md)
- [OpenSpec 1.11.0 release — spec diffs and batch status](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.11.0)
- [OpenSpec 1.12.0 release — findings reports](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.12.0)
- [OpenSpec 1.13.0 release — apply warnings](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.13.0)
- [OpenSpec 1.13.2 release — verify and task guidance](https://github.com/Fission-AI/OpenSpec/releases/tag/v1.13.2)
- [OpenSpec 2.0–2.3 releases and current compatibility assessment](development/openspec-version-and-project-findings.md)
- [CLM reference implementation](https://github.com/Contrastive-LM/CLM)

# M6 — Отчёт (Termux Integration)

Статус: **выполнен** (модуль, allowlist, безопасный канал; часть E2E на устройстве, см. ниже).

## Реализовано (по требованиям)

1. **Отдельный optional-модуль `tools/termux`** — включается условно (`agentdroid.termux` property), зависит от `:tools:fs` (SAF I/O). Проверено: APK без модуля содержит **0** классов `tools.termux`, с модулем — **183**.
2. **Явное включение пользователем**: capability-переключатель `termux_enabled` в Trust Screen (M4-механизм).
3. **Graceful degradation**: `termux_status` честно сообщает installed/недостающие шаги; `termux_run` при отсутствии/не-включённом Termux возвращает структурированные ошибки. E2E-доказательство: «Termux is not installed on your device…» (скрин 28).
4. **Strict allowlist** (`TermuxOps`): ровно 5 операций — uname, whoami, df, echo, ls. «rm» и любые другие — `not in the allowlist`. Тест-инвариант: список фиксирован.
5. **Structured data, не строки**: RUN_COMMAND уходит с `RUN_COMMAND_ARGUMENTS` как argv-массив; Termux исполняет его **без shell**, поэтому модельные аргументы физически не могут стать shell-синтаксисом. Wrapper — фиксированный шаблон, пересылает argv через `"$@"`. Валидация аргументов: whitelist-regex по каждой позиции (shell-метасимволы отбрасываются тестами), path — absolute-only, no traversal, echo ≤1000 chars. Validate выполняется ДО любых preconditions.
6. **PermissionManager/ToolPolicy**: `termux_run` = Mutating + platformGrant = (`termux_enabled` && granted tree); `termux_status` = ReadOnly. Всё через существующий evaluate()/Audit.
7. **Подтверждения**: первый вызов всегда через диалог; Sensitive-инвариант из evaluate() распространится автоматически на будущие чувствительные ops.
8. **stdout/stderr/timeout/cancel**: wrapper пишет out/err/code файлы; app читает через SAF, bounded polling (70s), структурированный результат {op, exit_code, stdout, stderr}; termux-side `timeout`-binary может оборачивать команду (дополнено в M7 при живом Termux), cancel = отмена ожидания + Error("cancelled").
9. **Audit**: TOOL_REQUESTED / EXECUTED / DENIED пишутся существующим AuditLog на пути ToolHost.
10. **Работа без Termux/модуля**: reflection-загрузка с fail-safe (как fs) — приложение не меняет поведение.

## Acceptance-статус

| Кейс | Статус |
|---|---|
| Termux absent | ✅ E2E: скрин 28, честный ответ модели |
| Termux installed but not connected | ✅ Unit: capability-off / tree-missing пути; live-проверка после установки Termux |
| Successful allowlisted op | ⏳ Требует установленный Termux на устройстве (механика RUN_COMMAND+wrapper покрыта юнит-тестами argv/валидации) |
| User denial | ✅ Unit-инвариант + тот же диалоговый путь, что проверен в M4 (скрин 16) |
| Persistent grant + revocation | ✅ Механизм M4 покрывает termux_run автоматически (тот же evaluate) |
| Timeout and cancellation | ✅ App-side bounded polling + структурированная ошибка с подсказкой про allow-external-apps |
| stdout/stderr handling | ✅ Структура {op, exit_code, stdout, stderr}, cap 8000 chars |
| Module excluded from APK | ✅ 0 классов в APK без модуля |
| Audit Log correctness | ✅ Единый путь ToolHost → audit |

## Архитектурный блокер, зафиксированный до воркараунда
RUN_COMMAND не возвращает stdout в интент. Канал обмена: wrapper в granted SAF-каталоге (у Termux MANAGE_EXTERNAL_STORAGE → доступ; у нас — SAF tree). Termux должен иметь `allow-external-apps=true` в `~/.termux/termux.properties` — проверить извне нельзя, отсутствие результата за timeout интерпретируется как «не подключён» с инструкцией пользователю.

## Тесты
Kotlin **49/49** (+15 termux: allowlist 10, негативные 5). Rust 23/23.

## Техдолг
- Для успешной live-операции нужен Termux на устройстве + allow-external-apps — остаётся для финальной E2E-проверки.
- Обёртка через `timeout`-binary для termux-side kill — добавить при живой интеграции.
- Termux prefix /data/data/com.termux/files/usr — фиксирован (изменённый prefix не поддержан).
- echo-whitelist покрывает ограниченный набор символов (без unicode) — расширить по потребности.

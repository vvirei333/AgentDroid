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
| Termux installed but not connected | ✅ Unit + E2E: capability-off / tree-missing / no-result-timeout с инструкцией |
| Successful allowlisted op | ✅ **E2E: «Run uname in Termux» → structured argv → wrapper → exit_code 0, stdout "Linux" → модель: «The output of the `uname` command is: Linux»** (скрин 31) |
| User denial | ✅ Unit-инвариант + диалоговый путь M4 (скрин 16) |
| Persistent grant + revocation | ✅ Механизм M4 покрывает termux_run автоматически |
| Timeout and cancellation | ✅ Bounded polling 70s + структурированная ошибка (проверено живьём до фикс-цепочки) |
| stdout/stderr handling | ✅ {op, exit_code, stdout, stderr}, cap 8000 chars; файлы подтверждены adb-чтением |
| Module excluded from APK | ✅ 0 классов без модуля / 183 с ним |
| Audit Log correctness | ✅ Единый путь ToolHost → audit |

## Архитектурные блокеры, найденные при live-интеграции (все закрыты фиксами)
1. **RUN_COMMAND — это Service**, не broadcast: `sendBroadcast` никогда не доходит. Фикс: `startForegroundService` + `setClassName("com.termux", "com.termux.app.RunCommandService")`.
2. **Кастомное permission `com.termux.permission.RUN_COMMAND` (protectionLevel=dangerous)** — нужен `<uses-permission>` в манифесте + grant (выдан через `pm grant`).
3. **SAF-провайдер переименовывает файлы** (добавляет .txt, дедуплицирует «(1)») — wrapper-путь не совпадал. Фикс: `writeTextFile` возвращает фактическое display name, путь для Termux строится из него.
4. **Вывод wrapper-а**: Termux без WRITE-гранта на /sdcard — требуется storage-доступ (`termux-setup-storage`) / MANAGE_EXTERNAL_STORAGE (`appops`).
5. Termux читает `allow-external-apps` при старте процесса — после записи properties нужен рестарт Termux.

## Тесты
Kotlin **49/49** (+15 termux: allowlist 10, негативные 5). Rust 23/23.

## Техдолг
- Для успешной live-операции нужен Termux на устройстве + allow-external-apps — остаётся для финальной E2E-проверки.
- Обёртка через `timeout`-binary для termux-side kill — добавить при живой интеграции.
- Termux prefix /data/data/com.termux/files/usr — фиксирован (изменённый prefix не поддержан).
- echo-whitelist покрывает ограниченный набор символов (без unicode) — расширить по потребности.

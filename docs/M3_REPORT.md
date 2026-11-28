# M3 — Отчёт

Статус: **выполнен**. E2E-приёмка и негативный кейс пройдены на Redmi 10C (Android 16).

## Acceptance-тест (позитивный)
«Create an empty file named agent_test.txt» → модель вызвала `fs_create` → Permission Manager запросил подтверждение → SAF-пикер → юзер выбрал каталог (Download/AgentDroid — см. ограничение ниже) → грант сохранён → файл создан → **`ls` подтвердил: `/sdcard/Download/AgentDroid/agent_test.txt`, ровно 0 байт** → модель сообщила успех только после верифицированного результата. Скриншоты 12–15.

## Негативный кейс
Юзер нажал Deny в диалоге → в модель вернулся `{"error": "user denied permission for 'fs_create'"}` → модель: «I wasn't able to create the file … because permission was denied». Файл не создан (в каталоге только agent_test.txt). Скриншот 16.

## Изменения структуры
```
core/model/       НОВЫЙ модуль: Tool, ToolResult, RiskLevel (общие для app и tools/*)
tools/fs/         НОВЫЙ опциональный модуль: FsAccess (SAF), fs_list/fs_read/fs_create,
                  FsToolsProvider (reflection entry point)
app/permission/   PermissionManager: гранты ASK/DENY/ALLOW/ALLOW_SESSION,
                  persisted SAF tree URIs (takePersistableUriPermission)
app/ui/           ConfirmationUi диалог + OpenDocumentTree пикер; ToolHost в ChatViewModel
settings.gradle   УСЛОВНОЕ подключение :tools:fs через -Pagentdroid.fs
```

## Gradle-модульность (проверено)
- `assembleDebug -Pagentdroid.fs=false` → **0** классов `app.agentdroid.tools.fs` в APK (apkanalyzer)
- обычная сборка → **121** класс
- app грузит fs-инструменты рефлексивно; отсутствие модуля = tools не регистрируются (лог: "fs module not present")

## Тесты
- Rust: 23/23 (без изменений)
- Kotlin: 21/21 — PermissionManagerTest (8: deny-by-default, DENY блокирует, ALLOW без tree-grant → NeedsUser, session-grants не живут между процессами, revoke), FsToolsNegativeTest (4: все операции без гранта → error), Room 4, Redactor 5

## Безопасность
- Разрешения живут в Kotlin, вне контекста модели: evaluate() не принимает модель-контролируемых данных; единственный путь к исполнению — ToolHost.resolve → PermissionManager.evaluate → executeTool.
- Инструменты принимают только display name — путь вне granted tree невозможен by construction.
- SAF-гранты персистятся платформенно (takePersistableUriPermission), восстанавливаются при старте.

## Известные ограничения / техдолг (см. TECH_DEBT.md)
1. **Корень Download заблокирован платформой для SAF** (Android 11+ privacy) — acceptance сделан в Download/AgentDroid (подкаталог, созданный пользователем в пикере). Для прямого Download нужен MediaStore.Downloads — M4.
2. Политика Allow/ASK выбирается юзером в диалоге, но UI пока не даёт выбора "Always allow" — каждый Mutating-вызов спрашивает (безопасно по умолчанию, но неудобно).
3. fs_read ограничен 256 KB, текстовые файлы only.
4. Сессия одна; список сессий — M4/M5.
5. Решение юзера не логируется в отдельный audit-log (только AppLog строки) — полноценный Activity-журнал M4.

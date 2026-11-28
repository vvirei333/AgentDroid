# M4 — Отчёт

Статус: **выполнен**. Все приоритеты реализованы, E2E-проверки на Redmi 10C.

## Реализовано (по приоритетам заказчика)

1. **ALLOW_PERSISTENT** — `PermissionManager.setPolicy/getPolicy(ToolPolicy(grant, scopes))`. Scope-привязка: fs-инструменты физически ограничены granted SAF trees; `downloads_create` — только коллекция MediaStore.Downloads + capability switch. Грант одного инструмента не перетекает в другой (unit-тест). `Sensitive`-инвариант: никогда не пре-грантован (unit-тест), DENY всегда сильнее.
2. **Trust Screen** (Settings → Autonomous Mode): политики по каждому инструменту с циклической сменой (Confirm → Persistent → Deny), список granted-каталогов с Revoke, capability-переключатель MediaStore Downloads.
3. **MediaStore Downloads**: `downloads_create` (API 29+), IS_PENDING lifecycle, publish + verify размера. Обходит платформенный запрет SAF-гранта на корень Download.
4. **Audit Log**: Room (`audit_events`), запись TOOL_REQUESTED / GRANT_SET / EXECUTED / DENIED / TREE_REVOKED; вкладка Activity с хронологией. Модель не имеет пути записи.
5. **Тесты отзыва/рестарта**: persistent грант выживает новый инстанс; session — нет; revokeTrees → NeedsUser; capability persists. Kotlin 25/25.

## E2E-доказательства (Redmi 10C)
- Диалог «Deny / Allow / Always» (скрин 17) → Always → `persistent_test.txt` создан (скрин 18, ls: 0 bytes)
- Повторный запрос — **без диалога**, файл `persistent_test2.txt` создан (скрин 19)
- Trust Screen: политики, каталог `primary:Download/AgentDroid` + Revoke, MediaStore switch (скрин 20)
- `downloads_create`: первый вызов → диалог → Always → файл в Download (MediaStore row, is_pending=0), повтор — без диалога (скрин 21)
- Activity tab: полная цепочка TOOL_REQUESTED → GRANT_SET → EXECUTED (confirmed) → EXECUTED (viaPersistentGrant=true) (скрин 22)
- **Revoke**: Revoke в Settings → следующий `fs_create` → `NeedsUser(no platform access granted yet)` при живом persistent-гранте (скрин 23)

## Найденные и исправленные архитектурные баги
1. **Два инстанса PermissionManager** (ChatViewModel и TrustSection) — revoke в UI не влиял на ToolHost. Исправлено синглтоном `PermissionManager.get(context)` с restore при первом создании.
2. **MediaStore IS_PENDING**: без publish-апдейта файл невидим и позже удаляется системой; без открытия стрима — row без backing-файла. Оба случая покрыты: insert → write+flush → publish → verify size.

## Известные ограничения
- Scopegranularity: каталоги — единый набор (последний granted tree); per-directory разные права — M5.
- "Always" не предлагается в диалоге с SAF-пикером (нужно повторное подтверждение после первой выдачи каталога) — осознанно, UX-долг.
- Audit не экспортируется наружу, только in-app (200 последних).
- Autonomous-режим не включает/выключает гранты пачкой — управления per-tool; пакетный "trust preset" — M5.

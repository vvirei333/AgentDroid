# M5 — Отчёт (Trust UX)

Статус: **выполнен**. E2E на Redmi 10C.

## Реализовано (по пунктам заказчика)

1. **Per-directory scopes**: множественные SAF-деревья (`listTreeGrants`), индивидуальный revoke каталога (`revokeTree` + `releasePersistableUriPermission`), опциональный аргумент `directory` в fs_list/fs_read/fs_create — выбор дерева по метке пути. Неизвестная метка → явная ошибка, **никогда не fallback** на другой каталог (unit-тест `unknown directory label never resolves`).
2. **Batch trust presets**: Conservative (только чтение), Balanced (чтение+запись, новые capability спрашивают), Advanced. Пресеты — явные списки (tool → grant), без wildcard.
3. **Предпросмотр перед применением**: диалог с описанием + полным списком «инструмент → грант» + пометкой про Sensitive (скрин 24).
4. **Revoke all trust одним действием** — сброс всех политик в ASK, отзыв всех деревьев, выключение всех capabilities — тоже с предпросмотром (скрин 26→27).
5. **Проверки перезапуска/отзыва**: unit — persistent выживает рестарт, session нет, revoke-all сбрасывает всё; E2E — force-stop → все гранты восстановлены (скрин 25), revoke-all → всё в «Confirm each time» (скрин 27).

## Тесты
Kotlin **34/34** (+9 новых: пресеты 5, revoke-all 1, per-directory 4, негативные fs 4 обновлены). Rust 23/23.

## E2E-скриншоты
24 — preview пресета Balanced; 25 — гранты после force-stop; 26/27 — revoke-all preview и результат; 20 — trust screen с деревом и capability.

## Архитектурные находки
- `releasePersistableUriPermission` — метод ContentResolver, не Context (мелочь, но компилятор поймал).

## Техдолг
- Пресеты не показывают diff с текущим состоянием (показывают целевое) — приемлемо, список мал.
- Sensitive-инструментов пока нет в реестре (инвариант покрыт тестами, включится с Termux/Accessibility).
- Пресеты не включают capability-переключатели (MediaStore) — сознательно: это отдельные платформенные опции, юзер включает сам.

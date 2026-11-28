# AgentDroid — технический долг (M1)

Фиксируется честно; пункты не считаются реализованными, пока не закрыты.

## Ядро / Rust

1. **Бюджет контекста по токенам** — в M1 `ContextComposer` ограничивает историю количеством сообщений (`max_history`), не токенами. Необходимо: token-aware компоновка с truncation и подсчётом стоимости.
2. **Отсутствие Rust-тестов HTTP-транспорта end-to-end** — SSE-парсер покрыт fixture-тестами, но живой запрос не тестируется (нет mock-сервера в CI). Добавить wiremock/httptest.
3. **CompatProfile не детектируется автоматически** — в M1 всегда `LENIENT` (`stream_options` не отправляется → OpenAI не возвращает usage в стриме). Нужна авто-детекция или выбор профиля в Settings.
4. **Токен cancellation в ChatStream отдельный от provider-задачи** — `ChatStream.cancel()` отменяет токен задачи; при отмене через `ChatRuntime.cancel(request_id)` поток событий тоже доходит, но жизненный цикл двух механизмов нужно унифицировать в M2.
5. **panic = "abort" в release** — паника в Rust уронит процесс приложения. В M2 добавить catch_unwind на границе задач стриминга.

## Android / Kotlin

6. **Одна активная сессия** — `getOrCreateSession()` всегда возвращает последнюю сессию; списка сессий, переключения и очистки нет (план: M2/M3).
7. **Ключ в памяти при стриминге** — ключ расшифровывается на весь период запроса; токен-проксирование (не выпускать ключ за пределы формирования запроса) — M2.
8. **Keystore-тесты не выполняются в JVM/Robolectric** — AndroidKeyStore недоступен в Robolectric; store протестирован только вручную на устройстве. Нужен instrumented-тест (androidTest).
9. **Throttle обновления чата (каждый 8-й delta)** — рудиментарный; нужен flow debounce/conflate и стрим прямо в UI-состояние.
10. **Нет UI-тестов Compose** — screen-логика не покрыта.
11. **Room `fallbackToDestructiveMigration`** — при изменении схемы данные будут уничтожены; убрать до первого публичного релиза.
12. **Генерация биндингов на host-платформе** — `uniffi-bindgen generate --library` с Android .so на Windows молча не работает; используем host-cdylib. В CI (Linux) — то же самое с host .so. Задокументировано в scripts/build-rust.sh.

## Процесс

13. **Нет CI** — GitHub Actions matrix (Rust тесты + Android сборка) — M2.
14. **exportSchema для Room включён, но каталог схем не настроен** — добавить `room.schemaLocation` при первом изменении схемы.

## M4–M6 (добавлено)

15. **Termux**: allowlist ограничен 5 ops без unicode в echo; termux-side `timeout`-обёртка и изменение prefix — при расширении; cp/erase дубликатов wrapper-файлов (`.txt`, `(N)`) — чистка при deploy.
16. **Медиа-диалог вместо All-files** для Termux на некоторых прошивках — задокументировано в M6_REPORT; MANAGE_EXTERNAL_STORAGE через appops требует adb (или инструкцию юзеру в UI).
17. **Audit viewer** показывает 200 последних, без экспорта/фильтров.
18. **Пресеты не показывают diff** с текущим состоянием; capability-переключатели в пресеты сознательно не входят.
19. **fs_read** — только текст ≤256 KB; бинарные файлы — по потребности.
20. **FallbackToDestructiveMigration** в Room (v2) — убрать до публичного релиза.

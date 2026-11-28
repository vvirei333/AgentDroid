# AgentDroid 0.1.2 — release notes

**Дата:** 2026-11-29 · **versionCode:** 3 · **versionName:** 0.1.2
**APK:** `AgentDroid-0.1.2.apk` · **Размер:** 8 123 201 байт (8.12 МБ)
**SHA-256:** `E23E61A371B5A14A8EC2B4C76D53E7BCC9257DDB4BFCDC07BD0150CE22D36951`

Подпись: debug keystore (как и 0.1.0). Для установки вручную этого достаточно;
для магазина нужен нормальный release key — см. `docs/TECH_DEBT.md`.

Требования: Android 8.0+ (`minSdk 26`), armeabi-v7a не поддерживается — нужен
arm64-девайс (`arm64-v8a`) или x86_64-эмулятор.

## Установка

```bash
adb install -r AgentDroid-0.1.2.apk
```

Если стоит 0.1.0/0.1.1 — обновление поверх без потери настроек и сессий
(подпись та же). API-ключ лежит в Keystore и при обновлении сохраняется.

## Что нового

### Агент управляет телефоном (с разрешения)

Три новых действия, каждое — через диалог подтверждения с кнопками
**Запретить / Разрешить / Всегда**:

- **`open_url`** — открыть ссылку в браузере (только http/https).
- **`list_apps` + `open_app`** — найти и запустить установленное приложение.
- **`set_alarm`** — поставить будильник («сделай будильник на 7:45»).

«Всегда» даёт постоянное разрешение **только на эту цель**: на конкретный сайт,
на конкретное приложение или на будильники. Разрешение на WhatsApp не открывает
Telegram, а разрешение на сайт не открывает приложения. Модель не может выдать
себе разрешение — кнопка есть только в диалоге, и всё попадает в журнал.

Подробно: [DEVICE_ACTIONS.md](DEVICE_ACTIONS.md).

### Язык интерфейса

- Переключатель **English / Русский** в Настройках. Работает мгновенно, без
  перезапуска и без пересоздания экрана: можно переключить прямо во время
  ответа модели, стрим не порвётся.
- Язык интерфейса не зависит от языка системы — телефон может быть на
  английском, приложение на русском.
- Переведено всё: вкладки, чат, пустой чат, шторка сессий, диалоги разрешений,
  пресеты доверия с описаниями, журнал действий, настройки.
- Язык ответов модели переключатель не меняет — это задаётся системным промптом.

### Настройки

- Чипы популярных моделей (`gpt-4o-mini`, `gpt-4o`, `openai/gpt-4o-mini`,
  `claude-3-5-sonnet`, `llama3.1:8b`) — поле модели осталось свободным.
- Слайдер температуры 0.0–2.0 с шагом 0.05 вместо ввода числа.
- Кнопка **Проверить подключение**: дёргает `GET {base}/models` с сохранённым
  ключом и показывает результат. Токены не тратятся.

### Чат

- Иконочный топбар: сессии / поделиться / новый чат — больше не расползается на
  длинных переводах.
- Кнопка отправки: залитая, когда есть текст, и полупрозрачная, когда пусто.
- Пустой чат: подсказки-примеры, тап подставляет текст в поле ввода.
- Токены по сообщению скрыты по умолчанию и появляются по тапу на сообщение.
- Шторка сессий: строка «Новый чат», активная сессия подсвечена и помечена.

### Исправления

- **Критично для релиза:** в 0.1.0 релизный APK был без файловых и Termux
  инструментов — R8 вырезал провайдеры, которые грузятся по имени класса.
  Добавлены keep-правила; в 0.1.2 все 11 инструментов на месте (в debug-сборке
  баг не проявлялся, поэтому не был замечен раньше).
- Будильник через Google Clock падал с `SecurityException` — добавлены
  `<queries>` (видимость пакетов на Android 11+) и
  `com.android.alarm.permission.SET_ALARM`; если часы всё равно откажут,
  приложение открывает экран будильника с уже подставленным временем.
- Аудит больше не показывает английские коды решений в русском интерфейсе.
- Чип «Продвинутый» больше не переносится на три строки.

## Проверено на устройстве

Redmi 10C (`220333QNY`), Android 16 / SDK 36, 720×1650:

- установка релизного APK с нуля и поверх, запуск, отсутствие крашей R8;
- список инструментов (11): `get_device_info`, `list_apps`, `open_url`,
  `open_app`, `set_alarm`, `fs_list`, `fs_read`, `fs_create`, `downloads_create`,
  `termux_status`, `termux_run`;
- чат со стримингом через OpenRouter, реальный вызов инструмента, журнал
  действий, диалог разрешений;
- смена языка EN ⇄ RU на всех экранах, сохранение языка после перезапуска;
- будильник на 7:45 реально создан (системное уведомление часов),
- ссылка открыта в браузере, приложение запущено, повторный запуск того же
  приложения прошёл без диалога (постоянное разрешение на этот package).

Юнит-тесты: Kotlin 66/66 (13 новых — device actions и точечные гранты), Rust 23/23.

## Известные ограничения

- Debug-подпись (не для магазина).
- Системные диалоги Android остаются на языке системы.
- Токен-бюджет контекста считается по числу сообщений, не по токенам.
- Полный список: `docs/TECH_DEBT.md`.

---

## GitHub release body (English, ready to paste)

```
AgentDroid 0.1.2 — device actions with per-target permissions, UI language switch, release-build tool fix.

Added:
- Device actions, each confirmed by the user and optionally permanent for that one target:
  open_url (browser), list_apps + open_app (launch installed apps), set_alarm (system clock app)
- English / Русский UI language switcher in Settings (applies instantly, independent of system locale)
- Model quick-pick chips, temperature slider, "Test connection" (GET /models, no tokens spent)
- Example prompts in the empty chat, new-chat row and current-session highlight in the sessions sheet

Changed:
- Icon-only top bar, filled send button when text is present, per-message token counts on tap

Fixed:
- Release APK was missing fs_* and termux_* tools: R8 stripped providers that are
  resolved by class name at runtime. Keep rules added; release build now ships all 11 tools.
- Device actions were dead on Android 14+: added the missing <queries> (package visibility)
  entries and com.android.alarm.permission.SET_ALARM; set_alarm falls back to opening the
  clock app with the time prefilled instead of failing silently.
- Audit decision strings no longer leak English into the Russian UI.

APK: AgentDroid-0.1.2.apk (8.12 MB), minSdk 26, arm64-v8a + x86_64, debug-signed.
SHA-256: E23E61A371B5A14A8EC2B4C76D53E7BCC9257DDB4BFCDC07BD0150CE22D36951
```

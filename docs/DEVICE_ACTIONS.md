# Device & daily actions: браузер, приложения, будильник, календарь, карты

Базовые действия добавлены в 0.1.2, daily-driver набор — в 0.1.11. Модель
может действовать на телефоне, но каждое действие проходит через диалог
подтверждения и (по желанию пользователя) становится постоянным разрешением
**только для конкретной цели**.

## Инструменты

| Инструмент | Риск | Что делает | Цель гранта (target) |
|-----------|------|-----------|----------------------|
| `open_url(url)` | Sensitive | `ACTION_VIEW` для http(s)-ссылки в браузере по умолчанию | хост, напр. `youtube.com` |
| `list_apps()` | ReadOnly | список запускаемых приложений: label + package (до 150) | — |
| `open_app(package, label?)` | Sensitive | запуск launcher-activity установленного приложения | package, напр. `com.google.android.youtube` |
| `set_alarm(hour, minute, label?)` | Sensitive | `AlarmClock.ACTION_SET_ALARM` (SKIP_UI), создаёт будильник в системных часах | `alarm` (один бакет) |
| `search_web(query)` | Sensitive | открывает поиск DuckDuckGo в браузере; агент **не читает** выдачу | query (до 60 символов) |
| `web_fetch(url)` | ReadOnly | загружает одну публичную http(s)-страницу и возвращает очищенный текст (до 12k) | — |
| `create_calendar_event(title, start, duration_minutes?, location?, description?)` | Sensitive | `ACTION_INSERT` в календарь с заполненными полями; пользователь сохраняет сам | `calendar` |
| `share_text(text, subject?)` | Sensitive | системный share sheet; приложение выбирает и отправляет пользователь | — |
| `open_maps(query)` | Sensitive | `geo:` в приложении карт, иначе Google Maps в браузере | query |
| `get_device_status()` | ReadOnly | батарея, зарядка, сеть, экран, медиа-громкость и режим звонка | — |

## Как устроено разрешение

1. Модель вызывает инструмент, `ToolTargets` вычисляет target **из уже
   провалидированных аргументов** (`DeviceActionValidation`): схема http/https,
   формат package, диапазоны hour/minute. Невалидные аргументы не доходят до
   разрешений — инструмент сразу возвращает ошибку.
2. `PermissionManager.evaluate(tool, risk, hasPlatformGrant, target)`:
   - `DENY` на уровне инструмента побеждает всегда;
   - иначе смотрится грант `(tool, target)` — постоянный или сессионный;
   - иначе Sensitive требует живого подтверждения.
3. В диалоге пользователь видит конкретную цель (URL, «YouTube
   (com.google.android.youtube)», «07:45») и выбирает: Запретить / Разрешить
   (один раз) / Всегда (только эта цель).
4. «Всегда» пишет `target_<tool>\u0000<target>` в prefs
   (`agentdroid_permissions`), сессионный вариант живёт в памяти. «Отозвать все
   права» в Настройках чистит и их.

Гарантии:

- постоянный грант на WhatsApp **не** открывает Telegram и **не** открывает
  URL — ключ включает и инструмент, и цель;
- модель не может создать грант: `setTargetGrant` вызывается только из UI;
- аргументы, из которых строится target, проходят allowlist-валидацию.

## Platform visibility (Android 11+)

Без `<queries>` в манифесте `resolveActivity`/`queryIntentActivities` возвращают
пусто, и инструменты выглядят сломанными. В манифесте объявлены:

- `MAIN`/`LAUNCHER` — для `list_apps` и `open_app`;
- `VIEW` + схемы `http`/`https` — для `open_url`;
- `SET_ALARM` — для `set_alarm`;
- `INSERT` + `vnd.android.cursor.dir/event` — для календаря;
- `SEND` + `text/plain` — для share sheet;
- `VIEW` + `geo` — для карт.

## Будильник: почему нужен `com.android.alarm.permission.SET_ALARM`

Google Clock (`com.google.android.deskclock.HandleSetApiCalls`) требует
`com.android.alarm.permission.SET_ALARM` (normal) — без него `startActivity`
падает с `SecurityException`, что и было поймано на устройстве. Разрешение
объявлено в манифесте. Если приложение часов всё равно откажет, инструмент
повторяет интент с `EXTRA_SKIP_UI=false`: открывает экран создания будильника с
заполненным временем, и пользователь сохраняет его сам; в результате модели
возвращается `{"alarm_set":false,"clock_app_opened":true}`, чтобы она не врала
о успехе.

## Daily-driver tools (0.1.11)

- **`search_web`** — намеренно только открывает поиск в браузере и возвращает
  `{"opened":true,...}`. Он не притворяется, что прочитал выдачу: модель
  обязана сказать пользователю, что браузер открыт. Для чтения конкретной
  страницы есть `web_fetch`.
- **`web_fetch`** — SSRF-защита: только http(s), максимум 4 редиректа, каждый
  хост резолвится и проверяется; loopback, private, link-local, CGNAT и
  multicast блокируются, URL с логином/паролем тоже. Тело ограничено 1.5 MB,
  текст — 12k символов, скрипты/стили удаляются. Это read-only инструмент, но
  он ходит в сеть, поэтому в Conservative требует подтверждения.
- **Календарь** — принимает локальное `YYYY-MM-DDTHH:mm`, длительность 5–1440
  минут, открывает системный редактор с title/start/end/timezone. Ничего не
  сохраняется в обход UI.
- **Share** — `ACTION_SEND` + chooser, без `SEND_SMS` и без разрешений на
  контакты; отправителя и получателя выбирает пользователь.
- **Карты** — `geo:0,0?q=...`; если приложения карт нет, открывается
  Google Maps в браузере (`fallback_browser=true`).
- **Статус** — `BatteryManager`, `ConnectivityManager` (normal permission
  `ACCESS_NETWORK_STATE`), `AudioManager`, `PowerManager`; только чтение.

Новых dangerous-разрешений нет. `search_web`, календарь, share и карты —
Sensitive и всегда проходят живое подтверждение, если пользователь не выдал
target-грант на конкретный запрос/календарь.

## Проверено на устройстве (Redmi 10C, Android 16)

- «set an alarm for 7:45» → диалог → будильник реально создан (системное
  уведомление «До звонка будильника 7 часов …»);
- «open youtube.com» → диалог с URL → браузер открыл страницу;
- «open the youtube app» → `list_apps` → диалог «YouTube
  (com.google.android.youtube)» → «Всегда» → приложение запущено; повторный
  запрос выполняется без диалога (`Allow(viaPersistentGrant=true)` в логе).
- 0.1.11 smoke на устройстве: `get_device_status` вернул процент батареи и
  media_percent; `web_fetch("https://example.com")` вернул «Example Domain» и
  title; календарь открыл редактор с `AgentDroid test`; карты, share sheet и
  поиск в браузере открылись без ActivityNotFoundException (4/4 intent tests).

## Ограничения

- `open_url` не умеет открывать `intent://`, `tel:`, `content:` — намеренно;
- `open_app` запускает только launcher-activity (не произвольные компоненты);
- `set_alarm` не читает и не удаляет существующие будильники (только создаёт);
- точечные гранты видны в Trust Screen (раздел «Разрешено навсегда: сайты и
  приложения») и снимаются по одному; аудит показывает и выдачу, и отзыв
  (`docs/screenshots/46_audit_device_actions.png`).

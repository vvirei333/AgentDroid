# Device actions: браузер, приложения, будильник

Добавлено в 0.1.2. Модель может действовать на телефоне, но каждое действие
проходит через диалог подтверждения и (по желанию пользователя) становится
постоянным разрешением **только для конкретной цели**.

## Инструменты

| Инструмент | Риск | Что делает | Цель гранта (target) |
|-----------|------|-----------|----------------------|
| `open_url(url)` | Sensitive | `ACTION_VIEW` для http(s)-ссылки в браузере по умолчанию | хост, напр. `youtube.com` |
| `list_apps()` | ReadOnly | список запускаемых приложений: label + package (до 150) | — |
| `open_app(package, label?)` | Sensitive | запуск launcher-activity установленного приложения | package, напр. `com.google.android.youtube` |
| `set_alarm(hour, minute, label?)` | Sensitive | `AlarmClock.ACTION_SET_ALARM` (SKIP_UI), создаёт будильник в системных часах | `alarm` (один бакет) |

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
- `SET_ALARM` — для `set_alarm`.

## Будильник: почему нужен `com.android.alarm.permission.SET_ALARM`

Google Clock (`com.google.android.deskclock.HandleSetApiCalls`) требует
`com.android.alarm.permission.SET_ALARM` (normal) — без него `startActivity`
падает с `SecurityException`, что и было поймано на устройстве. Разрешение
объявлено в манифесте. Если приложение часов всё равно откажет, инструмент
повторяет интент с `EXTRA_SKIP_UI=false`: открывает экран создания будильника с
заполненным временем, и пользователь сохраняет его сам; в результате модели
возвращается `{"alarm_set":false,"clock_app_opened":true}`, чтобы она не врала
о успехе.

## Проверено на устройстве (Redmi 10C, Android 16)

- «set an alarm for 7:45» → диалог → будильник реально создан (системное
  уведомление «До звонка будильника 7 часов …»);
- «open youtube.com» → диалог с URL → браузер открыл страницу;
- «open the youtube app» → `list_apps` → диалог «YouTube
  (com.google.android.youtube)» → «Всегда» → приложение запущено; повторный
  запрос выполняется без диалога (`Allow(viaPersistentGrant=true)` в логе).

## Ограничения

- `open_url` не умеет открывать `intent://`, `tel:`, `content:` — намеренно;
- `open_app` запускает только launcher-activity (не произвольные компоненты);
- `set_alarm` не читает и не удаляет существующие будильники (только создаёт);
- точечные гранты видны в Trust Screen (раздел «Разрешено навсегда: сайты и
  приложения») и снимаются по одному; аудит показывает и выдачу, и отзыв
  (`docs/screenshots/46_audit_device_actions.png`).

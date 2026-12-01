# AgentDroid — Handoff для следующего агента

Дата передачи: 2026-12-01 (v0.1.12 собрана; M13/M13.5/M14/M15/M16 закрыты). Прочитай это, потом docs/ARCHITECTURE.md, docs/COMPATIBILITY.md, docs/M12_REPORT.md и docs/M*_REPORT.md.

## 1. Что это и где

**AgentDroid** — открытая агентная платформа для Android: BYOK (ключ юзера),
без backend, Rust-ядро + Kotlin-платформа. Пользователь задаёт границы
доверия, агент работает внутри них autonomously; модель физически не может
выдать себе разрешения.

- Локальный репо: `F:\My Projects\AgentDroid` (Windows, Git Bash)
- GitHub: `https://github.com/vvirei333/AgentDroid` (аккаунт vvirei333, gh CLI авторизован)
- **v0.1.12** (versionCode 13) — текущая сборка: phone essentials
  (`set_timer`, `open_dialer`, `compose_sms`, `open_settings`), 219 JVM.
  APK — `dist/AgentDroid-0.1.12.apk`, ноты — `docs/RELEASE_0.1.12.md`,
  SHA-256 — `7FA718E359A581AB7DA1A294DA4CEEB13EC6484E13C35DB872EAED207223B049`,
  размер `8,256,889` байт. Опубликован 2026-12-01:
  https://github.com/vvirei333/AgentDroid/releases/tag/v0.1.12; CI
  [46568068507](https://github.com/vvirei333/AgentDroid/actions/runs/46568068507)
  — 219 JVM и 9/9 instrumented на API 35.
- Предыдущий опубликованный: **v0.1.11** (тег `v0.1.11`) — daily-driver tools
  (`search_web`, `web_fetch`, `create_calendar_event`, `share_text`,
  `open_maps`, `get_device_status`), 215 JVM + 9 instrumented. APK —
  `dist/AgentDroid-0.1.11.apk`, ноты — `docs/RELEASE_0.1.11.md`,
  SHA-256 — `784A367E4FEADBE2A520AFAEBA9357CEFA4340505C7E70CA185BB33E2D7EE823`,
  размер `8,256,757` байт:
  https://github.com/vvirei333/AgentDroid/releases/tag/v0.1.11.
- Предыдущий опубликованный: **v0.1.10** (тег `v0.1.10`, Plugin SDK).
- **v0.1.8** (versionCode 9) опубликована 2026-11-29: `dist/AgentDroid-0.1.8.apk`,
  ноты — `docs/RELEASE_0.1.8.md`, отчёт — `docs/M12_REPORT.md`. Это
  Material 3 проход по UI + настройки темы; тесты 120/120 и Rust 23/23.
  Тег `v0.1.8`, релиз: https://github.com/vvirei333/AgentDroid/releases/tag/v0.1.8,
  SHA-256 APK — `05786123D5A4F1E2258BAAA1D911EC5F5F824443AE688E54AD5342A0EA62E62D`.
  История и теги опубликованного: `CHANGELOG.md`,
  `v0.1.0`, `v0.1.2`, `v0.1.3`, `v0.1.4`, `v0.1.5`, `v0.1.6`, `v0.1.7`, `v0.1.8`.
- main: M13/M13.5/M14/M15/M16 закрыты. M16 — phone essentials: таймер,
  звонилка с номером, SMS-композер и быстрые системные настройки. 219 JVM-тестов,
  4/4 device smoke на Redmi 10C; release APK —
  `app/build/outputs/apk/release/app-release.apk`, 0.1.12. Следующий шаг —
  M7 (DeX/desktop) и новые daily-driver сценарии.
- **Лицензия: Apache-2.0** (`LICENSE`, `NOTICE`, аудит зависимостей —
  `docs/THIRD_PARTY_LICENSES.md`).
- Опубликованы: **v0.1.4** (полировка Trust + UX чата, APK на GitHub Releases)
  и **v0.1.5** (действия на экране: `screen_tap`, `screen_type`,
  `screen_scroll`; отдельный тумблер, подтверждение на каждую подпись,
  target-гранты `screen_tap → "Settings"` отзываются по одному). 0.1.5
  собрана и проверена на устройстве 2026-11-29, APK —
  `dist/AgentDroid-0.1.5.apk`, ноты — `docs/RELEASE_0.1.5.md`.
- **0.1.7** (versionCode 8) опубликована 2026-11-29 — `fs_copy`, `fs_move`,
  `fs_tree` (копирование через ContentResolver: `copyDocument` не поддержан
  провайдером), `clipboard_read` / `clipboard_write`; APK —
  `dist/AgentDroid-0.1.7.apk`, ноты — `docs/RELEASE_0.1.7.md`.
- Пользователь: русскоязычный, общается неформально ("бро"), хочет честные
  отчёты (что сделано/что нет), фикс архитектурных блокеров ДО воркараундов,
  отчёт по каждому milestone (implementation/tests/E2E evidence/limitations/debt)

## 2. Статус майлстоунов

| M | Содержимое | Статус |
|---|-----------|--------|
| M1 | Rust runtime + UniFFI, streaming chat, Room, Keystore | ✅ |
| M2 | Agent loop, Tool Registry, tool-call parsing, ToolHost (pull-based), limits | ✅ E2E: авто-вызов get_device_info |
| M3 | PermissionManager, SAF file tools, persisted URI grants, негативные security-тесты | ✅ E2E: agent_test.txt 0 bytes |
| M4 | ALLOW_PERSISTENT scoped, Trust Screen, MediaStore Downloads, Audit Log | ✅ E2E: persistent + revoke |
| M5 | Per-directory scopes, trust presets с preview, revoke-all | ✅ E2E |
| M6 | Termux optional module: allowlist (uname/whoami/df/echo/ls), structured argv | ✅ E2E: uname → "Linux" через агента |
| M7-lite | Мульти-сессии, rename/delete, copy, export/share, retry, onboarding | ✅ E2E |
| i18n | EN/RU переключатель языка, независимость от локали системы, полный перевод UI | ✅ E2E (оба языка) |
| UX-проход | иконочный топбар, примеры в пустом чате, токены по тапу, слайдер температуры, чипы моделей, «Проверить подключение» | ✅ E2E |
| Device actions | `open_url`, `list_apps`, `open_app`, `set_alarm` + точечные гранты (сайт/app/alarm), «Всегда» = только эта цель | ✅ E2E: будильник 7:45 создан, YouTube открыт с «Всегда» и во второй раз без диалога |
| — | Релиз v0.1.0 (APK на GitHub Releases, R8, debug-signed) | ✅ |
| — | Релиз v0.1.2: i18n + UX + фикс R8-обрезки инструментов | ✅ собран, проверен |
| M7 | DeX/desktop UX (multi-panel, shortcuts) | ❌ НЕ НАЧАТ |
| M8 | Accessibility: `read_screen` (optional module, read-only, пароли маскируются) | ✅ E2E: прочитан экран системных настроек, релизный APK |
| M10 | Файлы: `fs_delete` / `fs_rename` / `fs_mkdir` + относительные подпути, удаление — Sensitive по пути | ✅ E2E: папка `probe`, `notes.txt` («hi»), переименование, удаление |
| M11 | Файлы-2: `fs_copy`, `fs_move` (Sensitive, без «Всегда»), `fs_tree`; буфер обмена `clipboard_write` / `clipboard_read` | ✅ E2E: hello.txt→hello2.txt=9 байт, move в moved.txt, tree, Hello42 записан и прочитан |
| M9 | Действия на экране: `screen_tap` / `screen_type` / `screen_scroll`, второй тумблер, грант на подпись | ✅ E2E: тап по «Settings», ввод `hello`, скролл, «Всегда» → отзыв гранта |
| M12 | Material 3 UI: TopAppBar, ListItem, ModalBottomSheet, segmented buttons, цветовые роли, тема System/Light/Dark + Material You | ✅ E2E: светлая/тёмная тема, все 3 вкладки, шторка сессий, диалоги; скриншоты 72–78 |
| M13 | Стабилизация: Apache-2.0, аудит зависимостей, матрица совместимости, API28-тесты, CI | ✅ лицензия, COMPATIBILITY, 31 API28-тест, Room singleton, instrumented 5/5, CI с эмулятором, release-подпись, Room-миграции 1→2 + schema export |
| M13.5 | Заморозка tool/plugin API: `ToolSpec` v1, манифест v1 + кодек, host-side извлечение target, APK-подпись как корень доверия | ✅ API v1, манифест, loader и AIDL-контракт покрыты тестами |
| M14 | Plugin SDK: загрузчик, discovery, bound service, trust UI, примеры | ✅ E2E на Redmi: sample `echo_say` через Binder, enable/disable, signer change, tool в Trust; 207 JVM + 9 instrumented |
| M15 | Daily-driver tools: `search_web`, `web_fetch`, `create_calendar_event`, `share_text`, `open_maps`, `get_device_status` | ✅ smoke на Redmi: статус, example.com, календарь, карты, share, поиск; 215 JVM + 9 instrumented |
| M16 | Phone essentials: `set_timer`, `open_dialer`, `compose_sms`, `open_settings` | ✅ smoke на Redmi: таймер 2 мин создан (виден отсчёт), звонилка и SMS с `+79991234567`, Wi-Fi настройки; 219 JVM, 4/4 device |

## 3. Архитектура (читай docs/ARCHITECTURE.md полностью)

### Разделение (критично, не ломать)
- **Rust** (`rust/`): agent loop, provider transport (SSE), canonical
  `CoreMessage`, Tool Registry. НЕ знает про Android.
- **Kotlin**: все инструменты (нужны Android API), PermissionManager,
  UI, Room, Keystore. **ToolHost — единственный путь исполнения инструментов**.
- **UniFFI**: pull-based потоки (`ChatStream.nextEvent()` suspend), НЕ callback
  интерфейсы как аргументы — uniffi-rs#2797 (known bug), обходим событиями.

### Поток выполнения
```
UI → ChatViewModel.send → FfiChatClient.send → Rust ChatRuntime.send_message
  → (Rust) agent loop: provider.stream → tool_use events
  → ChatEvent.ToolRequested → Kotlin ToolHost.resolve
      → PermissionManager.evaluate → (dialog/SAF) → tool.execute
  → ChatStream.completeToolCall(callId, result, isError) → Rust продолжит loop
  → Done → модель отвечает юзеру
```

### Ключевые файлы
- `rust/agentdroid-ffi/src/lib.rs` — FFI boundary, agent loop (`run_agent_loop`),
  TurnSink, LoopCore (pending tools)
- `rust/providers/src/openai_compatible.rs` — SSE parse, tool-call deltas,
  `build_request_body`, CompatProfile (LENIENT default)
- `app/.../ui/ChatViewModel.kt` — ToolHost impl, sessions, audit
- `app/.../permission/PermissionManager.kt` — SINGLETON (`PermissionManager.get(context)`),
  ToolPolicy(grant, scopes), evaluate(). Sensitive никогда не пре-грантован;
  DENY проверяется ДО Sensitive-ветки.
- `app/.../core/tools/DeviceActions.kt` — device actions на системных интентах
  (ACTION_VIEW / getLaunchIntentForPackage / AlarmClock.ACTION_SET_ALARM).
  `ToolTargets.kt` — target для точечного гранта СТРОГО из провалидированных
  аргументов (`DeviceActionValidation`); `PermissionManager.evaluate(tool, risk,
  hasGrant, target)` → грант `(tool, target)` проверяется до Sensitive-ветки,
  `DENY` остаётся выше. Диалог показывает цель (URL / «YouTube (package)» / 07:45).
  Гранты `(tool, target)` перечислены и отзываются по одному в Trust Screen
  (`TrustSection.kt`, раздел «Разрешено навсегда»); `revokeAllTrust` чистит все.
  **Важно**: без `<queries>` в манифесте (MAIN/LAUNCHER, VIEW http/https,
  SET_ALARM) resolveActivity на Android 11+ возвращает null — инструменты
  «не находят» часы, браузер и приложения; плюс нужен
  `com.android.alarm.permission.SET_ALARM`, иначе Google Clock кидает
  SecurityException (оба бага пойманы на устройстве 2026-11-29).
- `tools/fs`, `tools/termux`, `tools/accessibility` — optional модули, reflection loading
  (FsToolsProvider/TermuxToolsProvider/AccessibilityToolsProvider), exclusion через
  `-Pagentdroid.fs=false`, `-Pagentdroid.termux=false`, `-Pagentdroid.accessibility=false`.
  **Важно 1**: app/build.gradle.kts должен иметь conditional `implementation(project(...))`
  (была ошибка: модуль собирается, но не в APK — проверяй apkanalyzer)
  **Важно 2**: рефлексия по имени класса невидима R8 → без keep-правил
  `-keep class app.agentdroid.tools.fs.** { *; }` (и `.termux.**`) релизный APK
  теряет эти инструменты (баг 0.1.0, фикс в 0.1.2, `app/proguard-rules.pro`)
- **M8 screen reading** (`tools/accessibility`, инструмент `read_screen`):
  `ScreenReaderService` — AccessibilityService только с `canRetrieveWindowContent`
  (без жестов, без key events); `UiNode`/`ScreenTree` — чистая функция рендера
  (юнит-тесты без Android), `ScreenTools.kt` — инструмент + provider.
  Два гейта: capability `accessibility_enabled` в Trust Screen + служба в
  системных настройках; вызов всё равно идёт через PermissionManager (ASK) и
  `PlatformCapabilities`. Поля паролей → `<password field>`, 120 симв./узел,
  200 узлов, текст помечен как недоверенный. Для теста на устройстве:
  ```
  adb shell settings put secure enabled_accessibility_services \
    app.agentdroid/app.agentdroid.tools.accessibility.ScreenReaderService
  adb shell settings put secure accessibility_enabled 1
  ```
  Служба НЕ выключается из приложения: после отзыва capability она остаётся
  включённой в системе (TECH_DEBT #36), приложение только открывает настройки.
- `app/.../ui/i18n/Strings.kt` — `interface Strings` + `object En` / `object Ru`,
  `enum Lang`, `object AppLocale` (SharedPreferences `agentdroid_ui`/`ui_language`),
  `LocalStrings` (`staticCompositionLocalOf`). Переводы НЕ в `strings.xml`
  сознательно: язык не зависит от локали системы и переключение не пересоздаёт
  Activity. Новый язык = новый объект + запись в `Lang`; компилятор заставит
  заполнить все члены. Канонические английские фразы в аудите переводятся
  маппингом в `ActivityScreen.humanDetail()` — добавляешь код решения, добавь
  и маппинг

## 4. Security-инварианты (не нарушать)
- Модель не имеет пути к разрешениям: evaluate() принимает только
  (toolName, riskLevel, hasPlatformGrant) — ничего из model output.
- DENY > Sensitive > persistent: Sensitive не пре-грантован никогда.
- Presets — явные списки (tool → grant), не wildcard.
- fs tools принимают display name и работают только в granted tree;
  per-directory через `directory` аргумент, unknown label → error, no fallback.
- Termux: allowlist 5 ops, argv-массив через RUN_COMMAND_ARGUMENTS (без shell),
  wrapper — фиксированный скрипт, model data только через argv.
- Audit Log пишется только платформой.

## 5. Тулчейн на этой машине
- JDK 17: `C:/Program Files/Eclipse Adoptium/jdk-17.0.21.10002-hotspot`
- Android SDK: `C:/Users/Admin/AppData/Local/Android/Sdk` (platform 35, NDK 28.2.13676358, build-tools 36)
- Rust stable + cargo-ndk 4.1.2 (targets arm64-v8a, x86_64-linux-android)
- Gradle 8.10.2: `C:/Users/Admin/tools/gradle-8.10.2` (wrapper в репо)
- GitHub CLI: `C:/Program Files/GitHub CLI`, аккаунт vvirei333
- adb: `$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe`, устройство `a7c48a2` (Redmi 10C, Android 16, 720x1650, arm64)
- Termux установлен на устройстве, allow-external-apps=true настроен

## 6. Команды

```bash
export JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-17.0.21.10002-hotspot"
export PATH="$JAVA_HOME/bin:$PATH"

# Rust: тесты + .so + биндинги (см. scripts/build-rust.sh)
cd rust && cargo test --workspace && cargo ndk -t arm64-v8a -t x86_64 \
  -o ../app/src/main/jniLibs build -p agentdroid-ffi --release
cargo build -p agentdroid-ffi --release   # host .dll для генерации биндингов
cargo run --bin uniffi-bindgen -- generate \
  --library target/release/agentdroid_ffi.dll --language kotlin \
  --out-dir ./bindings --no-format
rm -rf ../app/src/main/java/uniffi && cp -r bindings/uniffi ../app/src/main/java/

# Android
./gradlew assembleDebug / assembleRelease / testDebugUnitTest
./gradlew connectedDebugAndroidTest   # нужен подключённый девайс/эмулятор
./gradlew assembleDebug -Pagentdroid.fs=false   # проверка модульности
```

Тесты: Kotlin 196/196 JVM (app 146 из них 31 на API 28, core:model 8,
fs 13, termux 16, accessibility 13), Rust 23/23, instrumented 5/5 на Redmi 10C
(`connectedDebugAndroidTest`: Room round-trip, миграция 1→2, запуск MainActivity,
чтение signer/APK через PackageManager).
Версия в разработке — 0.1.9 (versionCode 10).

## 6a. Как собрать релиз 0.1.x (проверенный порядок)

```bash
# 1) версия: app/build.gradle.kts -> versionCode (монотонно +1), versionName
# 2) тесты
./gradlew testDebugUnitTest
cd rust && cargo test --workspace && cd ..
# 3) релизная сборка (R8 + shrinkResources)
./gradlew assembleRelease
# 4) выкладка артефакта и хеша
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/AgentDroid-<ver>.apk
sha256sum dist/AgentDroid-<ver>.apk   # Windows: Get-FileHash -Algorithm SHA256
# 5) ПРОВЕРКА ИМЕННО РЕЛИЗНОГО APK НА УСТРОЙСТВЕ (обязательно!)
adb install -r dist/AgentDroid-<ver>.apk
adb shell am start -n app.agentdroid/.MainActivity
#    -> Настройки/Автономный режим: список инструментов должен содержать все 12
#       (get_device_info, list_apps, open_url, open_app, set_alarm, read_screen,
#        fs_list, fs_read, fs_create, downloads_create, termux_status, termux_run).
#       Если только get_device_info — R8 опять
#       вырезал провайдеры, проверь keep-правила. Если нет read_screen —
#       модуль accessibility не попал в APK или вырезан R8.
# 6) доки: CHANGELOG.md, docs/RELEASE_<ver>.md, README (таблица релизов),
#    HANDOFF (раздел 1 и таблица статуса), docs/TECH_DEBT.md при новых долгах
# 7) git commit + tag v<ver>; push и gh release create — только по команде юзера

**Язык релизных заметок — всегда английский** (docs/RELEASE_*.md и body на
GitHub): релиз читают не только русскоязычные. Внутренние доки (HANDOFF,
REPORT) остаются на русском. Заметки пишем без обёртки «GitHub release body» —
файл целиком идёт в `gh release create --notes-file`.
```

Подпись — release keystore из `keystore.properties` (git-ignored), fallback на
debug key только если файла нет. Ключ и пароли: `F:\My Projects\AgentDroid-keys\`
(+ копия в `C:\Users\Admin\Documents\AgentDroid-keys-backup\`), CI — secrets
`ANDROID_KEYSTORE_*`. Подробности: `docs/RELEASE_SIGNING.md`.

## 7. Тестирование на устройстве (E2E через adb)
- Скриншоты: `adb shell screencap -p /sdcard/x.png` + `adb pull` — PowerShell
  ломает бинарный поток при `exec-out ... > file.png` (получаются битые PNG)
  (проверяй КОНТЕНТ скриншота перед следующим тапом — координаты сдвигаются
  с клавиатурой/скроллом и при появлении ошибки под полем!)
- Экран 720x1650; keyboard поднимает поле ввода к y≈838 (send там)
- `input text`: пробел = `%s`; `>`, `|`, `"` НЕ печатаются через input text
  (обход: писать файл через `adb shell "echo ... > /sdcard/..."` затем в termux `cp`)
- Очистка/замена текста в поле: тап по полю → `input keycombination 113 29`
  (Ctrl+A) → `input keyevent 67` (DEL) → печатать новое. `keyevent 111` (ESC)
  клавиатуру НЕ закрывает, `keyevent 4` (BACK) — закрывает. Длинные значения
  (ключи) в однострочном поле показываются прокрученными к курсору: чтобы
  проверить начало, `keyevent 122` (MOVE_HOME)
- `run-as` заблокирован SELinux на этой прошивке; AppLog дублируется в logcat (tag `AgentDroid.*`)
- Спящий экран: `input keyevent 224` + `82`
- Тесты ToolHost (сессии, диалоги) — через UI тапы; Termux должен быть запущен для RUN_COMMAND

## 8. Грабли, найденные за M1–M6 (все закрыты, не наступи снова)
1. UniFFI callback_interface как аргумент метода → баг #2797 → pull-based ChatStream
2. Поле ошибки `message` в UniFFI конфликтует с `Throwable.message` → называй `detail`
3. `blocking_send` в tokio worker → SIGABRT (panic=abort) → unbounded channel
4. `Done` ретранслировался per-provider-turn → Kotlin закрывал flow после первого turn; Done шлёт driver
5. `messages.23.content: Invalid input` (OpenRouter) → tool content должен быть STRING
6. SAF createDocument переименовывает файлы (.txt, "(1)") → используй returned actual name
7. RUN_COMMAND — это Service → startForegroundService + setClassName; нужен
   `<uses-permission com.termux.permission.RUN_COMMAND>` (dangerous, `pm grant`)
8. Termux читает allow-external-apps при старте → рестарт после записи properties
9. Два инстанса PermissionManager → revoke не работал → singleton `PermissionManager.get()`
10. Kotlin `object` через рефлексию: методы на INSTANCE, не static
11. JNA AWT missing classes в R8 → keep rules из missing_rules.txt (уже в proguard-rules.pro)
12. adb `input text` не печатает `>|"`; клавиатура сдвигает координаты
13. MediaStore: IS_PENDING=1 → файл невидим; пустой контент без openOutputStream → row исчезает
14. Устройство может быть занято юзером — проверяй скриншот перед тапами
15. R8 вырезает классы, загружаемые по имени (`Class.forName`) — без keep-правил
    релиз тихо теряет функциональность, а debug-сборка этого не показывает
16. PowerShell + `adb exec-out ... > file.png` = битый PNG → screencap в файл + pull

## 9. Техдолг (полный список: docs/TECH_DEBT.md)
- Токен-бюджетинг контекста (сейчас по числу сообщений)
- ~~Debug-signed release APK~~ — закрыто: release key + GitHub secrets, см. `docs/RELEASE_SIGNING.md`
- Релизную сборку проверять на устройстве (R8-регрессии) — TECH_DEBT #29
- ~~fallbackToDestructiveMigration в Room~~ — закрыто: миграция 1→2 и schema export
- CompatProfile авто-детекция (сейчас LENIENT → OpenAI без usage)
- panic=abort: нужен catch_unwind на границе задач
- Термux: больше ops, termux-side timeout
- CI работает (`.github/workflows/ci.yml`): Rust fmt/тесты + Android unit tests +
  instrumented tests на эмуляторе API 35 (4/4, см. последний run) +
  release APK артефактом.
  Публикации APK из CI пока нет.

## 10. Стиль работы с юзером
- Каждый milestone: план → реализация → тесты → E2E на устройстве со скриншотами
  (docs/screenshots/) → отчёт в docs/M<N>_REPORT.md → коммит → push
- Не подменять работающее заглушками; не выдавать незавершённое за сделанное
- Архитектурный блокер? Сообщить ДО воркараунда
- Русский язык в общении, код/доки — английский

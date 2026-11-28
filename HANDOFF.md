# AgentDroid — Handoff для следующего агента

Дата передачи: 2026-11-28. Прочитай это, потом docs/ARCHITECTURE.md и docs/M*_REPORT.md.

## 1. Что это и где

**AgentDroid** — открытая агентная платформа для Android: BYOK (ключ юзера),
без backend, Rust-ядро + Kotlin-платформа. Пользователь задаёт границы
доверия, агент работает внутри них autonomously; модель физически не может
выдать себе разрешения.

- Локальный репо: `F:\My Projects\AgentDroid` (Windows, Git Bash)
- GitHub: `https://github.com/vvirei333/AgentDroid` (аккаунт vvirei333, gh CLI авторизован)
- Релиз: **v0.1.0** опубликован (tag + APK в Releases), 13+ коммитов на main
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
| M7-lite | Мульти-сессии, rename/delete, copy, export/share, retry, onboarding, labeled top bar | ✅ E2E |
| — | Релиз v0.1.0 (APK на GitHub Releases, R8, debug-signed) | ✅ |
| M7 | DeX/desktop UX (multi-panel, shortcuts) | ❌ НЕ НАЧАТ |
| M8 | Accessibility module (screen-to-XML) | ❌ НЕ НАЧАТ |
| M9 | Plugin SDK | ❌ НЕ НАЧАТ |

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
- `tools/fs`, `tools/termux` — optional модули, reflection loading
  (FsToolsProvider/TermuxToolsProvider), exclusion через `-Pagentdroid.fs=false` и т.п.
  **Важно**: app/build.gradle.kts должен иметь conditional `implementation(project(...))`
  (была ошибка: модуль собирается, но не в APK — проверяй apkanalyzer)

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
./gradlew assembleDebug -Pagentdroid.fs=false   # проверка модульности
```

Тесты: Kotlin 53/53 (app 30, fs 9, termux 14 включая Robolectric), Rust 23/23.

## 7. Тестирование на устройстве (E2E через adb)
- Скриншоты: `adb exec-out screencap -p > file.png` (проверяй КОНТЕНТ скриншота
  перед следующим тапом — координаты сдвигаются с клавиатурой/скроллом!)
- Экран 720x1650; keyboard поднимает поле ввода к y≈838 (send там)
- `input text`: пробел = `%s`; `>`, `|`, `"` НЕ печатаются через input text
  (обход: писать файл через `adb shell "echo ... > /sdcard/..."` затем в termux `cp`)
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

## 9. Техдолг (полный список: docs/TECH_DEBT.md)
- Токен-бюджетинг контекста (сейчас по числу сообщений)
- Debug-signed release APK (для релиза в Play нужен release key)
- fallbackToDestructiveMigration в Room
- CompatProfile авто-детекция (сейчас LENIENT → OpenAI без usage)
- panic=abort: нужен catch_unwind на границе задач
- Термux: больше ops, termux-side timeout
- CI (GitHub Actions)

## 10. Стиль работы с юзером
- Каждый milestone: план → реализация → тесты → E2E на устройстве со скриншотами
  (docs/screenshots/) → отчёт в docs/M<N>_REPORT.md → коммит → push
- Не подменять работающее заглушками; не выдавать незавершённое за сделанное
- Архитектурный блокер? Сообщить ДО воркараунда
- Русский язык в общении, код/доки — английский

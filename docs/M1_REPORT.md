# M1 — Отчёт

Статус: **выполнен**. Проверен на реальном устройстве (Redmi 10C, Android 16, arm64-v8a).

## Структура проекта

```
app/                    Android-приложение (Compose M3)
core/ffi/               FfiChatClient — мост UniFFI → Flow
core/storage/           Room (ChatDatabase), Keystore (ApiSecretStore), Redactor, ChatSettings
core/log/               AppLog — файловый логгер с redaction
ui/                     ChatScreen, SettingsScreen, ChatViewModel
rust/
  provider-traits/      Канонический формат CoreMessage, ошибки, Usage
  agent-core/           ContextComposer (системный промпт + история)
  providers/            OpenAI-compatible адаптер (SSE) + CompatProfile
  agentdroid-ffi/       UniFFI: ChatRuntime → ChatStream (pull-based)
```

## Реализовано

- Rust workspace + cargo-ndk (arm64-v8a, x86_64), UniFFI 0.29 Kotlin-биндинги.
- Pull-based streaming: `ChatStream.nextEvent()` (suspend) вместо callback-интерфейсов (обход uniffi-rs#2797).
- OpenAI-compatible адаптер с SSE, отмена через CancellationToken, CompatProfile (fixture-тесты: OpenAI/OpenRouter/llama.cpp).
- Чат: Compose M3, streaming в UI, анимация «прыгающих точек», кнопка Stop.
- Room: сессии и сообщения (persist, восстановление).
- Keystore AES-256-GCM для API-ключей; ключ не логируется, не хранится в истории.
- Файловый логгер AppLog (ротация, redaction секретов).
- Обработка ошибок: network/provider/429/404 отображаются в чате и статусе без крашей.

## Тестирование

- Rust: 11/11 (agent-core 4, providers 7 — fixture-тесты совместимости).
- Kotlin: 9/9 (Robolectric: Room roundtrip, Redactor).
- Устройство (скриншоты в docs/screenshots/):
  - 01–02: запуск, экраны Chat/Settings;
  - 03–05: настройка провайдера, сохранение ключа в Keystore;
  - 06: блокировка ввода без ключа (валидация);
  - 08–10: полный E2E стриминг — ответ модели + usage (214 tokens) в UI.
  - Отмена/крash-фиксы: SIGABRT tokio (blocking_send в async-контексте) устранён — unbounded channel.

## Известные ограничения (см. TECH_DEBT.md)

- Полный streaming-ответ «в один экран» не пойман на скриншот — free-пул OpenRouter был в 429; проверено на платной модели openai/gpt-4o-mini (usage дошёл).
- Сессия одна; списка сессий нет.
- Budget контекста по сообщениям, не токенам.
- panic=abort остаётся: паника в Rust уронит процесс (в M2 — catch_unwind).
- run-as на устройстве заблокирован SELinux → файл app.log не извлечён adb-путём (логгер работает, проверено косвенно).

## Сборка/запуск

```bash
scripts/build-rust.sh   # тесты + .so + биндинги
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

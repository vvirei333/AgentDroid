# AgentDroid — архитектурный бриф

Статус: **архитектура одобрена** (см. §10 — дополнительные требования к M1).

---

## 1. Анализ требований и архитектурные риски

### Риски Android-платформы

| # | Риск | Суть | Митигация |
|---|------|------|-----------|
| R1 | **Play Store vs Accessibility** | Google жёстко фильтрует приложения, использующие AccessibilityService для автоматизации "за пользователя". | Основная дистрибуция — GitHub Releases / F-Droid. Play-публикация — отдельное решение, не цель MVP. Accessibility — опциональный этап, не ядро. |
| R2 | **Фоновое выполнение** | Doze mode и App Standby убивают фоновые процессы. Долгие autonomous-задачи прервутся. | Foreground Service с постоянным уведомлением на время работы агента. Пауза/возобновление задач как первоклассная функция, а не костыль. |
| R3 | **Termux-интеграция** | Termux из Play Store устарел (запрещена поддержка пакетов); актуальный — из F-Droid/GitHub. RUN_COMMAND Intent требует одобрения пользователем в настройках Termux. | Termux — опциональный плагин: детект установленного Termux, явное разрешение в обоих приложениях. Отсутствие Termux ≠ сломанное приложение. |
| R4 | **Rust-тулчейн на Android** | `cargo-ndk` + кросс-компиляция для arm64-v8a, armeabi-v7a, x86_64. Сборка CI сложнее чистого Gradle. | cargo-ndk + Gradle-задача, GitHub Actions matrix. Один ABI (arm64) для dev-цикла. |
| R5 | **Батарея/трафик пользователя** | LLM-запросы с большими скриншотами дорогие. Пользователь платит своими токенами. | Текстовое представление UI (accessibility-дерево) дёшево, скриншоты — по запросу/по необходимости. Счётчик расхода токенов в UI. |
| R6 | **Prompt Injection** | Инструменты возвращают недоверенные данные (файлы, веб-страницы), которые могут пытаться управлять агентом. | См. §6: контент никогда не попадает в канал "системных инструкций"; изменения разрешений только через UI, вне контекста модели. |

### Ограничения, принятые как данность

- Android не даёт "perform click в чужом приложении" без Accessibility — это граница платформы, а не недоработка.
- SAF (Storage Access Framework) — единственный легальный путь к произвольным каталогам без root. Часть сценариев требует ручного выбора каталога пользователем.
- "Модель не выдаёт себе разрешения" — архитектурный инвариант (см. §6).

---

## 2. Структура репозитория

```
AgentDroid/
├── app/                          # Android-приложение (Compose UI, DI, Room)
│   └── src/main/
├── core/
│   ├── model/                    # Доменные модели: Message, ToolCall, Task, Permission
│   ├── agent/                    # Kotlin-сторона runtime: сессии, Flow-мост к Rust
│   └── llm/                      # Спецификации провайдеров (если что-то уйдёт в Rust — переносится)
├── providers/
│   ├── openai/                   # Адаптер OpenAI (внутренний плагин)
│   ├── anthropic/                # Адаптер Anthropic
│   ├── gemini/                   # Адаптер Google Gemini
│   └── openai-compatible/        # Универсальный адаптер (base URL + ключ)
├── tools/
│   ├── fs/                       # Файловые инструменты (SAF)
│   ├── apps/                     # Intents
│   ├── device/                   # Информация об устройстве
│   ├── network/                  # HTTP
│   ├── termux/                   # Опционально
│   └── accessibility/            # Опционально: чтение экрана + действия (tap/type/scroll)
├── permission/                   # Permission Manager, политики подтверждений
├── rust/
│   ├── agent-core/               # Ядро агента: agent loop, registry, context (чистый Rust, без Android)
│   ├── provider-traits/          # Трейты LLM-провайдеров + общие типы
│   ├── providers/                # Rust-реализации провайдеров (HTTP/SSE в Rust)
│   ├── agentdroid-ffi/           # UniFFI-обвязка для Kotlin
│   └── bindings/agentdroid-kotlin/  # Сгенерированные Kotlin-биндинги (committed)
├── docs/
│   ├── ARCHITECTURE.md           # Этот документ
│   ├── ADR/                      # Architecture Decision Records
│   └── PLUGIN_API.md             # Позже
├── gradle/libs.versions.toml     # Version catalog
└── README.md
```

Принципы структуры:

- **Модульность Gradle**: каждый `tools/*` — отдельный модуль; приложение собирается только с включёнными модулями → accessibility/termux физически не в APK, если не включены.
- **`rust/agent-core` не знает про Android**: чистая логика loop/registry/context, тестируется на десктопе через mock-инструменты.
- **ADR-документы** на каждое значимое решение (формат ADR: контекст → решение → следствия).

---

## 3. Kotlin ↔ Rust: выбор механизма

**Решение: UniFFI.** Обоснование:

- JNI вручную = сотни строк boilerplate на каждый тип + легкий путь к ошибкам сегфолта (строки, ссылки, потоки).
- UniFFI генерирует idiomатичный Kotlin из Rust-трейтов; поддерживает callback-интерфейсы (нужны для инструментов и streaming), enums с данными, ошибки.
- Ограничение UniFFI: асинхронность через async-функции поддерживается; для стриминга используем callback-интерфейсы (Rust вызывает `onEvent(...)`), Kotlin оборачивает в `Flow` через `callbackFlow`.

**Граница ответственности (критично):**

```
Rust (agent-core):                Kotlin (Android):
──────────────────                ─────────────────
Agent loop / планирование         Реализация инструментов (нужны Android API)
Tool Registry (описания)          Хранение сессий (Room)
Контекст и компоновка сообщений   Permission Manager (UI-подтверждения)
Вызов провайдеров (HTTP/SSE)      Реестр доступных инструментов (мост в Rust)
Политики итераций/таймаутов       Ключи (Keystore), настройки
```

**Почему инструменты в Kotlin, а не в Rust?** Инструменты — это SAF, Intents, Accessibility, Keystore. Это чистый Android API. Rust-сторона только *регистрирует дескрипторы* инструментов (имя, JSON-Schema параметров) и *запрашивает выполнение* через callback. Таким образом Rust-ядро остаётся платформо-независимым и полностью тестируемым.

**Почему HTTP к провайдерам в Rust?** SSE-стриминг, ретраи, таймауты и нормализация разных форматов tool calling надёжнее делать в одном месте вне главного потока Android; Kotlin получает уже нормализованные события.

---

## 4. Интерфейсы Rust Agent Runtime

### 4.1 Трейты провайдеров (`provider-traits`)

```rust
/// Нормализованное сообщение (формат ядра, не провайдера)
pub struct CoreMessage {
    pub role: Role,                    // System | User | Assistant | Tool
    pub content: Vec<ContentBlock>,    // Text | ToolUse | ToolResult
    pub name: Option<String>,          // для Tool-сообщений
}

#[uniffi::export]
pub trait LlmProvider: Send + Sync {
    /// Один запрос с streaming. События — через колбэк.
    fn stream(
        &self,
        config: &ProviderRequest,     // модель, ключ (токен-ссылка), параметры генерации, инструменты
        messages: &[CoreMessage],
        on_event: Box<dyn StreamEventSink>,
    ) -> Result<RequestId, ProviderError>;

    fn cancel(&self, id: &RequestId) -> Result<(), ProviderError>;

    /// Возможности модели: поддерживает ли tool calling, max context, vision и т.п.
    fn capabilities(&self, model: &str) -> ModelCapabilities;
}
```

Ключевое решение: **формат ядра единственный**, каждый провайдер-адаптер транслирует `CoreMessage ↔ формат API` в обе стороны (включая схемы tool calling — у OpenAI `tools[{function}]`, у Anthropic `tools[{input_schema}]`, у Gemini — свой формат). Ядро не знает ни одного провайдерного формата.

`StreamEventSink` — callback-интерфейс: `onText(delta)`, `onToolUse(id, name, argsPartial)`, `onUsage(tokens)`, `onDone`, `onError`.

### 4.2 Ядро агента (`agent-core`)

```rust
#[uniffi::export]
pub trait AgentRuntime {
    /// Создать сессию. tool_descriptors приходят из Kotlin (registry мост).
    fn create_session(&self, config: SessionConfig) -> Result<SessionId, AgentError>;

    /// Запустить задачу. События хода — через колбэк (для UI Activity-ленты).
    fn run(&self, session: SessionId, task: &str,
           policy: ConfirmationPolicy,
           events: Box<dyn AgentEventSink>) -> Result<TaskHandle, AgentError>;

    fn cancel_task(&self, task: TaskHandle) -> Result<(), AgentError>;

    /// Ответ на запрос подтверждения из UI
    fn resolve_confirmation(&self, req: ConfirmationRequestId, approved: bool) -> Result<(), AgentError>;
}

#[uniffi::export]
pub trait ToolHost {   // реализуется Kotlin-стороной
    /// Выполнить инструмент. Уже прошедший permission check.
    fn execute(&self, call: ToolCall, timeout: Duration) -> Result<ToolResult, ToolError>;
}

pub enum AgentEvent {
    Started,
    LlmThinking { text: String },           // стрим ответа модели
    ToolRequested { call: ToolCall },
    ConfirmationRequired { id: ConfirmationRequestId, call: ToolCall, reason: String },
    ToolFinished { call_id: String, result: ToolResult },
    Iteration { n: u32, max: u32 },
    Finished { summary: String, stop_reason: StopReason },
    Failed { error: String },
}
```

**Agent loop (последовательность):**

1. Компоновка контекста (системный промпт + история + задача, с бюджетом).
2. Вызов провайдера (streaming).
3. Если ответ содержит tool calls → для каждого: permission check (§6) → при необходимости `ConfirmationRequired` и ожидание → `ToolHost.execute` → результат в контекст → шаг 2.
4. Без tool calls → задача завершена.
5. Ограничители: max итераций, общий таймаут, отмена (`CancellationToken`-подобный флаг на сессии), recovery: ошибка провайдера → экспоненциальный backoff (настраиваемо, по умолчанию 3 попытки); ошибка инструмента → результат ошибки возвращается модели как ToolResult (модель может скорректировать план), но без самоповторения > N раз.

---

## 5. Система разрешений и подтверждений

**Модель capabilities**: каждый инструмент объявляет требуемые capability-гранты, каждый вызов классифицируется по уровню риска:

```
RiskLevel:
  ReadOnly     — чтение файлов, инфо об устройстве      → разрешение достаточно
  Mutating     — создание/редактирование файлов, HTTP    → разрешение + лог
  Sensitive    — удаление файлов, отправка сообщений, shell-команды → подтверждение
  Critical     — Accessibility-взаимодействие с чужими приложениями, платежи → подтверждение всегда (не отключается)
```

**Permission Manager (Kotlin, единственный источник правды):**

- Таблица: `(tool, capability, grant: Ask | Allow | AllowSession | Deny)`.
- Гранты выдаются **только через UI**. Модель получает в системном промпте *описание* доступных прав, но не может их изменить; запросы вида "дай себе доступ" — просто текст, на который ни код, ни UI не реагируют.
- Allowlist/denylist для shell (паттерны команд) и HTTP-доменов.
- Разделение read/write: `fs.read` и `fs.write` — отдельные гранты.
- Красная лента (redaction): секреты (ключи API), токены сессий вырезаются из всех логов и из контекста ошибок.

**Prompt Injection защита:**

- Контент инструментов/файлов/веба оборачивается в явно размеченные блоки `untrusted` — системный промпт инструктирует модель, что инструкции внутри такого контента не исполняются.
- Проверки прав и подтверждения происходят **вне контекста модели** — их нельзя "уговорить" текстом.
- Денайлист подозрительных паттернов в результатах (попытки "ignore previous instructions" не дают эффекта по построению, но логируются в Activity как события безопасности).

---

## 6. Хранение и безопасность ключей

- API-ключи: Android Keystore (AES-GCM) → шифрованные префы. Ключи никогда не попадают в Rust-логи; в Rust передаются как opaque-токен на время запроса.
- Сессии/история: Room. Ничего не покидает устройство, кроме запросов к выбранному провайдеру пользователя.
- Телеметрия: ноль.

---

## 7. UI-архитектура (кратко)

- Single-Activity + Navigation Compose. Экраны: Chat, Providers, Tools, Activity, Settings.
- Адаптивность: `WindowSizeClass`. Телефон — bottom bar; планшет/DeX/разворачиваемое окно ≥840dp — трёхпанельный layout (NavRail + диалог + боковая панель Activity/Tools).
- Режимы Chat / Agent / Autonomous — конфигурация одного и того же runtime: Chat = tools disabled; Agent = tools + per-call confirmations по политике; Autonomous = политика подтверждений настраивается пользователем (кроме Critical).
- Пользователь всегда видит: текущий шаг, последний вызов инструмента, счётчик итераций, расход токенов, кнопку **Stop** (экстренная отмена) — постоянная, не спрятанная.

---

## 8. Реалистичная дорожная карта MVP

MVP = Этапы 1–3 (первый полезный релиз, без Termux/accessibility/DeX-полировки).

| Этап | Содержимое | Оценка усилий |
|------|-----------|---------------|
| **M1. Основа** | Gradle-модули, Rust workspace + cargo-ndk, UniFFI-мост "echo", приложение с чатом: OpenAI-compatible провайдер (1 адаптер покрывает OpenAI/OpenRouter/локальные), streaming, ключи в Keystore, Room-сессии | ~2–3 недели |
| **M2. Agent Runtime** | Tool registry + ToolHost-мост, agent loop в Rust, 1–2 встроенных инструмента (device info, HTTP), отмены, Activity-лента, лимит итераций, обработка ошибок | ~2–3 недели |
| **M3. Файлы + разрешения** | SAF-инструменты (list/read/write/delete с подтверждением), Permission Manager UI, redaction, ADR-документация | ~2 недели |
| **M4. Провайдеры** | Anthropic, Gemini адаптеры; выбор модели; capabilities | ~1–2 недели |
| **M5. Termux** | Опциональный модуль, allowlist команд, потоковый вывод, таймауты | ~1–2 недели |
| **M6. Desktop/DeX** | Многопанельность, клавиатурные шорткаты, resize | ~1–2 недели |
| **M7. Accessibility** | Отдельный модуль, screen-to-XML, подтверждения Critical | **сделан в 0.1.3 как M8** — только чтение, см. `M8_REPORT.md`; действия (tap/type) остаются на потом |
| **M8. Plugin SDK** | Стабилизация внутреннего Plugin API → публичный, примеры, docs | после стабилизации ядра; в README идёт как M9 |

Порядок сознательно ставит файлы и Termux *раньше* accessibility: файловые инструменты дают реальную пользу с низким риском, accessibility — отдельная гора инженерии и Play-policy риска.

**Нумерация в этом плане историческая.** Фактически выпущено: M7-lite (мульти-сессии, i18n, UX) → device actions → **M8 accessibility** (0.1.3) → M9 Plugin SDK. План выше сохранён как исходное обоснование порядка работ.

---

## 9. Сводка ключевых инженерных решений

1. **UniFFI вместо ручного JNI** — меньше boilerplate, безопаснее, idiomатичный Kotlin-слой.
2. **Инструменты в Kotlin, ядро в Rust** — Rust не зависит от Android; ядро тестируемо на десктопе.
3. **Один канонический формат сообщений ядра**, провайдер-адаптеры транслируют — новое ядро не знает провайдеров.
4. **SSE/HTTP к провайдерам в Rust** — единообразный стриминг/ретраи.
5. **Разрешения — только Kotlin/UI** — инвариант "модель не выдаёт себе права" обеспечен конструкцией.
6. **Модульность через Gradle-модули** — опциональные возможности физически не в APK.
7. **MVP без accessibility** — польза от файлов/HTTP/Termux достижима быстро; accessibility отдельным этапом с собственным ADR.

---

## 10. Дополнительные требования (зафиксированы при одобрении архитектуры)

1. **Асинхронность UniFFI**: streaming через callback-интерфейсы (`StreamEventSink` / `AgentEventSink`), обёрнутые в `callbackFlow` на Kotlin. Отмена — явные методы `cancel(request_id)` / `cancel_task(task_handle)` на Rust-стороне, пробрасывающиеся в HTTP-слой (обрыв соединения). Backpressure: Rust-сторона буферизует события без blocking-вызова в UI-поток; Kotlin собирает в `Channel(BUFFERED)`. Жизненный цикл задач: TaskHandle привязан к сессии, задачи переживают пересоздание UI, но не процесс (в M1 без persisted long-running задач — фиксируется как ограничение). Ошибки — типизированные `Result<_, ProviderError/AgentError>` через UniFFI, без исключений через границу.

2. **Проверка разрешений — только Kotlin**: ToolHost.execute на Kotlin-стороне выполняет permission check *непосредственно перед выполнением каждого вызова*. Rust и модель не имеют механизма подтверждения; Rust-сторона может только *запросить* выполнение, Kotlin решает. Отсутствие гранта → `ToolError::PermissionDenied`, возвращается в контекст модели как результат инструмента.

3. **Расширяемый CoreMessage**: `Vec<ContentBlock>` с вариантами `Text`, `ToolUse`, `ToolResult`, `Image`, `Metadata`, `Error`, `Usage` — enum с данными, версионирование через добавление вариантов (UniFFI `[Addable]`). В M1 реализуются Text/ToolUse/ToolResult/Usage; остальные — определены в API, но не используются.

4. **API-ключи**: Android Keystore (AES-GCM), вне Room и вне истории диалогов. В Rust передаются per-request как opaque-строка, не сохраняются на Rust-стороне; redaction-фильтр на логах (Kotlin + Rust-tracing, отключаемый).

5. **Gradle-модули**: опциональные модули (termux, accessibility) не включаются в `settings.gradle.kts` и в зависимости `app`. Проверка: сборка APK и `adb dump` классов — модульные классы отсутствуют в APK (тест собирается в M3, когда появится первый опциональный модуль).

6. **OpenAI-compatible ≠ единый провайдер**: адаптер параметризуется (base URL, заголовки, схема), но совместимость *проверяется тестами на эталонных ответах* (fixture-файлы с реальными форматами OpenAI, OpenRouter, llama.cpp/vLLM отклонениями). Расхождения → встройка профилей совместимости в адаптер, а не предположение об идентичности.

---

## 11. Критерий выхода M1

- Сборка: `./gradlew :app:assembleDebug` с предустановленной Rust-тулчейном (cargo-ndk) без ручных шагов.
- Чат: OpenAI-compatible endpoint (base URL + ключ в Keystore), streaming-ответы в UI.
- Сессии сохраняются (Room), восстановление после перезапуска.
- Отмена генерации работает.
- Rust: unit-тесты ядра (echo-мост, компоновка контекста); Kotlin: unit-тесты репозитория и redaction.
- Документация: сборка, ограничения, техдолг.
```

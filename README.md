# AgentDroid

Open-source agentic platform for Android. The user brings their own LLM API key
(BYOK) — all inference runs on the user's chosen API, the app itself is just a
client / orchestrator. No backend, no accounts, no telemetry.

**Status: M1–M6 implemented and verified on-device (Redmi 10C, Android 16).**
Chat with streaming → agent loop with tool calling → permission manager with
scoped persistent grants → Trust Screen → SAF/MediaStore file tools →
allowlisted Termux integration → audit log.

## Core principles

- **BYOK**: any OpenAI-compatible endpoint (OpenAI, OpenRouter, llama.cpp,
  LM Studio…). Provider-specific adapters are isolated from the core.
- **The model never grants itself anything**: all permission checks happen in
  Kotlin (PermissionManager), outside the model-controlled execution flow.
- **Autonomy inside user-defined boundaries**: per-tool and per-directory
  grants, batch trust presets, one-tap revoke of everything.
- **Full audit trail**: every permission decision and tool execution is
  recorded (Audit Log tab). The model cannot write there.
- **Optional modules are physically excluded** from the APK when disabled
  (Gradle property + reflective tool discovery) — verified, not a flag.
- **Rust core, Kotlin platform**: the agent loop, provider transport and
  message model live in Rust (UniFFI bridge); tools that need Android APIs
  live in Kotlin.

## Milestones (all verified on-device)

| Milestone | What shipped | Report |
|-----------|--------------|--------|
| M1 | Rust runtime (UniFFI), streaming chat, Room sessions, Keystore key storage, file logger | [docs/M1_REPORT.md](docs/M1_REPORT.md) |
| M2 | Agent loop: Tool Registry, tool-call parsing, pull-based ToolHost, iteration limits | [docs/M2 is part of M2 commit history; acceptance: model calls get_device_info autonomously] |
| M3 | PermissionManager, SAF file tools (list/read/create), persisted URI grants, negative security tests | [docs/M3_REPORT.md](docs/M3_REPORT.md) |
| M4 | ALLOW_PERSISTENT scoped grants, Trust Screen, MediaStore Downloads, Audit Log | [docs/M4_REPORT.md](docs/M4_REPORT.md) |
| M5 | Per-directory scopes, trust presets (Conservative/Balanced/Advanced) with full preview, revoke-all | [docs/M5_REPORT.md](docs/M5_REPORT.md) |
| M6 | Termux optional module: strict allowlist (uname/whoami/df/echo/ls), structured argv via RUN_COMMAND, wrapper I/O over SAF | [docs/M6_REPORT.md](docs/M6_REPORT.md) |

## Architecture

```
[UI: Chat / Activity (audit) / Settings (Trust Screen)]
        |
[Kotlin: FfiChatClient (Flow bridge) — ToolHost — PermissionManager]
        |                                          |
[Rust (UniFFI): agent loop -> provider adapters    |
 |  SSE streaming, tool-call parsing, limits]      |
        |                                          |
[LLM API (BYOK)]                    [Tools in Kotlin:
                                     fs (SAF), MediaStore Downloads,
                                     Termux (allowlist), device info]
```

Key decisions (full rationale in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)):

- **UniFFI** for the Kotlin↔Rust bridge; pull-based streams
  (`ChatStream.nextEvent()`) instead of callback interfaces (UniFFI #2797).
- **Canonical CoreMessage** format in `provider-traits`; provider adapters
  translate in both directions — the core never knows a wire format.
- **ToolHost is the only execution path**: Rust requests, Kotlin resolves
  (`ChatStream.completeToolCall`) — the Permission Manager sits exactly there.
- **Security invariants** (unit-tested): DENY always wins; Sensitive actions
  can never be pre-granted; presets are explicit lists, never wildcards;
  one tool's grant never leaks to another.

## Security model

- API keys: Android Keystore (AES-256-GCM), never logged, never in chat
  history; redaction filters on all log/error paths.
- Grants: ASK / DENY / ALLOW_SESSION / ALLOW_PERSISTENT per tool; Sensitive
  risk always requires live confirmation; SAF trees and MediaStore
  capabilities are scoped separately.
- Termux: exec-style argv (no shell interpretation of model output), fixed
  allowlist, wrapper script with zero model data, termux-side + app-side
  timeouts.
- Audit Log: append-only from the platform side.

## Repository structure

```
app/                 Android app (Compose M3): chat, trust screen, audit log
core/model/          Tool, ToolResult, RiskLevel (shared contracts)
tools/fs/            OPTIONAL: SAF file tools + MediaStore Downloads
tools/termux/        OPTIONAL: allowlisted Termux integration
permission/          PermissionManager, TrustPresets (in app)
rust/
  provider-traits/   CoreMessage, ToolRegistry, shared types
  agent-core/        ContextComposer (history budgeting)
  providers/         OpenAI-compatible adapter (SSE, tool calls, CompatProfile)
  agentdroid-ffi/    UniFFI boundary: ChatRuntime / ChatStream
docs/                ARCHITECTURE, M1–M6 reports, TECH_DEBT, screenshots
scripts/             build-rust.sh (tests + cross-compile + bindings)
```

Optional modules are wired via `settings.gradle.kts`:
`-Pagentdroid.fs=false -Pagentdroid.termux=false` excludes them from the APK
(verified with apkanalyzer: 0 classes).

## Building

Prerequisites: JDK 17, Android SDK (platform 35, build-tools 36, NDK 28.2),
Rust stable with targets `aarch64-linux-android` + `x86_64-linux-android`,
`cargo install cargo-ndk`. `local.properties` → `sdk.dir=...`.

```bash
scripts/build-rust.sh     # rust tests + .so (arm64/x86_64) + Kotlin bindings
./gradlew assembleDebug   # APK
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Logs: app-private `files/logs/app.log` (rotated, secrets redacted) + logcat
tag `AgentDroid.*`. Tests: `./gradlew testDebugUnitTest` (Kotlin 49) and
`cargo test --workspace` in `rust/` (23).

## Roadmap (remaining)

- [ ] M7: desktop experience — DeX, multi-panel layout, keyboard shortcuts
- [ ] M8: Accessibility module (screen-to-XML) with strictest controls
- [ ] M9: Plugin SDK — stabilize internal Plugin API, docs, samples
- [ ] Termux: richer allowlist ops, termux-side timeout hardening
- [ ] Token-based context budgeting (M1 crude message-count budget today)

## License

TBD (MIT / Apache-2.0)

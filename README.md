# AgentDroid

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![CI](https://github.com/vvirei333/AgentDroid/actions/workflows/ci.yml/badge.svg)](https://github.com/vvirei333/AgentDroid/actions/workflows/ci.yml)

Open-source agentic platform for Android. The user brings their own LLM API key
(BYOK) — all inference runs on the user's chosen API, the app itself is just a
client / orchestrator. No backend, no accounts, no telemetry.

**Status: M1–M16 shipped, v0.1.12 released; Plugin SDK v1 executes signed third-party tools.** Verified on-device (Redmi 10C,
Android 16 / SDK 36): streaming chat → agent loop with tool calling → permission
manager with scoped persistent grants → Trust Screen → SAF + MediaStore file
tools (including copy/move/tree and clipboard) → allowlisted Termux → device
actions (browser, app launch, alarms) → daily-driver tools (browser search,
public page reader, calendar, share sheet, maps, battery/network/sound status)
→ phone essentials (timer, dialer, SMS composer, settings shortcuts)
→ accessibility screen reading and screen actions → audit log → multi-session
chat → signed plugins with a bound AIDL service and per-plugin signer pinning
→ EN/RU interface → Material 3 UI with System/Light/Dark and Material You.

## Core principles

- **BYOK**: any OpenAI-compatible endpoint (OpenAI, OpenRouter, llama.cpp,
  LM Studio…). Provider-specific adapters are isolated from the core.
- **The model never grants itself anything**: all permission checks happen in
  Kotlin (PermissionManager), outside the model-controlled execution flow.
- **Autonomy inside user-defined boundaries**: per-tool and per-directory
  grants, per-target grants for device actions (this site, this app, alarms),
  batch trust presets, one-tap revoke of everything.
- **Readable chat**: tool calls shown as chips ("⚙ Reading screen"), small
  Markdown rendered (bold, inline code, code blocks), follow-the-stream scroll
  that never fights your thumb, and typing the next message while the model
  is still answering.
- **Full audit trail**: every permission decision and tool execution is
  recorded (Activity tab). The model cannot write there.
- **Optional modules are physically excluded** from the APK when disabled
  (Gradle property + reflective tool discovery) — verified, not a flag.
- **Rust core, Kotlin platform**: the agent loop, provider transport and
  message model live in Rust (UniFFI bridge); tools that need Android APIs
  live in Kotlin.
- **Interface language is independent of the system locale** (English /
  Русский), switchable at runtime without recreating the Activity and without
  interrupting an in-flight stream.

## Milestones (all verified on-device)

| Milestone | What shipped | Report |
|-----------|--------------|--------|
| M1 | Rust runtime (UniFFI), streaming chat, Room sessions, Keystore key storage, file logger | [docs/M1_REPORT.md](docs/M1_REPORT.md) |
| M2 | Agent loop: Tool Registry, tool-call parsing, pull-based ToolHost, iteration limits | acceptance: model calls `get_device_info` autonomously |
| M3 | PermissionManager, SAF file tools (list/read/create), persisted URI grants, negative security tests | [docs/M3_REPORT.md](docs/M3_REPORT.md) |
| M4 | ALLOW_PERSISTENT scoped grants, Trust Screen, MediaStore Downloads, Audit Log | [docs/M4_REPORT.md](docs/M4_REPORT.md) |
| M5 | Per-directory scopes, trust presets (Conservative/Balanced/Advanced) with full preview, revoke-all | [docs/M5_REPORT.md](docs/M5_REPORT.md) |
| M6 | Termux optional module: strict allowlist (uname/whoami/df/echo/ls), structured argv via RUN_COMMAND, wrapper I/O over SAF | [docs/M6_REPORT.md](docs/M6_REPORT.md) |
| M7-lite | Multi-session chat (new/switch/rename/delete), share/export transcript, retry, onboarding, i18n EN/RU, UX pass | [docs/M7_REPORT.md](docs/M7_REPORT.md) |
| Device actions | `open_url`, `list_apps`, `open_app`, `set_alarm` — each confirmed in a dialog, "Always" scoped to one site/app/alarm | [docs/DEVICE_ACTIONS.md](docs/DEVICE_ACTIONS.md) |
| M8 | Accessibility screen reading (`read_screen`, optional module): read-only UI tree, masked password fields, capped output | [docs/M8_REPORT.md](docs/M8_REPORT.md) |
| M9 | Screen actions (`screen_tap`, `screen_type`, `screen_scroll`) behind a second switch: per-label confirmation, password fields masked | [docs/M9_REPORT.md](docs/M9_REPORT.md) |
| M10 | File management (`fs_delete`, `fs_rename`, `fs_mkdir`), relative subpaths, per-path delete grants | [docs/M10_REPORT.md](docs/M10_REPORT.md) |
| M11 | Copy/move (`fs_copy`, `fs_move`), folder tree (`fs_tree`), clipboard read/write | [docs/M11_REPORT.md](docs/M11_REPORT.md) |
| M12 | Material 3 UI pass: app bars, lists, sheets, dialogs, color roles, theme + Material You settings | [docs/M12_REPORT.md](docs/M12_REPORT.md) |
| M13 | Stabilization: Apache-2.0 license + dependency audit, compatibility matrix, API 28 tests, tech debt | [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) |
| M13.5 | Frozen tool/plugin API v1: versioned `ToolSpec`, manifest schema + codec, host-side target extraction | [docs/PLUGIN_API.md](docs/PLUGIN_API.md) |
| M14 | Plugin SDK v1: signed plugin APKs, bound AIDL service, per-plugin signer pinning, enable/disable, stale-tool revalidation | [docs/PLUGIN_API.md](docs/PLUGIN_API.md) |
| M15 | Daily-driver tools: `search_web`, SSRF-safe `web_fetch`, calendar insert, share sheet, maps, read-only device status | [docs/DEVICE_ACTIONS.md](docs/DEVICE_ACTIONS.md) |
| M16 | Phone essentials: `set_timer`, `open_dialer`, `compose_sms`, `open_settings`; confirmation-gated, no dangerous permissions | [docs/DEVICE_ACTIONS.md](docs/DEVICE_ACTIONS.md) |

## What it looks like

| Chat | Empty state | Sessions | Trust |
|------|-------------|----------|-------|
| ![chat](docs/screenshots/36_chat_ru.png) | ![empty](docs/screenshots/35_chat_examples.png) | ![sessions](docs/screenshots/40_sessions_sheet.png) | ![trust](docs/screenshots/38_trust_ru.png) |

| Settings (RU) | Audit log |
|---------------|-----------|
| ![settings](docs/screenshots/37_settings_ru.png) | ![audit](docs/screenshots/39_audit_ru.png) |

| Always-allowed targets | Permission: open link | Permission: launch app |
|------------------------|-----------------------|------------------------|
| ![targets](docs/screenshots/47_trust_target_grants.png) | ![url](docs/screenshots/42_open_url_permission.png) | ![app](docs/screenshots/43_open_app_permission.png) |

| Alarm created on the device | After revoking one target, it asks again |
|-----------------------------|------------------------------------------|
| ![alarm](docs/screenshots/44_alarm_set.png) | ![reask](docs/screenshots/48_revoke_reasks.png) |

| Accessibility switch | Screen-read permission | Agent read the Settings app |
|----------------------|------------------------|-----------------------------|
| ![a11y](docs/screenshots/51_trust_accessibility.png) | ![perm](docs/screenshots/50_read_screen_permission.png) | ![read](docs/screenshots/49_read_screen_settings.png) |

| Service status: on | Service status: off + tool warnings |
|--------------------|--------------------------------------|
| ![on](docs/screenshots/54_trust_a11y_status_on.png) | ![off](docs/screenshots/55_trust_a11y_status_off.png) |

| Tool chips + Markdown | Stopped mid-stream | Screen-reading prompt |
|-----------------------|-------------------|------------------------|
| ![chips](docs/screenshots/56_chat_tool_chip_markdown.png) | ![stop](docs/screenshots/57_chat_stopped_notice.png) | ![prompt](docs/screenshots/59_chat_screen_prompt.png) |

| Tap permission (per label) | Scroll permission | "Always" made a scoped grant | Agent typed into the field |
|----------------------------|-------------------|-------------------------------|----------------------------|
| ![tap](docs/screenshots/60_screen_tap_permission.png) | ![scroll](docs/screenshots/61_screen_scroll_permission.png) | ![grant](docs/screenshots/62_screen_tap_target_grant.png) | ![typed](docs/screenshots/63_screen_typed_hello.png) |

| Delete permission (per path) | File work done in chat |
|-----------------------------|-----------------------|
| ![delete](docs/screenshots/64_delete_file_permission.png) | ![files](docs/screenshots/65_chat_file_actions.png) |

| Copy permission (from → to) | Move permission (no Always) | Folder tree |
|---------------------------|-----------------------------|-------------|
| ![copy](docs/screenshots/66_fs_copy_permission.png) | ![move](docs/screenshots/67_fs_move_permission.png) | ![tree](docs/screenshots/68_fs_tree_result.png) |

| Clipboard write shows the text | Clipboard read warns | Round-trip verified |
|--------------------------------|----------------------|---------------------|
| ![cw](docs/screenshots/69_clipboard_write_permission.png) | ![cr](docs/screenshots/70_clipboard_read_permission.png) | ![rt](docs/screenshots/71_clipboard_roundtrip.png) |

### Daily-driver tools (0.1.11)

The Trust Screen lists the new tools with their normal per-tool policies. Web
search opens the browser (the agent does not pretend to read the results);
`web_fetch` reads one public page; calendar/share/maps use system Intents;
`get_device_status` is read-only.

![daily tools in Trust](docs/screenshots/86_m15_daily_tools.png)

### Phone essentials (0.1.12)

`set_timer` creates a real countdown through the system clock app (and falls
back to a prefilled timer if the app refuses silent creation). `open_dialer`
and `compose_sms` only prefill the number and text — the user still presses
Call or Send. `open_settings` opens a closed whitelist of system pages and
never flips a switch. No call, SMS, contacts or location permission is added.

![phone tools in Trust](docs/screenshots/87_m16_phone_tools.png)

### Plugin SDK (0.1.10)

| Installed plugin, disabled | Signer confirmation |
|----------------------------|---------------------|
| ![plugins](docs/screenshots/80_plugins.png) | ![confirm](docs/screenshots/81_plugin_confirm.png) |

| Enabled | Tool appears in Trust immediately |
|---------|------------------------------------|
| ![enabled](docs/screenshots/82_plugin_enabled.png) | ![tool](docs/screenshots/83_plugin_tool_trust.png) |

Release-build end-to-end: the model called `echo_say`, the user approved it, and
the plugin returned `PLUGIN_RELEASE_OK`.

![release plugin E2E](docs/screenshots/84_plugin_release_e2e.png)

### Material 3 redesign (0.1.8)

| Welcome (dark) | Welcome (light) | Sessions sheet |
|----------------|-----------------|----------------|
| ![dark](docs/screenshots/72_m3_welcome_dark.png) | ![light](docs/screenshots/75_m3_welcome_light.png) | ![sessions](docs/screenshots/77_m3_sessions_sheet.png) |

| Settings (dark) | Settings (light) |
|-----------------|------------------|
| ![settings-dark](docs/screenshots/73_m3_settings_dark.png) | ![settings-light](docs/screenshots/74_m3_settings_light.png) |

| Audit log (light) | Audit log (dark) | Permission dialog |
|-------------------|------------------|-------------------|
| ![audit-light](docs/screenshots/76_m3_activity_light.png) | ![audit-dark](docs/screenshots/78_m3_activity_dark.png) | ![dialog](docs/screenshots/79_m3_permission_dialog.png) |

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
                                     Termux (allowlist), device info/status,
                                     device actions (URL/app/alarm),
                                     daily tools (search/fetch/calendar/
                                     share/maps), accessibility: read + act]
```

Key decisions (full rationale in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)):

- **UniFFI** for the Kotlin↔Rust bridge; pull-based streams
  (`ChatStream.nextEvent()`) instead of callback interfaces (UniFFI #2797).
- **Canonical CoreMessage** format in `provider-traits`; provider adapters
  translate in both directions — the core never knows a wire format.
- **ToolHost is the only execution path**: Rust requests, Kotlin resolves
  (`ChatStream.completeToolCall`) — the Permission Manager sits exactly there.
- **Security invariants** (unit-tested): DENY always wins; Sensitive actions
  can never be pre-granted by a preset — only by an explicit user tap that is
  scoped to one tool (and, for device actions, one target); presets are
  explicit lists, never wildcards; one tool's grant never leaks to another.
- **UI strings live in `ui/i18n/Strings.kt`**, not in `strings.xml`: a typed
  `Strings` interface implemented by `En`/`Ru`, injected through
  `CompositionLocal`. Adding a language is a compile error until every string
  is provided — no silent untranslated fallbacks.

## Security model

- API keys: Android Keystore (AES-256-GCM), never logged, never in chat
  history; redaction filters on all log/error paths.
- Grants: ASK / DENY / ALLOW_SESSION / ALLOW_PERSISTENT per tool; Sensitive
  risk always requires live confirmation unless the user tapped "Always" for
  that exact target (host / package / alarms); such targets are listed in the
  Trust Screen and revocable one by one; SAF trees and MediaStore
  capabilities are scoped separately. Device actions use system Intents only:
  http(s) via `ACTION_VIEW`, `getLaunchIntentForPackage`,
  `AlarmClock.ACTION_SET_ALARM`, calendar edit/share/map Intents — no shell,
  no root. `web_fetch` resolves the host and rejects loopback/private/
  link-local/CGNAT targets on every redirect; `get_device_status` is read-only.
- Accessibility: a separate optional module. The service only retrieves
  window content (`canRetrieveWindowContent`; no gestures, no key events),
  so screen reading cannot change anything. Acting on the screen is a
  *second* opt-in: `screen_tap` / `screen_type` (Sensitive, confirmed per
  label/field, "Always" binds to that one label) and `screen_scroll`
  (Mutating). All three need the app switch and the Android service; reading
  can stay on while acting stays impossible. Password fields are masked,
  output is capped at 200 nodes / 120 chars per value, and screen text is
  untrusted input, never instructions.
- Termux: exec-style argv (no shell interpretation of model output), fixed
  allowlist, wrapper script with zero model data, termux-side + app-side
  timeouts.
- Audit Log: append-only from the platform side.

## Repository structure

```
app/                 Android app (Compose M3): chat, trust screen, audit log, i18n
core/model/          Tool, ToolResult, RiskLevel (shared contracts)
tools/fs/            OPTIONAL: SAF file tools + MediaStore Downloads
tools/termux/        OPTIONAL: allowlisted Termux integration
tools/accessibility/ OPTIONAL: screen reader + tap/type/scroll (AccessibilityService)
permission/          PermissionManager, TrustPresets (in app)
rust/
  provider-traits/   CoreMessage, ToolRegistry, shared types
  agent-core/        ContextComposer (history budgeting)
  providers/         OpenAI-compatible adapter (SSE, tool calls, CompatProfile)
  agentdroid-ffi/    UniFFI boundary: ChatRuntime / ChatStream
docs/                ARCHITECTURE, M1–M12 reports, PLUGIN_API, compatibility, licenses,
                     TECH_DEBT, signing runbook, release notes, screenshots
dist/                locally built release APKs (git-ignored)
scripts/             build-rust.sh (tests + cross-compile + bindings)
```

Optional modules are wired via `settings.gradle.kts`:
`-Pagentdroid.fs=false -Pagentdroid.termux=false -Pagentdroid.accessibility=false`
excludes them from the APK
(verified with apkanalyzer: 0 classes). Their providers are loaded by class
name at runtime, so `app/proguard-rules.pro` must keep them — otherwise a
release build ships without those tools (regression found and fixed in 0.1.2).

## Building

Prerequisites: JDK 17, Android SDK (platform 35, build-tools 36, NDK 28.2),
Rust stable with targets `aarch64-linux-android` + `x86_64-linux-android`,
`cargo install cargo-ndk`. `local.properties` → `sdk.dir=...`.

```bash
scripts/build-rust.sh     # rust tests + .so (arm64/x86_64) + Kotlin bindings
./gradlew assembleDebug   # debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk

./gradlew assembleRelease # R8; uses keystore.properties when present, else debug key
adb install -r app/build/outputs/apk/release/app-release.apk
```

Logs: app-private `files/logs/app.log` (rotated, secrets redacted) + logcat
tag `AgentDroid.*`. Tests: `./gradlew testDebugUnitTest` (Kotlin 219 JVM) and
`cargo test --workspace` in `rust/` (23). Instrumented tests run on a connected
device: `./gradlew connectedDebugAndroidTest` (9 tests: Room round-trip,
1→2 migration, activity launch, PackageManager signing metadata, real plugin
bind/IPC, stale-tool rejection after disable, and grant/signer-change
handling). The task depends on
`:samples:plugin-echo:installDebug`, so the sample plugin is installed first.

CI (`.github/workflows/ci.yml`) runs `cargo fmt --check`, the Rust tests, then
`testDebugUnitTest` + `assembleRelease` + `connectedDebugAndroidTest` on an
API 35 emulator (Ubuntu, JDK 17, NDK r28c). The release APK is uploaded as a
build artifact for 7 days.

## Releases

| Version | Date | APK | Notes |
|---------|------|-----|-------|
| 0.1.10 | 2026-11-29 | `AgentDroid-0.1.10.apk` | Plugin SDK execution; [release notes](docs/RELEASE_0.1.10.md) |
| 0.1.3 | 2026-11-29 | `AgentDroid-0.1.3.apk` | [docs/RELEASE_0.1.3.md](docs/RELEASE_0.1.3.md) |
| 0.1.2 | 2026-11-29 | `AgentDroid-0.1.2.apk` | [docs/RELEASE_0.1.2.md](docs/RELEASE_0.1.2.md) |
| 0.1.0 | 2026-11-28 | `AgentDroid-0.1.0.apk` | first public build (M1–M6) |

0.1.0–0.1.8 were debug-signed with the Android debug keystore. Starting with
0.1.9, release builds are signed with the project release key; local and CI
signing is documented in [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md).
Updating from a 0.1.8 or older install requires one uninstall because the
signature changes. Full history: [CHANGELOG.md](CHANGELOG.md).

## Roadmap (remaining)

- [ ] M7: desktop experience — DeX, multi-panel layout, keyboard shortcuts
- [x] M13: stabilization — license, compatibility matrix, release signing, Room migrations, instrumented suite
- [x] M13.5: tool/plugin API v1 frozen — versioned `ToolSpec`, manifest v1 + codec, APK-signature trust model
- [x] M14: Plugin SDK v1 — validation, discovery, bound AIDL execution, signer-pinned grants, Settings UI, sample plugin, device tests
- [ ] Termux: richer allowlist ops, termux-side timeout hardening
- [ ] Token-based context budgeting (M1 crude message-count budget today)

## License

Licensed under the [Apache License 2.0](LICENSE). Copyright 2026 vvirei333.
See [NOTICE](NOTICE) for attributions and
[docs/THIRD_PARTY_LICENSES.md](docs/THIRD_PARTY_LICENSES.md) for the
dependency license audit.

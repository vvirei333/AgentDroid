# AgentDroid 0.1.2 — release notes

**Date:** 2026-11-29 · **versionCode:** 3 · **versionName:** 0.1.2
**APK:** `AgentDroid-0.1.2.apk` · **Size:** 8,123,201 bytes (8.12 MB)
**SHA-256:** `E23E61A371B5A14A8EC2B4C76D53E7BCC9257DDB4BFCDC07BD0150CE22D36951`

Signature: debug keystore (same as 0.1.0) — fine for manual installs, not for a
store listing. See `docs/TECH_DEBT.md`.

Requirements: Android 8.0+ (`minSdk 26`); armeabi-v7a is not supported — use an
arm64 device (`arm64-v8a`) or an x86_64 emulator.

## Install

```bash
adb install -r AgentDroid-0.1.2.apk
```

Upgrades over 0.1.0/0.1.1 keep settings and sessions (same signature); the API
key lives in the Keystore and survives the update.

## What is new

### The agent acts on the phone (with permission)

Three new actions, each behind a confirmation dialog with **Deny / Allow once /
Always**:

- **`open_url`** — open a link in the browser (http/https only).
- **`list_apps` + `open_app`** — find and launch an installed app.
- **`set_alarm`** — set an alarm ("set an alarm for 7:45").

"Always" grants a permanent permission **for that one target only**: a specific
site, a specific app, or alarms. Allowing WhatsApp does not allow Telegram, and
allowing a site does not allow apps. The model cannot grant itself anything —
the button exists only in the dialog, and every decision lands in the audit log.

Details: [DEVICE_ACTIONS.md](DEVICE_ACTIONS.md).

### UI language

- **English / Русский** switcher in Settings. Applies instantly, without a
  restart or an Activity recreation — you can switch in the middle of a streamed
  answer without breaking it.
- The UI language is independent of the system locale: the phone can be in
  English while the app is in Russian.
- Everything is translated: tabs, chat, empty chat, sessions sheet, permission
  dialogs, trust presets and their descriptions, audit log, settings.
- The language of the model's answers is not affected by this switch — that is
  defined by the system prompt.

### Settings

- Quick-pick model chips (`gpt-4o-mini`, `gpt-4o`, `openai/gpt-4o-mini`,
  `claude-3-5-sonnet`, `llama3.1:8b`) — the model field stays free-form.
- Temperature slider 0.0–2.0, step 0.05, instead of a number input.
- **Test connection** button: `GET {base}/models` with the saved key; no tokens
  are spent.

### Chat

- Icon-only top bar (sessions / share / new chat) — no longer wraps on long
  translations.
- Send button: filled when there is text, translucent when empty.
- Empty chat offers example prompts; tapping one fills the input.
- Per-message token counts are hidden by default and appear on tap.
- Sessions sheet: "New chat" row, the active session is highlighted.

### Fixes

- **Release-critical:** the 0.1.0 release APK shipped without the file and Termux
  tools — R8 stripped the providers that are resolved by class name at runtime.
  Keep rules added; 0.1.2 ships all 11 tools (the bug never reproduced in debug
  builds, which is why it went unnoticed).
- Alarms through Google Clock threw `SecurityException` — added the missing
  `<queries>` (Android 11+ package visibility) and
  `com.android.alarm.permission.SET_ALARM`; if the clock app still refuses, the
  app opens the alarm screen with the time prefilled.
- The audit log no longer shows English decision codes in the Russian UI.
- The "Advanced" preset chip no longer wraps onto three lines.

## Verified on device

Redmi 10C (`220333QNY`), Android 16 / SDK 36, 720×1650:

- fresh install and upgrade of the release APK, launch, no R8 crashes;
- the tool list (11): `get_device_info`, `list_apps`, `open_url`, `open_app`,
  `set_alarm`, `fs_list`, `fs_read`, `fs_create`, `downloads_create`,
  `termux_status`, `termux_run`;
- streaming chat through OpenRouter, a real tool call, the audit log, the
  permission dialog;
- language switch EN ⇄ RU on every screen, persisted across a restart;
- an alarm for 7:45 was really created (system clock notification);
- a link opened in the browser, an app was launched, and launching the same app
  again skipped the dialog (persistent grant for that package).

Unit tests: Kotlin 66/66 (13 new — device actions and per-target grants), Rust
23/23.

## Known limitations

- Debug-signed (not for a store listing).
- System dialogs stay in the system language.
- The context budget counts messages, not tokens.
- Full list: `docs/TECH_DEBT.md`.

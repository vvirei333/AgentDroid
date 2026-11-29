# Changelog

All notable changes to AgentDroid. Versions are `0.MINOR.PATCH` while the app is
pre-1.0. Every entry below was built, installed and exercised on a physical
device (Redmi 10C, Android 16) — nothing here is "written but never run".

## [Unreleased]

### Added

- Trust Screen now lists the "Always allowed" targets (site / app / alarm) the
  user created from the confirmation dialog, each with its own **Revoke**.
  Revoking one asks again next time and leaves the others untouched.
- `PermissionManager.revokeTargetGrant(tool, target)` + 2 unit tests
  (68 Kotlin tests total).

## [0.1.2] — 2026-11-29

`versionCode 3` · `versionName 0.1.2` · APK `AgentDroid-0.1.2.apk` (8.12 MB, debug-signed)

### Added

- **Device actions** — the agent can now act on the phone, each action confirmed
  by the user, optionally permanently **for that one target**:
  - `open_url(url)` — opens an http(s) link in the default browser;
  - `list_apps()` — lists launchable apps (label + package);
  - `open_app(package)` — launches an installed app;
  - `set_alarm(hour, minute, label?)` — creates an alarm via the system clock app.
  In the confirmation dialog the user picks Deny / Allow once / Always, where
  "Always" covers only that site, that app, or alarms — never everything.
  Details: [docs/DEVICE_ACTIONS.md](docs/DEVICE_ACTIONS.md).
- **Interface language switch (English / Русский)** in Settings. The UI language
  is independent of the system locale and applies instantly without recreating
  the Activity, so switching mid-conversation does not interrupt streaming.
  Implemented as a typed `Strings` interface (`ui/i18n/Strings.kt`) injected via
  `CompositionLocal`; a new language fails to compile until every string is
  supplied.
- **Model quick-picks** in Settings — `gpt-4o-mini`, `gpt-4o`,
  `openai/gpt-4o-mini`, `claude-3-5-sonnet`, `llama3.1:8b` as chips next to the
  free-form model field.
- **Temperature slider** (0.0–2.0, step 0.05) instead of a text field.
- **Test connection** button: `GET {baseUrl}/models` with the stored key, 10 s
  timeout, reports `HTTP <code> — <body>` or the transport error. Costs no tokens.
- **Empty-state prompts**: three example requests that fill the input on tap
  ("What device am I running on?", "List the files in my granted folder",
  "Create notes.txt with a summary of this chat").
- **Sessions sheet**: "New chat" row, active session highlighted with a
  "current" badge, relative timestamps.
- Audit log rows for `allowed by persistent grant` / `allowed by session grant` /
  `denied: …` are now localized instead of leaking English decision codes into
  the Russian UI.

### Changed

- Top bar is icon-only (sessions / share / new chat). The labeled variant did
  not fit once labels were translated (Russian labels are longer).
- Send button is a filled primary circle when there is text to send and a
  translucent arrow when disabled — the previous state was ambiguous.
- Token counts per message are hidden by default and appear on tap.
- Trust presets are translated (Осторожный / Сбалансированный / Продвинутый) and
  the preset row scrolls horizontally instead of squeezing the last chip.

### Fixed

- **Release builds were missing `fs_*` and `termux_*` tools.** The tool providers
  are resolved by class name at runtime and R8 renamed/stripped them, so the
  release APK silently exposed only `get_device_info` while debug builds had all
  seven tools. Added keep rules in `app/proguard-rules.pro`; verified on the
  release APK (Tools list shows all 7, `Audit`/grant rows appear).
- Device-action tools failed on Android 14+/Google Clock: added the missing
  `<queries>` (package visibility) entries and the `com.android.alarm.permission.SET_ALARM`
  permission; `set_alarm` now falls back to opening the clock app with the time
  prefilled instead of silently failing.
- Audit log english decision strings in Russian UI (see above).
- Preset chip label wrapping to three lines on long Russian words.

## [0.1.1] — not released

Development iteration only (multi-session chat, audit log readability, trust
screen polish). Superseded by 0.1.2; no artifacts were published.

## [0.1.0] — 2026-11-28

First public build, tag `v0.1.0`.

- Rust core via UniFFI: streaming chat, agent loop, tool-call parsing, provider
  adapter for OpenAI-compatible endpoints.
- Permission manager: ASK / DENY / ALLOW_SESSION / ALLOW_PERSISTENT, Sensitive
  actions always confirmed, per-directory scopes, trust presets with full
  preview, one-tap revoke-all.
- Tools: `get_device_info`, SAF file tools (`fs_list`, `fs_read`, `fs_create`),
  MediaStore Downloads (`downloads_create`), optional Termux module
  (`termux_status`, `termux_run` with a 5-command allowlist).
- Audit log, API key in Android Keystore, R8-minified release APK.

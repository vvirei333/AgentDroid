# AgentDroid 0.1.4 — release notes

**Date:** 2026-11-29 · **versionCode:** 5 · **versionName:** 0.1.4
**APK:** `AgentDroid-0.1.4.apk` · **Size:** 8,141,825 bytes (8.14 MB)
**SHA-256:** `4024C19B99C0EAA8BB168D8F654169017707CFC28D118F6FEABD41F9F56CEAA9`

Signature: debug keystore (same as 0.1.0–0.1.3) — fine for manual installs, not
for a store listing. See `docs/TECH_DEBT.md` #28.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.4.apk
```

A polish release on top of 0.1.3 — no data model or permission changes, upgrades
keep sessions, the API key and every grant.

## What is new

### Trust Screen tells the truth about the two locks

The screen-reading capability has two switches: the app switch and the Android
accessibility service. Until now the second one was invisible from inside the
app.

- Under the **Screen reading** switch the Trust screen now shows the live state
  of the Android side: **"Android service: on"** or, in red,
  **"Android service: off — the tool will refuse"**. It is polled every two
  seconds, so coming back from Android settings immediately updates the line.
- Every tool whose platform capability is off now carries a red line under its
  grant: **"Capability is off — this tool will refuse"**. A persistent grant no
  longer looks like it works when it cannot.

### Smaller fixes

- The accessibility service label and description are localized for a Russian
  system locale, so the Android accessibility list shows "Чтение экрана
  AgentDroid"; other locales fall back to English.
- The audit log shows "capability off for '<tool>'" in the UI language instead
  of a raw English string.

### Under the hood

- `PlatformCapabilities.capabilityFor()` is now the single source of truth for
  "tool → capability"; both the tool host and the Trust UI use it, and a unit
  test fails if they ever disagree.

## Verified on device

Redmi 10C, Android 16 / SDK 36, release APK from this build:

- `versionName=0.1.4`, the accessibility service is present after R8 and bound;
- with the service enabled the status line is grey/green "on"; clearing
  `enabled_accessibility_services` turns it red "off" within the 2 s poll,
  restoring it turns it back — screenshots 54 and 55;
- `read_screen` still reads the screen end to end on this build;
- Trust screen shows red warnings under `downloads_create`, `termux_status`,
  `termux_run` (their switches are off) and none under `read_screen`.

## Tests

- Kotlin: **87/87** (`./gradlew testDebugUnitTest`) — one new test for the
  capability mapping.
- Rust: 23/23 (`cargo test --workspace`) — unchanged.

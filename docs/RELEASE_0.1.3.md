# AgentDroid 0.1.3 — release notes

**Date:** 2026-11-29 · **versionCode:** 4 · **versionName:** 0.1.3
**APK:** `AgentDroid-0.1.3.apk` · **Size:** 8,141,513 bytes (8.14 MB)
**SHA-256:** `AC2387FBAB8F1BA775C4A0EBE01364489BBF2F61B7C5246DAA5857884FE02D54`

Signature: debug keystore (same as 0.1.0–0.1.2) — fine for manual installs, not
for a store listing. See `docs/TECH_DEBT.md` #28.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.3.apk
```

Upgrades over 0.1.2 keep sessions, the API key and existing grants (same
signature).

## What is new

### The agent can see the screen (`read_screen`)

A new tool hands the model what is currently on screen as compact text: element
class, visible text, content description, view id, screen bounds and
tappable/editable flags.

Three independent locks, each must be opened separately:

1. the `:tools:accessibility` module is part of the build (otherwise the service
   is not in the APK at all);
2. the switch **Settings → Platform capabilities → Screen reading**;
3. the **AgentDroid screen reader** service enabled in Android accessibility
   settings (the app only opens that screen — only a human can turn it on).

On top of that, every call still goes through the normal permission dialog; the
default is "Ask every time" and "Always" can be granted for this tool alone. If
the switch is off, the agent does not ask a pointless question: the call fails
immediately with a reason the model relays to the user (screenshot 53).

Limits: read-only (no taps, no typing), password fields are returned as
`<password field>`, text is capped at 120 characters, the tree at 200 nodes, and
screen text is marked as untrusted data.

Details: [M8_REPORT.md](M8_REPORT.md).

### "Always allowed" targets, listed and revocable

The Trust screen now has **"Always allowed: sites and apps"**: every per-target
grant (site / app / alarm) created with the "Always" button, each with its own
**Revoke**. Revoking one target leaves the others untouched and brings the
dialog back.

### Security (audit follow-up)

- Platform grants in ToolHost are now a **fail-closed allowlist**: a tool that is
  not listed gets no grant (it used to be `else -> true`).
- The Termux capability switch is actually consulted for `termux_run` (the check
  used to be shadowed by the file-tool branch).
- "Revoke all" releases persistable SAF permissions instead of only forgetting
  the paths.
- Directory lookup by label compares the full path: `Download/NotAgentDroid` no
  longer answers to "AgentDroid".
- Termux `ls` rejects `..`, `.`, `//` and trailing slashes.
- The dead `ToolPolicy.scopes` field is gone (it implied scoping that never
  existed).

## Verified on device

Redmi 10C, Android 16 / SDK 36, release APK from this build:

- the service appears in `dumpsys package` and is bound (`Bound services:`);
- the agent read the screen of its **own** settings and of the system settings
  ("Sound & vibration", "Search settings") — screenshots 49–52;
- the `read_screen` dialog uses Deny / Allow once / Always;
- with the switch off, `read_screen` fails without a dialog and with a clear
  reason ("platform capability off …"); turning it back on reads again —
  verified on the release APK.

## Tests

- Kotlin: **86/86** (`./gradlew testDebugUnitTest`) — was 68.
- Rust: 23/23 (`cargo test --workspace`) — unchanged.

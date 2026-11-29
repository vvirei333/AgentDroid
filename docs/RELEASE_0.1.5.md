# AgentDroid 0.1.5 — release notes

**Date:** 2026-11-29 · **versionCode:** 6 · **versionName:** 0.1.5
**APK:** `AgentDroid-0.1.5.apk` · **Size:** 8,174,585 bytes (8.17 MB)
**SHA-256:** `AB70D596591E849BB1C78BF281FB18F245D09740C84E7F92F13169B021E1370D`

Signature: debug keystore (same as 0.1.0–0.1.4) — fine for manual installs, not
for a store listing. See `docs/TECH_DEBT.md` #28.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.5.apk
```

The first release where the agent can *act* on the screen, not just read it.
Upgrades keep sessions, the API key and every grant.

## What is new

### The agent can touch the screen — if you let it

Three new tools, each behind a second switch that is off by default
(**Settings → Trust → Platform capabilities → Screen actions**):

- **`screen_tap`** taps one element by its visible label.
- **`screen_type`** replaces the text of an editable field.
- **`screen_scroll`** scrolls the screen up or down.

Reading the screen can stay enabled while acting on it stays impossible: the
reading switch never unlocks the action tools, and the action switch never
unlocks reading by itself. Both still need the Android accessibility service.

### Confirmed per label, revocable one by one

- `screen_tap` and `screen_type` are Sensitive: **every new label or field asks
  first** ("The agent wants to tap \"Settings\" on your screen.").
- **Always** binds to that *one* label, not to the tool and not to the screen:
  Trust then lists `Settings — screen_tap` with its own **Revoke** button.
- A Sensitive action with no concrete target does not offer "Always" at all —
  the button would promise a grant the Permission Manager will not honor.
- `screen_scroll` is Mutating and follows your normal policy.

### Built from node actions, not gestures

The service still requests only window content: no `canPerformGestures`, no key
events. Taps are `ACTION_CLICK` on the element (or its nearest clickable
ancestor), text uses `ACTION_SET_TEXT`, scrolling uses
`ACTION_SCROLL_FORWARD/BACKWARD`. Password fields can receive text but are still
never read back, and screen text remains untrusted data.

## Verified on device

Redmi 10C, Android 16 / SDK 36, release APK from this build:

- the Trust screen shows the new switch plus the Android service status;
- "tap the Settings tab on my screen" produced the tap confirmation, and after
  **Allow** the tab really opened (log: `NeedsUser` → `executing screen_tap`);
- **Always** created `Settings — screen_tap` in the target-grant list; a repeat
  tap ran without a dialog, and revoking the row made it ask again;
- "scroll down then type hello in the Message field" produced the scroll and
  type confirmations, and `hello` really landed in the input field;
- chat shows the new chips ("Tap on screen", "Type on screen", "Scroll screen").

Screenshots: `60_screen_tap_permission.png`, `61_screen_scroll_permission.png`,
`62_screen_tap_target_grant.png`, `63_screen_typed_hello.png`.

## Tests

- Kotlin: **111/111** (`./gradlew testDebugUnitTest`) — 9 new tests: label
  matching and normalization, bounded targets, one-label grants, capability
  mapping.
- Rust: 23/23 (`cargo test --workspace`) — unchanged.

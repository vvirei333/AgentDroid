# AgentDroid 0.1.8 — Material 3

This release is a UI-only pass. Tool behavior, permissions and the Rust core
are unchanged from 0.1.7.

## What changed

- **Material 3 components everywhere.** Custom top bars were replaced with
  `TopAppBar`; the session switcher is a `ModalBottomSheet` with `ListItem`
  rows and a selected-state container; audit entries and trust rows use
  `ListItem`; profile, model and theme pickers use segmented buttons and
  suggestion chips.
- **Appearance settings.** System / Light / Dark is now a first-class setting
  (persisted, applies without an Activity restart), and Material You can be
  turned off independently on Android 12+ to fall back to the baseline
  palette.
- **Correct color roles and contrast.** All screen colors come from
  `MaterialTheme.colorScheme`; message bubbles, inline code, tool chips, audit
  badges and metadata no longer rely on hand-picked colors or on colors that
  disappear on a colored bubble.
- **Edge-to-edge done properly.** System bar icon appearance follows the app
  theme (not just the system dark mode), app bars no longer double-apply the
  status-bar inset, and the keyboard inset is no longer counted twice (the
  input bar now sits right on top of the keyboard). Permission and preset
  dialogs scroll instead of overflowing.

## Verification

Built, installed and exercised on a Redmi 10C (Android 16 / SDK 36):

- Kotlin 120/120 unit tests, Rust 23/23.
- Light and dark themes, Material You on/off, all three tabs, the sessions
  sheet and the permission dialogs checked on device.
- Screenshots: `72_m3_welcome_dark`, `73_m3_settings_dark`, `74_m3_settings_light`,
  `75_m3_welcome_light`, `76_m3_activity_light`, `77_m3_sessions_sheet`,
  `78_m3_activity_dark`, `79_m3_permission_dialog` in `docs/screenshots/`.

## Artifact

- `dist/AgentDroid-0.1.8.apk` — 8,223,737 bytes
- versionCode 9, versionName 0.1.8
- SHA-256: `05786123D5A4F1E2258BAAA1D911EC5F5F824443AE688E54AD5342A0EA62E62D`
- Still debug-signed (TECH_DEBT #28).

## Known limitations

- Tool activity remains an inline chip in the assistant message rather than a
  dedicated M3 component (TECH_DEBT #40).
- Single-column phone layout only; no tablet/foldable panes yet.
- No Compose UI tests yet — visual checks are manual screenshots.

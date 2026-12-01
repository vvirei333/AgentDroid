# Changelog

All notable changes to AgentDroid. Versions are `0.MINOR.PATCH` while the app is
pre-1.0. Every entry below was built, installed and exercised on a physical
device (Redmi 10C, Android 16) — nothing here is "written but never run".

## [0.1.12] — 2026-12-01

### Added

- Phone essentials: `set_timer` creates a real countdown through the system
  clock app, `open_dialer` prefills a number, `compose_sms` opens the SMS
  composer with a recipient and body, and `open_settings` opens a closed
  whitelist of system settings pages. Dialer and SMS never place a call or
  send a message; the user confirms in the system UI.
- Package-visibility queries for `SET_TIMER`, `DIAL`/`tel` and
  `SENDTO`/`smsto`; no new dangerous permissions.
- The HTTP user agent now takes the version from `BuildConfig` instead of a
  hard-coded string.

### Tests

- Kotlin **219/219** JVM (app 169, core:model 8, fs 13, termux 16,
  accessibility 13), 0 failures. New `PhoneToolsTest` covers number
  normalization, SMS length, the settings allowlist and scoped targets.
- CI [46568068507](https://github.com/vvirei333/AgentDroid/actions/runs/46568068507):
  219 JVM and 9/9 instrumented on the API 35 emulator; signed release APK verified.
- Temporary device smoke (removed after the run) **4/4** on the Redmi 10C,
  Android 16: `set_timer(120)` created a visible countdown, `open_dialer` and
  `compose_sms` opened with `+79991234567`, and `open_settings("wifi")`
  opened Wi-Fi settings.

### Security

- `open_dialer` and `compose_sms` are Sensitive and target-scoped to the
  normalized number; they add no `CALL_PHONE`, `SEND_SMS` or `READ_CONTACTS`
  permission. `set_timer` is Sensitive; `open_settings` is ReadOnly and never
  changes a setting.
## [0.1.11] — 2026-11-30

### Added

- Daily-driver tools: `search_web` (opens DuckDuckGo, or Yandex for a Russian
  system locale; never pretends to read the results), SSRF-safe `web_fetch`
  for one public page, `create_calendar_event` through the system editor,
  `share_text` through the system chooser, `open_maps` with a browser
  fallback, and read-only `get_device_status` (battery, network, screen,
  media volume, ringer mode). All appear in the Trust list; Sensitive actions
  keep live confirmation and scoped targets.
- `ACCESS_NETWORK_STATE` (normal permission) and package-visibility queries
  for the calendar editor, share sheet and maps.

### Tests

- Kotlin **215/215** JVM (app 165, core:model 8, fs 13, termux 16,
  accessibility 13), 0 failures; Android 16 device **9/9** instrumented.
- CI [46318054181](https://github.com/vvirei333/AgentDroid/actions/runs/46318054181):
  215 JVM and 9/9 instrumented on the API 35 emulator; signed release APK verified.
- Temporary device smoke (removed after the run) **6/6**: status returned
  battery/media values, `web_fetch` read "Example Domain" from example.com,
  the calendar editor opened with a test title, and maps/share/search opened
  without an ActivityNotFoundException.

### Security

- `web_fetch` accepts http(s) only, rejects embedded credentials, resolves and
  checks every redirect, and blocks loopback/private/link-local/CGNAT/
  multicast/0.0.0.0/8/broadcast addresses. Body capped at 1.5 MB and output at
  12k characters. Calendar/share/maps use system Intents; no SMS, contacts or
  silent-send permissions were added.

## [0.1.10] — 2026-11-29

### Added

- Plugin execution end-to-end: discovery through the bind action, one bound
  service per call with a 30 s timeout, strict `{result, is_error}` envelope,
  bounded arguments/results, per-package signer pinning, enable/disable with a
  fingerprint confirmation, and a sample `:samples:plugin-echo` APK. Plugin
  tools appear in the registry and trust list immediately; core tool names
  cannot be shadowed. Grant, signer, installed manifest and the tool spec are
  rechecked before every call, so a stale tool cannot run after disable or a
  plugin update. A real device bind/IPC test runs in CI, and a release-build run
  with a local OpenAI-compatible fixture had the model call `echo_say` and
  received the plugin's result.

### Tests

- Kotlin 207/207 JVM (app 157, core:model 8, fs 13, termux 16, accessibility 13),
  Rust 23/23, Android 16 device 9/9 instrumented; release APK signed with the
  project release key.

### Fixed

- Settings → Save no longer flashes “Saved” when nothing changed; the button
  stays disabled until the key, endpoint, model, prompt or temperature differs.
- A failed turn shows a localized, actionable card (connection, Base URL, key,
  model or rate limit) with an Open Settings action and optional technical
  details instead of a raw provider error string and an empty bubble.

## [0.1.9] — 2026-11-29

### Added

- Apache-2.0 licensing: `LICENSE`, `NOTICE`, README license section,
  `docs/THIRD_PARTY_LICENSES.md` (Rust + Android dependency audit).
- `docs/COMPATIBILITY.md`: verified matrix, manual smoke checklist and known
  platform risks.
- API 28 compatibility tests (31) running the storage and permission suites
  under Robolectric Android 9. Full JVM suite is now 196 tests.
- GitHub Actions CI (`.github/workflows/ci.yml`): Rust formatting and workspace
  tests, then Android unit tests, a signed release APK and instrumented tests on
  an API 35 emulator (Ubuntu, JDK 17, NDK r28c); APK kept as a build artifact
  for 7 days.
- Room migrations: schema export to `app/schemas/`, a real 1→2 migration that
  keeps sessions/messages and adds `audit_events`, no more destructive fallback,
  and an instrumented migration test (5 device tests total, including real
  PackageManager signing metadata).
- Release signing: a 4096-bit RSA release keystore (stored outside the repo),
  `keystore.properties` consumed by Gradle, and GitHub secrets that make CI
  produce a release-signed APK. Builds without the file still fall back to the
  debug key.
- Tool/plugin API v1 freeze: versioned `ToolSpec`/`ToolApi` with explicit
  name, semver, size and capability rules; `PluginManifest` + JSON codec;
  host-side target extraction (URL host, package, path, screen label, fixed
  alarm/clipboard buckets). `docs/PLUGIN_API.md` defines the manifest, APK
  signature trust and v1 compatibility rules. 25 new JVM tests.
- Plugin validation loader: reads the manifest asset from an installed APK
  (256 KiB cap, strict UTF-8), enforces a SHA-256 signer allowlist, rejects
  debuggable builds and package/id/version drift, and checks
  `min_agent_version`. 20 new JVM tests.
- Instrumented tests (`:app:connectedDebugAndroidTest`): real-SQLite Room
  round-trip and audit ordering, plus a `MainActivity` launch smoke test.
  Test tags (`screen_chat`, `screen_activity`, `screen_settings`, `nav_*`) and
  `testInstrumentationRunner` prepare the Compose UI tests that follow.

### Changed

- `ToolRegistry` validates every tool against API v1 before registration and
  builds model descriptors from the validated specs; malformed tools fail the
  build/test instead of reaching the model.
- One process-wide `ChatDatabase` instead of a second Room instance opened (and
  leaked) by the audit screen on every visit.
- `scripts/build-rust.sh` is cross-platform and generates UniFFI bindings from
  an unstripped debug build: release builds use `strip = true`, which removes
  the metadata and made bindgen silently emit nothing on Linux.
- Rust sources are formatted with `cargo fmt`; `ToolCallAccumulator::apply` is
  private, removing a private-interface warning.

## [0.1.8] — 2026-11-29

### Changed

- The whole UI now follows Material 3: `TopAppBar` on every screen,
  `ListItem`-based sessions sheet, audit log and trust rows, segmented buttons
  for language and theme, suggestion chips for models, tonal badges built from
  `colorScheme` roles.
- Message bubbles use primary/surfaceContainerHigh with matching `on*` content
  colors; metadata and inline code stay readable on colored bubbles.
- Edge-to-edge: inner app bars no longer re-apply the status-bar inset,
  system bar icons follow the in-app theme instead of only the system mode,
  and Scaffold insets are consumed so `imePadding()` no longer leaves a gap
  between the input bar and the keyboard.
- Permission and preset dialogs scroll when their text is long.

### Added

- Appearance settings: System / Light / Dark, persisted and applied without an
  Activity restart.
- Independent Material You toggle on Android 12+ (baseline palette when off).

### Tests

- Kotlin 120/120, Rust 23/23 (no logic changes).

## [0.1.7] — 2026-11-29

### Added

- `fs_copy`: copy one file to another relative path inside the granted tree.
- `fs_move`: copy + delete the source (Sensitive, no "Always"; the copy stays
  and is reported if deleting the original fails).
- `fs_tree`: bounded folder listing (depth 1..4, 300 entries, `truncated` flag)
  with paths relative to the granted root.
- `clipboard_write` (Mutating, shows the text in the dialog) and
  `clipboard_read` (Sensitive, foreground only, warns about passwords).

### Fixed

- Copying used `DocumentsContract.copyDocument`, which the Download provider
  rejects ("copying is not supported"). It now streams through the
  ContentResolver with a 32 MB cap and cleans up a partial destination.

### Tests

- Kotlin 120/120 (app 78, fs 13, termux 16, accessibility 13), Rust 23/23.

## [0.1.6] — 2026-11-29

### Added

- File management, still strictly inside SAF-granted folders: `fs_delete`,
  `fs_rename`, `fs_mkdir`. Deleting is Sensitive and asks per file path;
  "Always" binds to that one relative path and is revocable in Trust.
- All file tools accept relative subpaths now (`probe/notes.txt`), so the agent
  can work inside folders it created instead of only at the granted root.
- `fs_list` can list a subfolder (optional `path`).

### Changed

- The delete dialog names the exact file ("delete \"probe/done.txt\"...") and
  warns that there is no undo. The rename dialog shows from → to.
- Path validation rejects absolute paths, `..`, empty segments, backslashes
  and more than 8 nested levels before anything touches storage.

### Tests

- Kotlin 117/117 (app 78, fs 10, termux 16, accessibility 13), Rust 23/23.

## [0.1.5] — 2026-11-29

### Added

- Screen actions, behind their own switch (`Settings → Trust → Platform
  capabilities → Screen actions`), off by default:
  - `screen_tap` taps one element by its visible label;
  - `screen_type` replaces the text of an editable field;
  - `screen_scroll` scrolls the screen up or down.
- `screen_tap` and `screen_type` ask for every new label/field; "Always" binds
  to that one label and appears in Trust as an individually revocable target
  (`Settings → screen_tap`). Reading can stay enabled while acting stays off.
- Confirmation dialogs say what will happen ("tap Settings on your screen")
  and hide "Always" when a Sensitive action has no concrete target.

### Changed

- Screen actions use node actions, not gestures: the service still does not
  request `canPerformGestures`, and password fields can receive text but are
  never read back.

### Tests

- Kotlin 111/111 (app 78, fs 4, termux 16, accessibility 13), Rust 23/23.

## [0.1.4] — 2026-11-29

### Added

- Trust Screen shows the live state of the Android accessibility service
  ("Android service: on/off") under the screen-reading switch, polled every 2 s
  so the user sees the effect of returning from Android settings.
- Trust Screen marks every tool whose platform capability is off with a red
  "capability is off — this tool will refuse" line, so a persistent grant never
  looks like it works when it cannot.
- The accessibility service label and description are localized for a Russian
  system locale (`values-ru`); other locales fall back to English.

### Changed

- Chat renders tool calls as compact chips ("⚙ Reading screen") instead of raw
  "🔧 read_screen" lines, and understands the small Markdown subset models emit
  (bold, inline code, fenced code blocks).
- Empty chat offers a "What is on my screen right now?" prompt, but only when
  both the app switch and the Android service are on.
- The scroll-to-bottom button appears when the user has scrolled away; auto-
  scroll no longer drags the list from under a reading thumb.
- You can type the next message while the model is still streaming.
- Confirmation dialogs use friendly tool names instead of identifiers.
- `PlatformCapabilities.capabilityFor()` is the single source of truth for
  "tool → capability", shared by ToolHost gating and the Trust UI, with a unit
  test that keeps the two in agreement.
- The audit log renders `platform capability off: '<tool>'` in the UI language
  instead of raw English.

### Fixed

- "Stopped by user" and the placeholder session title "New chat" leaked English
  into the Russian UI; both are localized now (the placeholder title is stored
  empty and rendered in the app language).

### Tests

- Kotlin: 102/102 (15 new: tool-chip segmentation, Markdown subset, tool labels
  in both languages).

## [0.1.3] — 2026-11-29

`versionCode 4` · `versionName 0.1.3` · APK `AgentDroid-0.1.3.apk` (debug-signed)

### Added

- **M8: accessibility screen reading** (`read_screen`, optional `:tools:accessibility`
  module). Read-only UI tree as compact text: class, visible text, content
  description, view id, screen bounds and tappable/editable flags. Password
  fields are masked, text is capped at 120 chars / 200 nodes, and screen text is
  marked as untrusted data. Requires BOTH the app capability switch and the
  user-enabled Android accessibility service.
- Trust Screen: "Always allowed: sites and apps" section listing every per-target
  grant with an individual **Revoke** (`revokeTargetGrant`).

### Security

- ToolHost platform grants are now a **fail-closed allowlist** (`PlatformCapabilities`):
  a tool not named there gets no grant (was `else -> true`).
- The Termux capability switch is actually consulted for `termux_run` (it was
  shadowed by the file-tool branch, so only registration-time gating worked).
- `revokeTrees()` releases the persistable SAF URI permissions instead of only
  forgetting them.
- `findTreeByLabel()` matches the full path exactly — `Download/NotAgentDroid` no
  longer answers to "AgentDroid".
- Termux `ls` rejects `..` / `.` / `//` segments and trailing slashes.
- Dead `ToolPolicy.scopes` field removed (it implied scoping that never existed).
- A tool whose platform capability is off now fails closed **without** a pointless
  confirmation dialog: the agent gets a precise reason ("platform capability off …")
  and tells the user what to enable.

### Tests

- Kotlin 86/86 (was 68): +8 `ScreenTree` renderer, +7 `PlatformCapabilities`,
  +2 tree-grant scoping, +1 Termux traversal.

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

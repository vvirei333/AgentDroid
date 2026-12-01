# Compatibility matrix

Status: 2026-12-01, after 0.1.12. This file records only what was actually run —
no "should work" rows. Add a row only with a build, a device/emulator name and a
result.

## Verified

| OS | Device | Build / method | Result |
|---|---|---|---|
| Android 16 (SDK 36) | Redmi 10C (`a7c48a2`), HyperOS | 0.1.7–0.1.12 release APK, manual | Pass: chat, streaming, tools, permission dialogs, SAF, accessibility, Termux, audit, all three tabs, light/dark/dynamic themes, keyboard insets, plugin enable/disable, signer confirmation, daily-driver tools (status, page fetch, calendar, share, maps, search), phone essentials (timer, dialer, SMS composer, settings) and the localized actionable provider-error card |
| JVM (host) | Gradle, JDK 17 | `./gradlew testDebugUnitTest` | Pass: 219/219 tests (app 169, core:model 8, fs 13, termux 16, accessibility 13), 0 failures |
| Android 9 (API 28) | Robolectric 4.14.1, x86_64 | `:app:testDebugUnitTest --tests "*Api28Test"` | Pass: 31/31 tests (storage 8, permission 12, trust presets 11) |
| Android 16 (SDK 36) | Redmi 10C (`a7c48a2`), HyperOS | `:app:connectedDebugAndroidTest` | Pass: 9/9 instrumented tests (Room round-trip, audit ordering, 1→2 migration, activity launch, PackageManager signer/APK metadata, real plugin bind/IPC, grant/tool construction, changed-signer detection, stale-tool rejection after disable) |
| Android 15 (API 35) | GitHub Actions emulator (`google_apis`, x86_64) | CI run [46313182034](https://github.com/vvirei333/AgentDroid/actions/runs/46313182034), `connectedDebugAndroidTest` (0.1.10) | Pass: 9/9 app instrumented tests (incl. Room 1→2 migration, signer metadata, real plugin bind/IPC and stale-tool rejection); release APK signed with the release key |
| Android 15 (API 35) | GitHub Actions emulator (`google_apis`, x86_64) | CI run [46318054181](https://github.com/vvirei333/AgentDroid/actions/runs/46318054181), 0.1.11 | Pass: 215 JVM tests and 9/9 instrumented tests; signed release APK verified |
| Android 15 (API 35) | GitHub Actions emulator (`google_apis`, x86_64) | CI run [46568068507](https://github.com/vvirei333/AgentDroid/actions/runs/46568068507), 0.1.12 | Pass: 219 JVM tests and 9/9 instrumented tests; signed release APK verified |
| Android 16 (SDK 36) | Redmi 10C (`a7c48a2`), HyperOS | 0.1.12 release APK, temporary `PhoneToolsSmokeTest` (removed) | Pass: 4/4 — `set_timer(120)` created a visible countdown; `open_dialer` and `compose_sms` opened with `+79991234567`; `open_settings("wifi")` opened Wi-Fi settings |

## Not verified yet

| OS | Target | Why not |
|---|---|---|
| Android 8.0–8.1 (26–27) | minSdk floor | no device or emulator image on the build machine |
| Android 10–15 (29–35) | runtime permissions, scoped storage, clipboard restrictions | no devices in hand |
| Samsung One UI, Pixel, other OEMs | accessibility service persistence, SAF providers | only Xiaomi hardware available |
| Emulator sweep (local) | API 26/28/30/33 | local x86_64 emulator refuses to start: "Android Emulator hypervisor driver is not installed" (AEHD/WHPX missing on the build host); CI covers API 35 only |

The local emulator gap is an environment limitation, not an app bug. CI already
boots an API 35 emulator and runs the instrumented suite on every push. A full
API 26/28/30/33 sweep still needs a host with AEHD/WHPX or more CI matrix legs;
`scripts/compat-matrix.ps1` (planned) will cover the manual smoke checklist.

## Per-OS code paths that need coverage

| Area | Android version guard | What can break |
|---|---|---|
| Dynamic color | S+ (`Build.VERSION.SDK_INT >= 31`) | palette fallback, contrast of tonal badges |
| Material You toggle | S+ only | switch hidden on older versions; no crash |
| Edge-to-edge / system bars | `WindowCompat` backport | light status-bar icons on API 26–29 |
| IME insets | `WindowInsets.ime`, `consumeWindowInsets` | input bar hidden behind keyboard |
| SAF tree grants | all supported | Downloads vs Drive providers return different URIs |
| MediaStore writes | Q+ scoped storage vs legacy | `downloads_create` on API 26–28 |
| Clipboard | 29+ foreground-only access | `clipboard_read` denied in background |
| Accessibility service | all supported | OEMs kill/limit the service; MIUI autostart |
| Termux integration | all supported | Termux from F-Droid vs Play, different UID/socket |
| Foreground service | 26+ notification channel, 34+ type | agent run stops when screen sleeps |

## Manual smoke checklist (per device)

1. Fresh install → first launch shows welcome, no crash.
2. Settings: save key/provider, test connection, switch EN/RU.
3. Theme: System / Light / Dark, Material You on/off; status-bar icons stay
   visible in every combination; choice survives a cold start.
4. Chat: streaming reply, stop button, new chat, rename/delete, sessions sheet.
5. Tool call with ASK policy → permission dialog → Deny, then Allow once,
   then Always; audit tab reflects each decision.
6. SAF: grant a folder, `fs_list`/`fs_read`/`fs_create`, copy/move, tree.
7. Accessibility: enable service, read screen; disable → tool fails closed.
8. Termux (if installed): run allowlisted command; without Termux the tool
   reports "not installed" instead of crashing.
9. Keyboard: focus input, rotate, close keyboard — no gap, no hidden field.
10. Background: send a long request, press Home, return — stream state is sane.
11. Daily tools: `get_device_status` returns battery/network/sound; `web_fetch`
    reads `https://example.com`; calendar opens a prefilled editor; share opens
    the chooser; maps and `search_web` open without ActivityNotFoundException.
12. Phone essentials: `set_timer` shows a countdown; `open_dialer` and
    `compose_sms` open with the number prefilled (nothing is called or sent);
    `open_settings` opens the requested page from the whitelist.

## Known platform risks (to test, not fixed yet)

- **MIUI/HyperOS** may block autostart and kill the accessibility service after
  a reboot; the app reports the service as off instead of silently failing.
- **SAF providers**: some file managers return virtual documents without
  `openDocument` support; `fs_*` must surface a readable error.
- **Android 10+ clipboard**: reads only work while the app has focus.
- **Termux**: RUN_COMMAND permission and `com.termux` package must be present;
  the allowlist is enforced on our side regardless.
- **Doze**: long agent runs need the foreground service; verify it survives
  screen-off on OEM builds.

## Reproduce

```powershell
# logic-level API 28 coverage (no device needed)
./gradlew.bat :app:testDebugUnitTest --tests "*Api28Test"

# full JVM suite
./gradlew.bat testDebugUnitTest

# instrumented tests (connected device or emulator)
./gradlew.bat connectedDebugAndroidTest

# physical device smoke
adb install -r dist/AgentDroid-0.1.12.apk
adb shell am start -n app.agentdroid/.MainActivity
```

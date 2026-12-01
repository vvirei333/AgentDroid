# AgentDroid 0.1.12 — phone essentials

Released 2026-12-01. This release makes the agent useful for everyday phone
tasks: start a timer, open the dialer with a number, prepare an SMS, and jump
to the right system settings page — while keeping calls, SMS and settings
changes in the user's hands.

## What's new

| Tool | Risk | What it does |
|------|------|--------------|
| `set_timer(seconds, label?)` | Sensitive | Creates a countdown through the system clock app (`AlarmClock.ACTION_SET_TIMER`, 60–86400 s). If the clock app refuses silent creation, it opens prefilled so the user presses Start. |
| `open_dialer(phone_number)` | Sensitive | Opens `ACTION_DIAL` with a normalized number (optional leading `+`, 3–20 digits). It never places the call. |
| `compose_sms(phone_number, text)` | Sensitive | Opens `ACTION_SENDTO` with `smsto:`, recipient and body (up to 1000 chars). The user chooses the SIM and presses Send. |
| `open_settings(page)` | ReadOnly | Opens one page from a closed whitelist: `settings`, `wifi`, `bluetooth`, `mobile_data`, `battery`, `display`, `sound`, `notifications`, `apps`, `accessibility`. It never flips a switch. |

All four appear automatically in Settings → Autonomous mode. The timer,
dialer and SMS are Sensitive and keep live confirmation; dialer and SMS
grants are scoped to the normalized number.

## Safety and privacy

- No new dangerous permissions: no `CALL_PHONE`, `SEND_SMS`, `READ_CONTACTS`
  or location. The dialer and SMS composer are system Intents; the user
  completes the action in the system UI.
- `open_settings` is a closed allowlist. It cannot launch arbitrary
  activities, change a setting or open developer options.
- `set_timer` uses the system clock app; it does not read or cancel existing
  timers. A failed silent create falls back to a prefilled timer, and the
  result says so instead of claiming success.
- Package visibility is declared for `SET_TIMER`, `DIAL` + `tel`, and
  `SENDTO` + `smsto`; without it Android 11+ would report no app.

## UX

- Confirmation details show `timer · 10 min`, the normalized number, an SMS
  preview and the settings page.
- Timer labels are control-character-stripped and capped at 100 characters.
- Numbers are canonicalized (`+7 (999) 123-45-67` → `+79991234567`) before
  both the target grant and the Intent, so a grant cannot be bypassed with
  formatting whitespace.
- Failure JSON stays short and model-readable: no dialer, no SMS app, no
  clock app, unknown settings page.

## Verification

- JVM: **219/219** tests (app 169, core:model 8, fs 13, termux 16,
  accessibility 13), 0 failures.
- CI [46568068507](https://github.com/vvirei333/AgentDroid/actions/runs/46568068507):
  219 JVM and 9/9 instrumented on the API 35 emulator; release APK signature verified.
- Temporary device smoke (removed after the run) **4/4** on the Redmi 10C,
  Android 16: `set_timer(120)` created a visible countdown, `open_dialer` and
  `compose_sms` opened with `+79991234567`, and `open_settings("wifi")`
  opened Wi-Fi settings.
- Release APK installed over a clean package and launched without a
  ToolRegistry/schema crash; screenshot
  `docs/screenshots/87_m16_phone_tools.png` shows all four tools in the Trust
  list.

## Build

- versionCode **13**, versionName **0.1.12**
- `dist/AgentDroid-0.1.12.apk`
- SHA-256: `7FA718E359A581AB7DA1A294DA4CEEB13EC6484E13C35DB872EAED207223B049`
- size: `8,256,889` bytes

## Known limits

- `open_dialer` does not place a call and `compose_sms` does not send; both
  stop at the system UI by design.
- `set_timer` cannot read or cancel timers, and a vendor clock app may ignore
  silent creation; the fallback requires one tap on Start.
- `open_settings` covers only the ten whitelisted pages.

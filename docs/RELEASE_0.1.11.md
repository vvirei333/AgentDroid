# AgentDroid 0.1.11 — daily-driver tools

Released 2026-11-30. This is a capability release: the agent can now search the
web, read a public page, put an event on the calendar, share text, open maps and
answer questions about the phone's current state — without new dangerous
runtime permissions.

## What's new

| Tool | Risk | What it does |
|------|------|--------------|
| `search_web(query)` | Sensitive | Opens DuckDuckGo (or Yandex in a Russian locale) in the default browser. It deliberately does **not** read the results and says so in its result. |
| `web_fetch(url)` | ReadOnly | Fetches one public http(s) page, strips scripts/styles/tags, returns up to 12,000 readable characters plus title. |
| `create_calendar_event(title, start, duration_minutes?, location?, description?)` | Sensitive | Opens the system calendar editor prefilled with title/start/end/timezone. The user still taps Save. |
| `share_text(text, subject?)` | Sensitive | Opens the system share sheet; the user chooses the destination and sends. |
| `open_maps(query)` | Sensitive | Opens `geo:0,0?q=…`; falls back to Google Maps in the browser when no maps app is installed. |
| `get_device_status()` | ReadOnly | Battery %, charging source/status/temperature/health, network transport/validated/metered, screen on, media volume and ringer mode. |

All six appear automatically in Settings → Autonomous mode with the normal
per-tool policy controls. Sensitive tools still require a live confirmation
unless the user explicitly grants a target (a query, or `calendar`).

## Safety and privacy

- No new dangerous permissions. The only added manifest permission is the
  normal `ACCESS_NETWORK_STATE` for the read-only status tool.
- `web_fetch` is SSRF-hardened: http(s) only, embedded credentials rejected,
  every redirect re-resolved, and loopback / private / link-local / CGNAT /
  multicast targets blocked. Body capped at 1.5 MB, output at 12k chars.
- Calendar, share and maps use system Intents only. There is no silent
  calendar write, no SMS permission, no contacts permission and no silent send.
- `search_web` never fabricates search results: its JSON says the browser was
  opened and that the agent cannot read the page.
- `get_device_status` is read-only and never changes settings.

## UX

- Search accepts a natural query and builds the URL itself, so the model cannot
  forget URL-encoding or invent a broken search link.
- Search picks Yandex for a Russian system locale and DuckDuckGo otherwise.
- Calendar confirmation detail shows the title and local start time; the
  calendar editor is the second, system-level confirmation.
- Maps silently falls back to the browser instead of returning
  `ActivityNotFoundException`.
- Share uses the system chooser with no hardcoded English title.
- Failure JSON stays short and model-readable; existing localized error cards
  are unchanged.

## Verification

- JVM: **215/215** tests (app 165, core:model 8, fs 13, termux 16,
  accessibility 13), 0 failures.
- Instrumented on Redmi 10C (Android 16 / SDK 36): **9/9** existing tests.
- CI [46318054181](https://github.com/vvirei333/AgentDroid/actions/runs/46318054181):
  215 JVM and 9/9 instrumented on the API 35 emulator; release APK signature verified.
- Temporary device smoke (removed after the run): **6/6** —
  `get_device_status` returned a battery percent and media percent;
  `web_fetch("https://example.com")` returned "Example Domain"; calendar
  opened its editor with the test title; maps, share sheet and browser search
  opened without an ActivityNotFoundException.
- Debug build installed and launched without a ToolRegistry/schema crash;
  screenshot `docs/screenshots/86_m15_daily_tools.png` shows all six tools in
  the Trust list.

## Build

- versionCode **12**, versionName **0.1.11**
- `dist/AgentDroid-0.1.11.apk`
- SHA-256: `784A367E4FEADBE2A520AFAEBA9357CEFA4340505C7E70CA185BB33E2D7EE823`
- size: `8,256,757` bytes

## Known limits

- `search_web` opens the browser and cannot read the results. For a specific
  page, call `web_fetch` with its URL.
- `web_fetch` intentionally blocks LAN/private addresses, so a self-hosted
  page on the local network cannot be read.
- `create_calendar_event` needs an installed calendar app; it never writes
  silently.
- No SMS sending, call placement, contacts or notification access in this
  release — those need a stronger permission/safety design.
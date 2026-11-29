# AgentDroid 0.1.10 — release notes

**Date:** 2026-11-29 · **versionCode:** 11 · **versionName:** 0.1.10
**APK:** `AgentDroid-0.1.10.apk` · **Size:** 8,256,553 bytes (8.26 MB)
**SHA-256:** `61A974D4785BE299424AE28F99D20FBF617222EFE7873D642D47036C41F0122F`

Signature: project release key, certificate SHA-256
`17979766cb23d27d43e0ea96a8631169d64ea6976779f0d432a9cccbe5d6013e`.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.10.apk
```

0.1.0–0.1.8 were debug-signed. When upgrading from one of those builds,
uninstall once (this clears app data), then install 0.1.10:

```bash
adb uninstall app.agentdroid
adb install AgentDroid-0.1.10.apk
```

## What is new

### Plugin SDK v1 executes third-party tools

Installed plugin APKs can add tools to the agent loop. A plugin is an ordinary
Android app that declares a bound AIDL service, ships a signed
`assets/agentdroid-plugin.json` manifest, and returns a strict result envelope.
AgentDroid validates the APK, pins its signer on first enable, discovers
bindable services, and executes one call per bounded service connection.

The trust chain is deliberately narrow:

- the plugin must be installed and readable, non-debuggable, and its manifest id
  and version must match the package;
- every signing certificate must match the user-pinned set — an empty allowlist
  trusts nothing, and a signer change blocks execution until explicitly
  reviewed;
- plugin tool names cannot shadow core tools; a collision is logged and the
  core tool wins;
- normal risk policy still applies: read-only by default, confirmation when the
  policy asks, and no implicit capability grants;
- each call rechecks the grant, installed signer, manifest and the exact tool
  spec, so a stale tool is refused after disable, uninstall, signer change or a
  spec change;
- malformed envelopes, oversized arguments/results, timeouts and remote
  exceptions become tool errors without echoing raw plugin output.

Settings → Plugins lists installed plugins with their package, version,
fingerprint and tool count. Enabling shows the full SHA-256 fingerprint for
confirmation. Disable removes the grant immediately. A plugin whose signer
changed stays visible with a Review action instead of silently disappearing.

See [PLUGIN_API.md](PLUGIN_API.md) for the v1 contract and
[samples/plugin-echo](../samples/plugin-echo) for a complete sample.

### Clearer failures

A failed turn now shows one localized card instead of a raw provider string.
It explains the likely cause (connection, Base URL, rejected key, unknown
model, rate limit), offers **Open Settings**, and keeps the technical detail
behind **Details**. Internal provider details no longer leak into the chat
bubble, and the empty assistant placeholder is removed.

![Actionable provider error](screenshots/85_error_card.png)

### Smaller fixes

- Save in Settings is disabled until something changed, and no longer appears
  to do nothing when the form is untouched.
- The fake local provider and plugin test data used during the release run are
  not part of the shipped defaults; the app starts with an empty provider form.

## Verification

- Kotlin: 207/207 JVM tests, 0 failures, 0 skipped.
- Rust: 23/23 workspace tests.
- Android 16 (Redmi 10C): 9/9 instrumented tests, including a real plugin bind,
  strict-envelope IPC, runtime enable/disable, changed-signer detection and
  stale-tool rejection after disable.
- Release APK: model → `echo_say` → permission dialog → plugin IPC → result was
  exercised end to end against a local OpenAI-compatible fixture on the final
  build, then the fixture, its `adb reverse` port and all test data were removed
  from the device.

## Known limits

- The 30-second timeout returns an error and interrupts the waiting worker, but
  a Binder call already running in the plugin process may finish.
- Plugins receive JSON arguments and return a string; v1 has no host file
  handles and no in-app store or installation flow.
- Capability declarations in the manifest are validated syntax only; they grant
  nothing yet.

Full history: [CHANGELOG.md](../CHANGELOG.md).
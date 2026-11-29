# Plugin API v1 (frozen)

Status: **API v1 frozen; validation, discovery, bound-service execution and
Settings UI shipped.** The descriptor, manifest schema, codec, host-side target
extraction, installed-APK validation, AIDL transport and the sample plugin are
implemented and tested on a physical device. The host-side API surface is
stable for v1.

This document is normative for anything that wants to call itself an AgentDroid
plugin. Changes follow the rules in [Versioning](#versioning).

## Design goals

- A manifest describes **what a tool does**, never **what it is allowed to do**.
  Permissions stay in the host.
- A plugin cannot widen its own grants, choose its own risk level, or bypass the
  confirmation dialog.
- Tools are named once and keep that name forever; grants are stored by name.
- Trust comes from Android APK signing, not from a second bespoke signature
  format.

## Versioning

- `api_version` is an integer. This build implements `api_version: 1`.
- Within v1 only **additive, optional** changes are allowed: new optional
  manifest fields, new `target` kinds, new capabilities. Clients ignore unknown
  fields.
- Removing/renaming a field, changing its meaning, or changing validation rules
  requires `api_version: 2` and a new manifest envelope.
- A tool `name` is an immutable public identifier. Renaming is a new tool plus a
  `deprecated: true` entry for the old one.
- `version`/`tool version` are `MAJOR.MINOR.PATCH`; bump `MAJOR` on behavior or
  output-shape changes, `MINOR` on new optional parameters, `PATCH` on fixes.

## Manifest envelope

```json
{
  "manifest_version": 1,
  "api_version": 1,
  "plugin": {
    "id": "com.example.weather",
    "version": "1.0.0",
    "name": "Weather",
    "description": "Forecasts for the agent.",
    "min_agent_version": "0.1.9",
    "tool_prefix": "weather_"
  },
  "tools": [
    {
      "name": "weather_forecast",
      "version": "1.0.0",
      "description": "Forecast for a city.",
      "risk": "read_only",
      "target": "none",
      "capabilities": ["network"],
      "deprecated": false,
      "parameters": {
        "type": "object",
        "properties": { "city": { "type": "string" } },
        "required": ["city"]
      }
    }
  ]
}
```

### Envelope fields

| Field | Rules |
|-------|-------|
| `manifest_version` | `1`; envelope version, independent of `api_version`. |
| `api_version` | `1`; the tool API the manifest targets. |
| `plugin.id` | Reverse-DNS, lower-case, ≤128 chars (`^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$`). |
| `plugin.version` | `MAJOR.MINOR.PATCH`. |
| `plugin.name` | 1..80 chars, shown in Settings. |
| `plugin.description` | ≤512 chars. |
| `plugin.min_agent_version` | Semver; loader refuses older app builds. |
| `plugin.tool_prefix` | Lower-case, 2..16 chars, ends with `_`; every tool name starts with it. |
| `tools` | 1..64 entries, unique names. |

### Tool fields

| Field | Rules |
|-------|-------|
| `name` | Lower snake case, 2..64 chars, starts with `plugin.tool_prefix`. |
| `version` | Tool implementation semver. |
| `description` | 1..4096 chars; this is what the model reads. |
| `risk` | `read_only`, `mutating`, or `sensitive`. |
| `target` | `none`, `url_host`, `package`, `alarm`, `screen_label`, `path`, `clipboard`, `custom`. |
| `capabilities` | ≤8 lower-case ids. v1 treats them as declarations only: unknown ids are syntactically accepted and grant nothing. |
| `deprecated` | Optional, default `false`; the tool stays callable until removed in v2. |
| `parameters` | JSON Schema object, ≤32 KiB, nesting ≤16, no external trust. |

Unknown fields are ignored inside v1. All sizes above are enforced before the
tool is registered.

## Trust and signing

A plugin is an Android APK, not a bare ZIP of code:

1. The manifest is packaged as `assets/agentdroid-plugin.json` inside the APK.
2. Android verifies the APK signature on install and on every update
   (APK Signature Scheme v2+). Modifying the manifest invalidates that
   signature, so the descriptor is covered without a second signature format.
3. On enable, the host pins the SHA-256 signer set of the installed APK in
   `PluginGrants`. Every later load requires every current signer to match that
   pinned set; an APK re-signed with a different key is rejected until the user
   reviews the new fingerprint and enables it again. `PluginTrustStore` is the
   fail-closed allowlist primitive: an empty store trusts nothing. Debuggable
   APKs are always rejected.
4. The plugin id must match the APK package name, the manifest version must
   equal the package `versionName`, and `min_agent_version` must be satisfied;
   the loader cross-checks all three before returning a descriptor.

No Ed25519 envelope is added in v1: two roots of trust would only make rotation
and revocation harder. Certificate pinning and the allowlist are the revocation
mechanism.

## Validation, discovery and grants (implemented)

`PluginLoader` is side-effect free. `inspect(packageName)` reads installed
metadata and the manifest without requiring trust, so Settings can show a
candidate before the user enables it. `load(packageName)` additionally requires
the current signer set to match the pinned set and is the only path that returns
a `LoadedPlugin` for execution.

```kotlin
val loader = PluginLoader(
    source = InstalledPluginPackageSource(context),
    trustStore = PluginTrustStore.of(pinnedSignerDigests),
    currentAgentVersion = BuildConfig.VERSION_NAME,
)
when (val result = loader.load("com.example.weather")) {
    is PluginLoadResult.Loaded -> registerTools(result.plugin)
    is PluginLoadResult.Rejected -> log(result.reason)
}
```

`PluginRuntime` performs discovery with
`PackageManager.queryIntentServices(Intent(ACTION_BIND))`, filters this app,
validates each package with `inspect`, and stores user grants through
`PluginGrants` (SharedPreferences, package → pinned signer set). A grant is
removed immediately when the user disables the plugin; `tools()` revalidates
every enabled package on each registry build, and each call rechecks the grant,
installed signer and manifest again. Name collisions never replace a core tool:
first registration wins and the collision is logged.

The manifest is read with a 256 KiB cap, strict UTF-8 and a zip-entry check, so
a malformed APK cannot exhaust the parser. An unknown package, missing asset,
signature mismatch, debuggable build, version drift or newer `min_agent_version`
all fail closed. Package visibility is declared with the
`app.agentdroid.plugin.BIND_TOOL_SERVICE` action in the host's `<queries>`.

## Permissions and targets

The host, not the plugin, decides:

- The **risk class** in the manifest is validated but cannot lower the host
  policy. `sensitive` tools always open a confirmation dialog.
- The **target kind** selects a host-side extractor. The host derives the grant
  target from the raw arguments (URL host, package, normalized path, screen
  label, or a fixed bucket); it never trusts a target string supplied by plugin
  code.
- Grant keys remain `(tool name, target)`; a plugin cannot reuse a core tool
  grant because names are unique and prefixed.
- Capability ids are declarations only. The host maps known ids to its own
  switches; an unknown id fails closed instead of silently granting access.

### Fixed argument keys

The host reads the target from one fixed key per kind; a plugin cannot point the
host at a different field (`PluginTargetExtractor`):

| `target` | Host argument | Grant target |
|----------|---------------|--------------|
| `none` | — | tool-level grant |
| `url_host` | `url` | normalized URL host |
| `package` | `package` | validated package name |
| `path` | `path` | whitespace-normalized relative path |
| `screen_label` | `text` | normalized accessibility label |
| `alarm` | — | `alarm` |
| `clipboard` | — | `clipboard` |
| `custom` | — | tool-level grant; reserved, not scoped by host |

## Execution boundary (implemented)

- The plugin declares a service with action
  `app.agentdroid.plugin.BIND_TOOL_SERVICE`; the host adds that action to its
  package-visibility `<queries>` so installed plugins are visible on Android 11+.
- The service implements the v1 AIDL contract from `:plugin:api`:

```aidl
interface IPluginToolService {
    String execute(String callId, String toolName, String argumentsJson);
}
```

- The host binds one short-lived service per call with `BIND_AUTO_CREATE`, sends
  the call, then unbinds. It never shares one binder across concurrent turns.
- Before binding, the current grant, signer and manifest are revalidated. A
  stale tool is refused after disable, uninstall or a signer change; a tool
  whose spec changed is refused until the registry is reloaded, so an update
  cannot bypass the risk decision made for the old spec.
- The return value is a strict JSON envelope:

```json
{"result": "<string>", "is_error": false}
```

  `result` must be a string (usually JSON that the model can read) and
  `is_error` must be a boolean. Missing fields, wrong types, malformed JSON and
  results over 64 KiB are rejected. Arguments over 256 KiB are rejected before
  binding. Raw plugin output is never copied into an error message.
- Tool code receives only `(callId, toolName, argumentsJson)`. It never receives
  the API key, chat history, permission state, file descriptors or a host file
  handle. v1 has no mediated file access: a plugin uses its own Android
  permissions and process sandbox.
- The host applies a 30 s timeout around bind + call. A Binder syscall cannot be
  forcibly cancelled by the host, so the timeout returns a normal tool error and
  interrupts the worker thread, but the plugin process may finish the call on
  its own. Plugins must keep calls short and side-effect-safe on retry.
- All tool results pass through the same risk policy and confirmation dialog as
  core tools. A trusted plugin is treated as having the platform grant, but a
  `sensitive` tool still requires user approval; persistent target grants use
  `PluginTargetExtractor`, not plugin-supplied target strings.

## Settings UI (implemented)

Settings → Plugins lists installed packages that declare the bind action and
shows the plugin name, version, tool count and a shortened signer fingerprint.
Enabling opens a confirmation with the full SHA-256 fingerprint. A changed
signer produces a blocking warning and a “Review” action; the stale grant can
still be disabled. The plugin tool registry reloads immediately after enable or
disable, so a newly enabled tool appears in the trust list and in the next
agent turn without restarting the app.

There is no in-app plugin store or APK installer in v1. The user installs a
signed plugin APK through Android, then enables it in Settings.

| Disabled | Signer confirmation | Enabled | Tool in Trust |
|----------|---------------------|---------|---------------|
| ![plugins](screenshots/80_plugins.png) | ![confirm](screenshots/81_plugin_confirm.png) | ![enabled](screenshots/82_plugin_enabled.png) | ![tool](screenshots/83_plugin_tool_trust.png) |

Release-build end-to-end check: a local OpenAI-compatible fixture asks for
`echo_say`, the user approves it, and the plugin's `PLUGIN_RELEASE_OK` result is
returned to the model.

![release plugin E2E](screenshots/84_plugin_release_e2e.png)

## Sample plugin

`samples/plugin-echo` is a complete v1 plugin with one read-only tool,
`echo_say` (argument `text`). It builds as a non-debuggable APK even in the
debug variant, which is required because the host rejects debuggable packages.
The app's connected-test task depends on
`:samples:plugin-echo:installDebug`, so device runs and CI install it
automatically. To try it manually:

```bash
./gradlew :samples:plugin-echo:assembleDebug
adb install -r samples/plugin-echo/build/outputs/apk/debug/plugin-echo-debug.apk
```

Package: `app.agentdroid.sample.echo`. Manifest:
`samples/plugin-echo/src/main/assets/agentdroid-plugin.json`. Service:
`EchoToolService` returns `{"echo": text, "length": n, "call_id": ...}` in the
result string. The instrumented test
`PluginExecutionInstrumentedTest` binds this package, runs `echo_say`, then
exercises `PluginRuntime` enable → tool construction → disable. The connected
test task installs the sample APK first; the test skips only when the sample is
absent.

## Compatibility checklist for a new tool

1. Pick an immutable `name` with the plugin prefix.
2. Write a minimal object schema; list required fields.
3. Declare the smallest correct `risk` and `target`.
4. Keep the description factual; the model uses it to choose the tool.
5. Add a manifest test and a negative test for bad arguments.
6. Capabilities are declarations in v1; do not rely on one for enforcement.
7. Export the service with the bind action and implement the AIDL contract;
   return the strict envelope and keep results under 64 KiB.

## Changelog

| API | Date | Change |
|-----|------|--------|
| 1 | 2026-11-29 | Initial frozen surface: `ToolSpec`, manifest v1, APK-signature trust. |
| 1 | 2026-11-29 | Host execution: AIDL transport, per-call bind and revalidation, 30 s timeout, strict envelope, Settings grants, sample plugin. |
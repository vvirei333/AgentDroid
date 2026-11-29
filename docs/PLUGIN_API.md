# Plugin API v1 (frozen draft)

Status: **API v1 frozen; validation loader shipped, execution not shipped.**
The descriptor, manifest schema, codec, host-side target extraction and
installed-APK validation loader are implemented and tested (`ToolSpec`,
`PluginManifestCodec`, `PluginTargetExtractor`, `PluginLoader`). Binding a
plugin service, tool execution and settings UI are still M14.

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
| `capabilities` | ≤8 lower-case ids; unknown ids are rejected by the loader. |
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
3. The host pins/allowlists the plugin signing certificate (SHA-256) in a
   `PluginTrustStore`. An empty store trusts nothing and every signer of a
   multi-signed APK must match. Debuggable APKs are rejected.
4. The plugin id must match the APK package name, the manifest version must
   equal the package `versionName`, and `min_agent_version` must be satisfied;
   the loader cross-checks all three before returning a descriptor.

No Ed25519 envelope is added in v1: two roots of trust would only make rotation
and revocation harder. Certificate pinning and the allowlist are the revocation
mechanism.

## Loader (implemented)

`PluginLoader` is side-effect free: it resolves installed metadata, checks the
signer allowlist, reads `assets/agentdroid-plugin.json`, parses/validates the
manifest, and returns either `LoadedPlugin` or a `Rejected` reason. It does not
bind services, register tools or prompt the user.

```kotlin
val loader = PluginLoader(
    source = InstalledPluginPackageSource(context),
    trustStore = PluginTrustStore.of(listOf(RELEASE_CERT_SHA256)),
    currentAgentVersion = BuildConfig.VERSION_NAME,
)
when (val result = loader.load("com.example.weather")) {
    is PluginLoadResult.Loaded -> showPlugin(result.plugin)
    is PluginLoadResult.Rejected -> log(result.reason)
}
```

There is no automatic discovery in v1: the caller supplies a package name. The
manifest is read with a 256 KiB cap, strict UTF-8 and a zip-entry check, so a
malformed APK cannot exhaust the parser. An unknown package, missing asset,
signature mismatch, debuggable build, version drift or newer `min_agent_version`
all fail closed.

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

## Execution boundary (M14, not shipped)

- The plugin declares a service with action
  `app.agentdroid.plugin.BIND_TOOL_SERVICE`; the host adds that action to its
  package-visibility `<queries>` so installed plugins are visible on Android 11+.
- The host sends `(callId, toolName, argumentsJson)` over a bound service to
  the plugin process; the plugin returns `(json, isError)` only.
- Tool code never receives the API key, chat history, permission state, or file
  descriptors. File access is mediated by a host-issued, revocable handle.
- Timeouts and cancellation are host-side; a plugin that misses the deadline is
  reported to the model as a normal tool error.
- The host enforces output size and JSON validity before the result enters the
  conversation.

## Compatibility checklist for a new tool

1. Pick an immutable `name` with the plugin prefix.
2. Write a minimal object schema; list required fields.
3. Declare the smallest correct `risk` and `target`.
4. Keep the description factual; the model uses it to choose the tool.
5. Add a manifest test and a negative test for bad arguments.
6. Do not add a capability unless the host names it in this document.

## Changelog

| API | Date | Change |
|-----|------|--------|
| 1 | 2026-11-29 | Initial frozen surface: `ToolSpec`, manifest v1, APK-signature trust. |

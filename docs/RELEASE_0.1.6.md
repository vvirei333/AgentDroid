# AgentDroid 0.1.6 — release notes

**Date:** 2026-11-29 · **versionCode:** 7 · **versionName:** 0.1.6
**APK:** `AgentDroid-0.1.6.apk` · **Size:** 8,174,585 bytes (8.17 MB)
**SHA-256:** `31E0F40CF2C1372D2008244314AAFFBC31385AF8613966A68592A534D4A2EDC7`

Signature: debug keystore (same as 0.1.0–0.1.5) — fine for manual installs, not
for a store listing. See `docs/TECH_DEBT.md` #28.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.6.apk
```

The agent can now tidy up files, not only create them — still strictly inside
the folders you granted through Android's directory picker. Upgrades keep
sessions, the API key, grants and granted folders.

## What is new

### File management: delete, rename, create folder

- **`fs_delete`** removes one file by its relative path. It is a Sensitive
  action: the dialog names the exact file, warns that there is no undo, and
  **"Always" binds to that one path** (`probe/done.txt`), revocable on its own
  in Trust.
- **`fs_rename`** renames a file in place; the dialog shows both names
  ("a.txt → renamed.txt"), and it refuses to overwrite an existing document.
- **`fs_mkdir`** creates a folder inside the granted tree.

### Subfolders, not just the granted root

Every file tool now takes a **relative path**: `probe/notes.txt`, `notes/todo.txt`.
`fs_list` accepts an optional `path` and lists that subfolder. The older `name`
argument still works, so existing behaviour and prompts are unaffected.

Paths are validated before storage is touched: absolute paths, `..`, empty
segments, backslashes, more than 8 nested levels and names over 120 characters
are all rejected. There is still no path-based access outside the SAF tree.

## Verified on device

Redmi 10C, Android 16 / SDK 36, release APK from this build:

- granted `Download/AgentDroid` via the system picker, then `fs_mkdir probe`
  really created that folder;
- `fs_create` with `path=probe/notes.txt` and content `hi` produced a file that
  `adb shell cat` reads back as `hi`;
- `fs_rename probe/notes.txt → done.txt` and `fs_delete probe/done.txt` ran
  after their dialogs, and `ls` showed an empty `probe` afterwards;
- the delete dialog shows the exact path plus an "Always" that is scoped to it.

Screenshots: `64_delete_file_permission.png`, `65_chat_file_actions.png`.

## Tests

- Kotlin: **117/117** (`./gradlew testDebugUnitTest`) — 6 new fs tests:
  traversal rejection, absolute paths, the `to` name check, backwards
  compatibility with `name`, and the no-tree errors for the new tools.
- Rust: 23/23 (`cargo test --workspace`) — unchanged.

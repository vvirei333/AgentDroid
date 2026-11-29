# AgentDroid 0.1.7 — release notes

**Date:** 2026-11-29 · **versionCode:** 8 · **versionName:** 0.1.7
**APK:** `AgentDroid-0.1.7.apk` · **Size:** 8,174,585 bytes (8.17 MB)
**SHA-256:** `B7654272DB30A512F5521C63F854A57A07DF436B52990CFF476CE8EB7FA61C4E`

Signature: debug keystore (same as 0.1.0–0.1.6) — fine for manual installs,
not for a store listing. See `docs/TECH_DEBT.md` #28.

Requirements: Android 8.0+ (`minSdk 26`), arm64 devices / x86_64 emulators only.

## Install

```bash
adb install -r AgentDroid-0.1.7.apk
```

Upgrades keep sessions, the API key, permission grants and granted folders.

## What is new

### Copy, move and see the whole folder

- **`fs_copy`** copies one file to another relative path inside a folder you
  granted. The dialog names both ends ("copy probe/hello.txt to
  probe/hello2.txt").
- **`fs_move`** copies and then deletes the original. It is Sensitive, so
  there is no "Always" button: every move asks. If the delete fails, the tool
  says the copy stayed behind instead of pretending success.
- **`fs_tree`** lists a folder tree (1–4 levels, 300 entries max, with a
  `truncated` flag) as flat paths like `probe/hello.txt`, ready to pass into
  `fs_read` or `fs_copy`.

### Clipboard

- **`clipboard_write`** puts short text (≤4000 chars) on the system clipboard;
  the confirmation dialog shows the exact text.
- **`clipboard_read`** reads it back. Sensitive, no "Always", and the dialog
  warns that a password may be there. Android only allows reads while
  AgentDroid is in the foreground; otherwise you get a clear error.

### Fixed: copy on the Download folder

The first implementation used `DocumentsContract.copyDocument()`, and the
platform provider rejects it with "copying is not supported". Copying now
streams through the ContentResolver with a 32 MB cap and removes a partial
destination on error. Verified on device, not just in unit tests.

## Verified on device

Redmi 10C, Android 16 / SDK 36, release APK from this build:

- `fs_create probe/hello.txt` with `copy-test`;
- `fs_copy probe/hello.txt → probe/hello2.txt`; `adb shell cat` returned
  `copy-test` (9 bytes);
- `fs_move probe/hello2.txt → probe/moved.txt`; the source disappeared, the
  destination held the same 9 bytes;
- `fs_tree path=probe` listed `hello.txt` and `moved.txt`, 9 bytes each;
- `clipboard_write` "Hello42" then `clipboard_read` returned "Hello42".

Screenshots: `66_fs_copy_permission.png`, `67_fs_move_permission.png`,
`68_fs_tree_result.png`, `69_clipboard_write_permission.png`,
`70_clipboard_read_permission.png`, `71_clipboard_roundtrip.png`.

## Tests

- Kotlin: **120/120** (`./gradlew testDebugUnitTest`) — new negative tests for
  copy/move/tree without a granted tree, `..` and absolute destinations, and
  the required `to` argument.
- Rust: 23/23 (`cargo test --workspace`) — unchanged.

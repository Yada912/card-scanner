# Contributing to YanNFC Multi Tool

Thank you for your interest in contributing to **YanNFC Multi Tool**!

## License & Noncommercial Terms

This repository is licensed under the **PolyForm Noncommercial License 1.0.0** (`PolyForm-Noncommercial-1.0.0`). See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE) for the complete terms.

By submitting a pull request, issue patch, or other contribution to this repository, you agree that your contribution is offered to the project and may be distributed under the PolyForm Noncommercial License 1.0.0 (and any future noncommercial license chosen by the project maintainer).

## Architecture Overview

The repository is intentionally split into clean, lightweight modules so the NFC system layer remains completely independent of any future UI/UX framework:

- `:core-model` — Pure Kotlin/JVM domain models, NDEF/ISO 7816/hex/CRC codecs, HCE APDU state machine (`VirtualCardEngine`), portable export/import codecs (`CardExportCodec`), AID/chip registries, validation, and diffing. Zero Android dependencies.
- `:core-nfc` — Android library implementing the 7 public system endpoints (`hardware`, `scan`, `write`, `emulation`, `vault`, `transfer`, `diagnostics`), SQLite vault (`SqliteCardStorage`), Android NFC Reader/Writer engines, `NfcActivityBridge`, and `CardScannerHceService`.
- `:app` — Pure Black OLED Jetpack Compose UI, `ui_config.json` customization engine, `CardScannerApplication`, `MainActivity` NFC/SAF hooks, `CardScannerHceService`, and `FileProvider`.

## Coding & Testing Guidelines

1. Keep `:core-model` strictly free of `android.*` imports so codecs, export formats, and virtual card logic run directly on any JVM host.
2. Preserve UI-agnostic endpoint contracts in `:core-nfc` (`SystemResult<T>`, `StateFlow`, `SharedFlow`)—never couple system engines to `View`, `Fragment`, or Compose dependencies.
3. Follow official Kotlin style (`.editorconfig`), document all public endpoints and wire formats with KDoc, and avoid unnecessary dependencies to keep the APK lightweight.
4. Run the full verification suite before opening a PR:
   ```bash
   ./gradlew :core-model:test :core-nfc:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
   ```

## Ethical & Responsible NFC Development

Only test against NFC cards, tags, and readers that you own or are explicitly authorized to test. Do not submit proprietary cryptographic bypasses, payment fraud tools, or undocumented private keys.

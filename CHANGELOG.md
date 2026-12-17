# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-12-17

### Added
- Multi-module lightweight Android project (`:core-model`, `:core-nfc`, `:app`) targeting API 26–35 (Android 8.0–15) with zero UI/UX bloat.
- Full NFC technology reader and writer engines supporting NDEF, IsoDep (ISO 14443-4 APDUs & AID probing), NfcA, NfcB, NfcF, NfcV, MifareClassic, MifareUltralight/NTAG21x, NdefFormatable, and NfcBarcode.
- Host Card Emulation (`CardScannerHceService` + `VirtualCardEngine`) supporting NFC Forum Type 4 NDEF emulation (read & optional remote write), custom APDU replay rules (`EXACT`, `PREFIX`, `MASK_HEX`), virtual HCE files, and CardScanner Peer-Transfer (`F04341524453434E`).
- SQLite card vault (`SqliteCardStorage`) with cards, revision history, collections, quick slots, custom MIFARE key dictionary, APDU logs, and scan history.
- Portable export/import (`CardExportCodec`) supporting `.nfccard.json` (with SHA-256 verification and optional AES-256-GCM passphrase encryption), `.nfcbundle.json`, Flipper Zero `.nfc`, MIFARE `.mfd`, raw `.ndef`, and `cardscanner://` compact URIs.
- Device hardware inspector and OEM compatibility guidance (including Infinix Hot 11S NFC / XOS / MediaTek Helio G88 reader presence delay and background HCE tuning).
- Release catalogue under `releases/v0.1.0/` (`.apk`, `.aab`, R8 `mapping.txt`, `SHA256SUMS.txt`, `releases.json`) with automated packaging script (`scripts/package-release.sh`) and GitHub Release workflow (`.github/workflows/release.yml`).
- Google Play Store readiness: `.aab` ABI/density/language split configuration, opt-in release signing via `keystore.properties` or environment variables, cloud-backup/extraction exclusions (`allowBackup="false"`), `AppReleaseInfo` metadata, `PRIVACY_POLICY.md`, `docs/PLAY_STORE_GUIDE.md`, and `fastlane/metadata/android/` listings (`en-US` & `id`).
- PolyForm Noncommercial License 1.0.0 (`LICENSE`), `NOTICE`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, GitHub templates, CI workflow, and endpoint/format documentation.

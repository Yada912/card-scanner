# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.3.0] - 2026-12-25

### Added
- **Read-Only E-Money Hub (`emoney` tab, `system.eMoney`):**
  - Strictly read-only balance & metadata decoders for **Mandiri e-Money**, **BNI TapCash (CEPAS + logs)**, **BCA Flazz (Gen 1/2)**, **BRI BRIZZI**, **Bank DKI JakCard**, **KMT Commuter Line**, **Japan FeliCa Transit IC** (Suica/PASMO/ICOCA/Kitaca/TOICA/SUGOCA with terminal hints), **Singapore EZ-Link (CEPAS 2.0)**, **Hong Kong Octopus (FeliCa 0x0117)**, and **EMV Bank Card public metadata** (PPSE/AID/label — explicitly noting balances live server-side).
  - Multi-card portfolio summary by currency with 30-day top-up vs. spend rollups, low-balance alert threshold, receipt export, interactive balance sparkline, per-snapshot category & memo notes (SQLite v3 migration), and **CSV / Markdown** logbook exports.
  - Smart refill app launcher with **Copy # & Open**, per-card **Pin Preferred App**, custom app mapping in `ui_config.json`, and **Unknown Card Read-Only Probe Report JSON** copy/viewer.
- **Card Signature Recognition & Smart Extensions (`CardSignatureMatcher`, `CardCustomExtensions`):**
  - Weighted matching with custom-label preservation, tap-to-expand score breakdown, inline **What Changed?** diff pill on repeat scans, **Save as Separate Copy** for cloned fobs sharing UIDs, and per-card match strategy pinning (`AUTO`, `UID_AND_TECH`, `EMONEY_CARD_NO`, `NDEF_HASH`, `AID_SET`).
  - Optional **Physical Asset / Key Inventory** tracking + **Asset Roll-Call** pack-check screen, and local offline **Tap-Trigger Actions** (`LAUNCH_APP`, `COPY_TEXT`, `ACTIVATE_HCE_SLOT`, `SHOW_NOTE`).
- **Offline Protocol Analyzer Lab, QR Sharing & Vault Health (`NfcProtocolAnalyzer`, `QrCodeEncoder`):**
  - New **Protocol Lab** screen (`BER-TLV Tree`, `NDEF Byte-Map`, `MIFARE Access Bits & Value Block` + brick warning, `ISO 7816 / DESFire SW1SW2` decoder, and chip fingerprinting).
  - Pure-Kotlin zero-dependency **Offline QR Code generator** for `cardscanner://` compact URIs (Versions 1–12, ECC-L).
  - Dual-column **Hex + ASCII** viewer with inline MIFARE Access Bits/Value Block decoders and brick warnings in Card Detail, `.dic` keylist import/export, smart Vault filters (`E-Money`, `Labeled`, `Assets`), and **Vault Health & Security Self-Audit**.
- **Scan, Write & Emulation Power Upgrades:**
  - Tactile **Feedback Engine** (haptics + optional short tones, configurable in `ui_config.json`), antenna delay slider, continuous dedup cooldown, APDU presets + SW1SW2 decoding + **Inspect TLV** in Raw Tag Session.
  - Saved **NDEF Payload Templates**, **Batch Multi-Tag Writer** (`{{index}}`), byte-budget progress bar + chained **Dry-Run → Arm Write**, **MIFARE Classic sector coverage matrix**, and **NTAG21x safe password/counter command builder**.
  - HCE **Starter Templates**, **Capture-to-Replay Rule Builder** from live APDU logs, and live `hceSelectionModeOther` routing readout.
- **System Surfaces & UI Config Presets:**
  - 6 curated 1-tap presets (`OLED Signal Green`, `Tactical Amber`, `Terminal Cyan`, `Stealth Monochrome`, `Commuter / E-Money`, `High-Legibility`), live mini-preview, `startTab`, 6-tab compact nav auto-hide labels, and Diagnostics component/severity filters + **Redact UIDs & Card #s**.
  - **Quick Settings Tile** (`YanNfcQuickTileService`), **Pure Black OLED Home Screen Widget** (`EMoneyWidgetProvider`), and 4 static **Launcher App Shortcuts**.

### Fixed
- Kept `Fare` transaction label backward-compatible for Japan FeliCa blocks with generic terminal byte `0x00` while adding rail/bus/POS hints when present.

## [0.2.0] - 2026-12-17

### Added
- **Pure Black OLED Jetpack Compose UI (`:app`):** Minimalist `#000000` OLED interface with `#0E0E0E` flat surfaces, `1dp` `#262626` hairline outlines, customizable `#00E676` accent, zero shadows/blurs/gradients, and programmatic SF Symbols-inspired geometric outline icons (`SfIconRegistry`).
- **5 Core Tabs & Full Sub-Screens:**
  - **Scan & Hardware:** `appInfo` + live `adapterState`, hardware capabilities grid & Android settings intents, concentric hairline radar hero, `lastScannedCard` preview, collapsible/full-screen Raw Tag Session terminal, and scan history.
  - **Write & Payload Builder:** Segmented `Write Payload`, `Clone Tag`, `Erase Tag`, and high-friction `Read-Only` lock modes, all 10 `NdefPayloadBuilder` factories, raw APDU sequences, and live `dryRunCheck` reports.
  - **Emulation / HCE:** 4-slot quick grid (tap to activate, long-press to assign), live scrolling APDU terminal, `assessEmulationSupport` badges, virtual card creation/cloning, profile editor, and Peer-Transfer broadcast.
  - **Vault & Data:** Search/filter chips, collections strip, configurable preview grid + dedicated **Full Vault Page** (`VaultStats`, sort/layout switcher), metadata/NDEF/hex dump editors (with safety toggles), revisions/diff viewer, MIFARE Key Dictionary, and Transfer Hub.
  - **System, Diagnostics & Total UI Config Engine:** Live diagnostics feed, manual log entry, JSON diagnostic report export, and full native + raw `ui_config.json` customization engine with schema validation and SF icon picker.
- **Brand Logo & Adaptive Icons:** Added `docs/assets/logo-yannfc-multi-tool.svg`, `ic_brand_logo.xml`, `#000000` adaptive launcher icons, and `ic_launcher_monochrome.xml` for Android 13+ themed icons.
- **Release `v0.2.0` (`versionCode: 2`):** Packaged under `releases/v0.2.0/` with `.apk`, `.aab`, `mapping.txt`, and `SHA256SUMS.txt`.

### Changed
- Rebranded project, app strings, documentation, Fastlane listings, and release packaging scripts to **YanNFC Multi Tool** (`rootProject.name = "yannfc-multi-tool"`), preserving `io.github.yada912.cardscanner`, `cardscanner://`, and export envelope compatibility.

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

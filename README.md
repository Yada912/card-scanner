# YanNFC Multi Tool

<p align="left">
  <img src="docs/assets/logo-yannfc-multi-tool.svg" alt="YanNFC Multi Tool Logo" width="72" height="72" />
</p>

Lightweight, modular Android NFC multi-tool for reading, writing, organizing, cloning, exporting, and Host Card Emulation (HCE) of NFC cards and devices — with customization engine.

> **License Notice (Noncommercial Open Source):**
> This project is licensed under the **PolyForm Noncommercial License 1.0.0** (`PolyForm-Noncommercial-1.0.0`).
> You may inspect, use, study, modify, and distribute this software for **noncommercial purposes** (personal projects, hobby experimentation, research, education, noncommercial organizations). Commercial use requires separate written permission. See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).

---

## Architecture

The codebase separates pure protocol/domain logic from Android NFC APIs and the Compose UI app:

```
yannfc-multi-tool
├── :core-model   Pure Kotlin/JVM (zero Android imports)
│                 • NfcCard, NDEF records, tech dumps (NfcA/B/F/V, IsoDep, MIFARE Classic/Ultralight)
│                 • HexCodec, CrcUtils (CRC_A, SHA-256), MifareAccessBits validator
│                 • NdefCodec & typed NdefPayloadBuilder / NdefPayloadParser
│                 • Iso7816 (ApduCommand, ApduResponse, BerTlvParser), AidRegistry, ChipIdentifier
│                 • VirtualCardEngine (Type 4 NDEF, APDU Replay, Peer-Transfer)
│                 • CardExportCodec (.nfccard.json, .nfcbundle.json, .nfc, .mfd, .ndef, cardscanner://)
│                 • CardValidator, CardDiffEngine, EmulationAssessor
│
│   ├── :core-nfc     Android Library (minSdk 26 / Android 8.0 → targetSdk 35 / Android 15)
│   │                 • 8 Public System Endpoints: hardware, scan, eMoney, write, emulation, vault, transfer, diagnostics
│   │                 • SqliteCardStorage v3 (WAL, e-money snapshots + notes/categories, revisions, collections, slots, keys, logs)
│   │                 • TagReaderEngine, EMoneyReaderEngine, TagWriterEngine, NfcHardwareInspector, NfcActivityBridge
│   │                 • CardScannerHceService (HostApduService) + HceRegistrationManager
│   │
└── :app              Pure Black OLED Jetpack Compose UI & Total UI Config Engine
                      • 6 core tabs: Scan, E-Money, Write, Emulate, Vault, and System
                      • Sub-screens: Protocol Analyzer Lab, Asset Roll-Call, Raw APDU Session, Full Vault, Transfer Hub, MIFARE Keys, JSON Config Editor
                      • Android System Surfaces: Quick Settings Tile, OLED Home Screen Widget, Launcher App Shortcuts
                      • Live ui_config.json customization engine, 6 curated presets, haptic feedback engine & SF-style iconKey registry
```

## Hardware & Android HCE Compatibility

Built and tuned for broad Android 8.0+ (`minSdk = 26`) NFC compatibility, with dedicated OEM detection and tuning for the **Infinix Hot 11S NFC (`X6812B`, Android 11 / XOS 7.6 / MediaTek Helio G88)**:

| Capability | Stock Android Support | Behavior in `YanNFC Multi Tool` |
|---|---|---|
| NDEF Read / Write (Tags Type 1–5) | All NFC Android devices | Full decode/encode + pre-write capacity dry-run & verification |
| ISO-DEP (ISO 14443-4) APDUs | All NFC Android devices | AID probing, BER-TLV parsing, custom APDU scripts, raw interactive session |
| Type 4 NDEF Host Card Emulation | Devices with `FEATURE_NFC_HOST_CARD_EMULATION` | Full NFC Forum Type 4 v2.0 HCE (read & optional remote write) |
| Custom APDU Replay HCE | Devices with `FEATURE_NFC_HOST_CARD_EMULATION` | Exact, Prefix, and `??` Mask wildcard APDU rules + virtual ISO files |
| Phone-to-Phone Card Transfer | Any two NFC Android devices | Built-in `F04341524453434E` Peer-Transfer HCE protocol + `cardscanner://` URIs |
| MIFARE Ultralight / NTAG21x | All NFC Android devices | Page-by-page dump, `GET_VERSION` chip ID, password auth, safe page write |
| MIFARE Classic 1K / 2K / 4K | Depends on device NFC controller | Uses custom + factory key dictionary; degrades gracefully if hardware unsupported |
| Static UID / Crypto-1 HCE Spoofing | **Not supported** by stock unrooted Android HCE | Honestly flagged by `emulation.assessEmulationSupport(cardId)` with physical-write or NDEF-virtual alternatives |

## Documentation & Releases

- [`releases/`](releases/README.md) — Versioned APK/AAB release catalogue, `releases.json`, and SHA-256 checksums (`v0.3.0` E-Money Hub + Protocol Lab, `v0.2.0` OLED UI, `v0.1.0` headless foundation).
- [`docs/SYSTEM_ENDPOINTS.md`](docs/SYSTEM_ENDPOINTS.md) — Complete reference for integrating any UI/UX (Compose, Views, or external launcher) with the 7 endpoints.
- [`docs/EXPORT_FORMAT.md`](docs/EXPORT_FORMAT.md) — Wire & file specifications for `.nfccard.json`, `.nfcbundle.json`, AES-256-GCM encryption, Flipper `.nfc`, `.mfd`, `.ndef`, `cardscanner://` URIs, and Peer-Transfer APDUs.
- [`docs/PLAY_STORE_GUIDE.md`](docs/PLAY_STORE_GUIDE.md) — Step-by-step Play Console Data Safety, NFC policy review, upload keystore signing, and `.aab` publishing guide.
- [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md) — Offline-first privacy policy (zero `INTERNET` permission, zero telemetry).
- [`fastlane/metadata/android/`](fastlane/metadata/android/) — Ready-to-upload Play Store listings (`en-US` and `id`).
- [`SECURITY.md`](SECURITY.md) — Responsible NFC usage & security disclosure policy.
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Contribution guidelines.

## Build & Verification

```bash
# Run pure-Kotlin unit tests
./gradlew :core-model:test

# Run Android Robolectric & SQLite/HCE integration tests
./gradlew :core-nfc:testDebugUnitTest

# Run Android app UI config & unit tests
./gradlew :app:testDebugUnitTest

# Build lightweight debug/release APKs, Play Store AAB & run Android Lint
./gradlew :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:lintDebug

# Package versioned APK/AAB/mapping.txt + SHA-256 sums into releases/v<version>/
./scripts/package-release.sh
```

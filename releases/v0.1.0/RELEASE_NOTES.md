# card-scanner v0.1.0 (`versionCode: 1`)

**Release Date:** 2026-12-17  
**Build Type:** Headless System & Endpoints Foundation (No UI/UX yet)  
**Target SDK:** Android 15 (API 35) | **Minimum SDK:** Android 8.0 (API 26)  
**License:** PolyForm Noncommercial License 1.0.0 (`PolyForm-Noncommercial-1.0.0`)

## Highlights

- **Headless NFC System Architecture (`:core-model`, `:core-nfc`, `:app`):** Cleanly separated UI-agnostic system layer exposing 7 reactive endpoints (`hardware`, `scan`, `write`, `emulation`, `vault`, `transfer`, `diagnostics`) via `CardScannerSystem`.
- **Multi-Technology NFC Reader & Writer:** NDEF, ISO-DEP (AID probing, BER-TLV, APDU transcripts, custom raw sessions), NfcA, NfcB, NfcF, NfcV, MIFARE Ultralight / NTAG21x, MIFARE Classic (with key dictionary & access-bit complement safety verification), NdefFormatable, and NfcBarcode.
- **Host Card Emulation (`CardScannerHceService`):** NFC Forum Type 4 NDEF virtual cards (read & optional remote write), custom APDU rule replay (`EXACT`, `PREFIX`, `MASK_HEX`), virtual HCE files, 10 quick-switch slots, and phone-to-phone Peer-Transfer (`F04341524453434E`).
- **Portable Exports & Encrypted Backups:** `.nfccard.json` and `.nfcbundle.json` (with SHA-256 integrity checks & optional AES-256-GCM passphrase encryption), Flipper Zero `.nfc`, MIFARE `.mfd`, raw `.ndef`, and `cardscanner://` compact URIs.
- **Device & Infinix Hot 11S NFC Compatibility:** Broad Android 8.0–15 API support plus Transsion/XOS battery guidance and 350 ms MediaTek ReaderMode presence-check tuning.
- **Google Play Store Readiness:** Configured `.aab` split packaging, R8 full-mode shrinking + `mapping.txt` retention, backup/data-extraction privacy hardening, `PRIVACY_POLICY.md`, and `fastlane/metadata/android/` store listings.

## Artifacts in This Directory

- `card-scanner-v0.1.0-debug.apk` — Debug-signed APK (`io.github.yada912.cardscanner.debug`) for immediate local ADB / device sideloading.
- `card-scanner-v0.1.0-release-unsigned.apk` — R8-minified, resource-shrunk release APK (`io.github.yada912.cardscanner`); sign with `apksigner` or configure `keystore.properties` before installing.
- `card-scanner-v0.1.0-release-unsigned.aab` — R8-minified Play Store Android App Bundle; configure `keystore.properties` (or CI upload keystore secrets) to produce a signed `.aab` for Google Play Console upload.
- `mapping.txt` — R8 deobfuscation mapping file for Google Play Console crash symbolication.
- `SHA256SUMS.txt` — SHA-256 checksums for verifying all artifacts.

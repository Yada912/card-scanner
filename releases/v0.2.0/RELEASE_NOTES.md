# YanNFC Multi Tool v0.2.0 (`versionCode: 2`)

**Release Date:** 2026-12-17  
**Build Type:** Pure Black OLED Jetpack Compose UI + Total UI Config Engine  
**Target SDK:** Android 15 (API 35) | **Minimum SDK:** Android 8.0 (API 26)  
**License:** PolyForm Noncommercial License 1.0.0 (`PolyForm-Noncommercial-1.0.0`)

## Highlights

- **Rebrand to YanNFC Multi Tool:** Updated project/app naming (`YanNFC Multi Tool`), adaptive Pure Black `#000000` launcher icons + Android 13+ monochrome icon layer, and custom vector brand logo (`docs/assets/logo-yannfc-multi-tool.svg`).
- **Pure Black OLED Jetpack Compose UI:** Flat `#000000` background, `#0E0E0E` containers, crisp `1dp` `#262626` hairline borders, customizable `#00E676` accent, zero shadows/blurs/gradients, and programmatic SF Symbols-inspired geometric outline icons bound via `iconKey`.
- **5 Core Tabs & Full Sub-Screens:**
  - **Scan & Hardware:** Live `adapterState`, hardware capabilities grid + quick settings intents, concentric hairline radar hero, `lastScannedCard` preview, collapsible & full-screen Raw Tag Session terminal, and scan history.
  - **Write & Payload Builder:** Segmented `Write Payload`, `Clone Tag`, `Erase Tag`, and high-friction `Read-Only` lock modes, all 10 `NdefPayloadBuilder` factories, raw APDU sequences, and live `dryRunCheck` reports.
  - **Emulation / HCE:** 4-slot quick grid (tap to activate, long-press to assign), live scrolling APDU terminal, `assessEmulationSupport` badges, virtual card creator/cloner, profile editor, and Peer-Transfer broadcast.
  - **Vault & Data:** Search/filter chips, collections strip, configurable preview grid + dedicated **Full Vault Page**, metadata/NDEF/low-level hex dump editors (with safety toggles), revisions/diff viewer, MIFARE Key Dictionary, and Transfer Hub.
  - **System, Diagnostics & UI Engine:** Live diagnostics feed, manual log emitter, JSON diagnostic report export, and full native + raw `ui_config.json` customization engine with schema validation and SF icon picker.

## Artifacts in This Directory

- `yannfc-multi-tool-v0.2.0-debug.apk` — Debug-signed APK (`io.github.yada912.cardscanner.debug`, 10.3 MB) for immediate local ADB / device sideloading.
- `yannfc-multi-tool-v0.2.0-release-unsigned.apk` — R8-minified, resource-shrunk release APK (`io.github.yada912.cardscanner`, 1.46 MB); sign with `apksigner` or configure `keystore.properties` before installing.
- `yannfc-multi-tool-v0.2.0-release-unsigned.aab` — R8-minified Play Store Android App Bundle (3.64 MB); configure `keystore.properties` (or CI upload keystore secrets) to produce a signed `.aab` for Google Play Console upload.
- `mapping.txt` — R8 deobfuscation mapping file for Google Play Console crash symbolication.
- `SHA256SUMS.txt` — SHA-256 checksums for verifying all artifacts.

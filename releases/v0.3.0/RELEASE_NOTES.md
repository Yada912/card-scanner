# YanNFC Multi Tool v0.3.0

**Release Date:** 2026-12-25  
**Version Code:** `3`  
**Channel:** `beta-emoney-lab`  
**License:** `PolyForm-Noncommercial-1.0.0`  
**Min / Target SDK:** Android 8.0 (`API 26`) → Android 15 (`API 35`)

## Highlights

- **Dedicated Read-Only E-Money Hub (`emoney` tab):**
  - Supports **Mandiri e-Money**, **BNI TapCash (CEPAS + logs)**, **BCA Flazz (Gen 1/2)**, **BRI BRIZZI**, **Bank DKI JakCard**, **KMT Commuter Line**, **Japan FeliCa Transit IC** (Suica/PASMO/ICOCA/Kitaca/TOICA/SUGOCA), **Singapore EZ-Link (CEPAS 2.0)**, **Hong Kong Octopus**, and **EMV Bank Card public metadata** (PPSE/AID/label — never claims card balance).
  - Multi-card portfolio summary with 30-day top-up vs. spend rollups, low-balance alerts, receipt export, interactive balance history sparkline, per-snapshot category & memo notes (SQLite v3), and **CSV / Markdown** expense export.
  - Smart refill app launcher with **Copy # & Open**, per-card **Pin Preferred App**, custom package mappings in `ui_config.json`, and **Unknown E-Money Probe Report JSON** export.
- **Card Signature Recognition & Smart Extensions:**
  - Tap-to-expand score breakdown, inline **What Changed?** diff pill, **Save as Separate Copy** for cloned fobs, and match strategy pinning (`AUTO`, `UID_AND_TECH`, `EMONEY_CARD_NO`, `NDEF_HASH`, `AID_SET`).
  - Physical **Asset / Key Inventory** tracking + **Asset Roll-Call** pack-check screen, plus offline **Tap-Trigger Actions** (`LAUNCH_APP`, `COPY_TEXT`, `ACTIVATE_HCE_SLOT`, `SHOW_NOTE`).
- **Offline Protocol Analyzer Lab, QR Sharing & Vault Health:**
  - **Protocol Lab** screen: BER-TLV tree decoder, NDEF byte-level frame inspector, MIFARE Classic Access Bits & Value Block decoder (with brick warnings), ISO 7816 / DESFire `SW1SW2` decoder, and chip fingerprinting.
  - Zero-dependency pure-Kotlin **Offline QR Code generator** for `cardscanner://` compact URIs (Versions 1–12, ECC-L).
  - Hex + ASCII dual-column dump viewer, `.dic` keylist import/export, smart Vault filters, and **Vault Health & Security Self-Audit**.
- **Scan, Write, Emulation & UI Engine Upgrades:**
  - Tactile haptic + optional short audio **Feedback Engine**, antenna presence delay slider, dedup cooldown, APDU presets + `SW1SW2` decoder.
  - Saved NDEF templates, **Batch Multi-Tag Writer** (`{{index}}`), byte-budget capacity bar + chained Dry-Run → Arm Write, MIFARE sector coverage matrix, and NTAG21x safe config helper.
  - HCE starter templates, **Capture-to-Replay Rule Builder** from live APDU logs, and `hceSelectionModeOther` readout.
  - 6 curated 1-tap theme/role presets, live mini-preview, `startTab`, 6-tab compact nav auto-hide labels, Diagnostics filters + **Redact UIDs & Card #s**.
- **Android System Surfaces:**
  - **Quick Settings Tile** (`YanNfcQuickTileService`), **Pure Black OLED Home Screen Widget** (`EMoneyWidgetProvider`), and 4 static **Launcher App Shortcuts**.

## Privacy & Footprint
- **Zero new external Gradle dependencies.**
- **Offline-first:** No `INTERNET` permission, no `QUERY_ALL_PACKAGES`, `allowBackup="false"`. Only normal `VIBRATE` permission added for optional tactile cues plus explicit `<queries>` packages for refill apps.
- **R8 Release APK size:** `1,665,260 bytes` (`1.59 MB`).
- **Verification:** `43/43` unit & Robolectric tests passed (`0` failures), `lintDebug` passed.

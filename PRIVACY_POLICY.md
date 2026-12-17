# Privacy Policy — YanNFC Multi Tool

**Effective Date:** December 17, 2026  
**Project / Developer:** Yada912 (`https://github.com/Yada912/card-scanner`)  
**Application ID:** `io.github.yada912.cardscanner`  
**License:** PolyForm Noncommercial License 1.0.0 (`PolyForm-Noncommercial-1.0.0`)

---

## Summary

**YanNFC Multi Tool** operates **100% offline** on your Android device. It does **not** request the `INTERNET` permission, does **not** include analytics, crash-reporting SDKs, or advertising trackers, and never transmits your NFC card data, UIDs, keys, or notes to any remote server.

---

## 1. Data Stored Locally on Your Device

When you scan, create, clone, or import NFC cards/tags in the app, the following data is stored solely inside your device's private application storage (`card_scanner.db` SQLite database):
- Card/tag metadata you enter or scan (title, category, notes, tags, timestamps)
- NFC tag technical payloads (UID, ATQA/SAK, NDEF records, ISO-DEP AIDs/APDUs, MIFARE/Ultralight/NFC-V block dumps, custom virtual HCE rules)
- Custom MIFARE keys you add to your local key dictionary
- Local APDU exchange logs, scan history, and diagnostic logs

### Cloud Backup Protection
- Android cloud auto-backup (`android:allowBackup="false"`) and device-to-device database extraction are explicitly configured to **exclude** `card_scanner.db`, shared preferences, and export caches (`backup_rules.xml` & `data_extraction_rules.xml`), ensuring local NFC dumps and keys are never automatically uploaded to Google Drive or third-party cloud backups.

---

## 2. Permissions Used

| Android Permission | Purpose |
|---|---|
| `android.permission.NFC` | Required to read NFC tags/cards, write NFC tags, and run Host Card Emulation (HCE) when you actively choose to emulate a virtual card. |

No camera, location, contacts, microphone, storage, or internet permissions are requested. Importing and sharing card files relies strictly on Android's system Storage Access Framework (SAF) and `FileProvider` with explicit user interaction.

---

## 3. Data Sharing & Exports

YanNFC Multi Tool **never** shares data automatically. Data only leaves your device when you explicitly export a card or bundle (`.nfccard.json`, `.nfcbundle.json`, `.nfc`, `.mfd`, `.ndef`, `cardscanner://` URI, or Phone-to-Phone Peer-Transfer HCE) and choose another app or device to send it to. You may optionally encrypt exported `.nfccard.json` and `.nfcbundle.json` files with a passphrase using AES-256-GCM before sharing.

---

## 4. Data Retention & Deletion

You remain in full control of all locally stored data at all times:
- Individual cards, collections, APDU logs, scan history, and diagnostic logs can be deleted via the app's Vault / Diagnostics endpoints.
- Clearing app storage in Android System Settings or uninstalling the app permanently removes the local database and cache files.

---

## 5. Children's Privacy

YanNFC Multi Tool does not collect personal information from anyone, including children under 13.

---

## 6. Contact

For privacy questions or security disclosures, please open an issue or private security report on GitHub:  
`https://github.com/Yada912/card-scanner`

# Portable Card Export & Wire Formats

Every card scanned, cloned, or created in **YanNFC Multi Tool** can be exported as a standalone variation suitable for sending via messaging/email, archiving on disk, importing into other tools, or transferring directly phone-to-phone over NFC.

## Supported Export Formats (`ExportFormat`)

| Format | Extension | Use Case | Multi-Card | Optional Encryption |
|---|---|---|---|---|
| `CARD_JSON_V1` | `.nfccard.json` | Complete lossless representation of a single card (metadata, NDEF, raw dumps, AIDs, APDU transcript, `VirtualCardProfile`) | No | Yes (AES-256-GCM) |
| `BUNDLE_JSON_V1` | `.nfcbundle.json` | Complete backup/archive of multiple cards + collections | Yes | Yes (AES-256-GCM) |
| `FLIPPER_NFC` | `.nfc` | Interoperability with Flipper Zero NFC files (`Version: 4`, Classic/Ultralight/ISO14443-4A) | No | No |
| `MIFARE_MFD` | `.mfd` | Raw 320B / 1024B / 2048B / 4096B MIFARE Classic binary dump | No | No |
| `RAW_NDEF` | `.ndef` | Raw NFC Forum NDEF binary message | No | No |
| `COMPACT_URI` | `.uri.txt` | `cardscanner://card/v1/<base64url(gzip(json))>` deep-link / QR string | No | No |

---

## 1. `.nfccard.json` (`CARD_JSON_V1`) Envelope

```json
{
  "schema": "card-scanner.card",
  "schemaVersion": 1,
  "exportedAtEpochMs": 1765947000000,
  "encrypted": false,
  "encryptionMeta": null,
  "integritySha256": "<64-char uppercase hex SHA-256 of canonical compact payload JSON>",
  "payload": { "...NfcCard JSON..." },
  "encryptedPayloadBase64": null
}
```

### Integrity & Passphrase Encryption
- `integritySha256` is always calculated over the deterministic compact JSON serialization of the canonical `NfcCard` (or `BundlePayloadV1`) UTF-8 bytes before encryption.
- Imports verify `integritySha256` unconditionally and fail with `IMPORT_CHECKSUM_MISMATCH` if altered.
- When `ExportOptions.passphrase` is provided:
  - **KDF:** `PBKDF2WithHmacSHA256`, `120,000` iterations, 16-byte random salt, 256-bit key
  - **Cipher:** `AES/GCM/NoPadding`, 12-byte random IV, 128-bit authentication tag
  - `payload` is `null`; ciphertext is stored in `encryptedPayloadBase64` with parameters in `encryptionMeta`.

---

## 2. `.nfcbundle.json` (`BUNDLE_JSON_V1`) Envelope

Uses `schema: "card-scanner.bundle"`, `schemaVersion: 1`, and a `BundlePayloadV1` containing:
- `cards: List<NfcCard>`
- `collections: List<CardCollection>`

---

## 3. Compact URI (`cardscanner://card/v1/...`)

1. Serialize the card with `CARD_JSON_V1` (`prettyPrint = false`, unencrypted).
2. Compress bytes with GZIP.
3. Encode with URL-safe Base64 (no padding) and prefix `cardscanner://card/v1/`.

`MainActivity` declares a browsable intent-filter for `cardscanner://` so opening the link automatically routes to `system.transfer.importFromCompactUri(...)`.

---

## 4. YanNFC Multi Tool Peer-Transfer Protocol (Phone-to-Phone HCE)

Allows one Android phone running `emulation.startPeerShareBroadcast(cardId)` to stream any card directly to another Android phone running `scan.startScan(ScanSessionConfig(acceptPeerTransfer = true))`:

- **AID:** `F04341524453434E` (`"CARDSCN"` ASCII)
- **Step 1 (`SELECT AID`):** `00 A4 04 00 08 F0 43 41 52 44 53 43 4E 00`
  - **Response (`9000`):**
    - Byte `0`: Version (`0x01`)
    - Byte `1`: Flags (`0x01` = GZIP-compressed `.nfccard.json`)
    - Bytes `2..5`: Big-endian 32-bit `totalLength`
    - Bytes `6..37`: 32-byte SHA-256 of the compressed payload
- **Step 2 (`READ CHUNK`):** `80 B0 <chunkIndexHi> <chunkIndexLo> 00`
  - Returns up to `200` bytes per chunk + `9000`, or `6A86` when out of bounds.
- Reader reassembles all `totalLength` bytes, verifies SHA-256, decompresses GZIP, and imports the `.nfccard.json` payload.

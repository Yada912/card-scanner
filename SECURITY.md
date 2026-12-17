# Security & Responsible NFC Usage Policy

## Authorized Use Notice

**YanNFC Multi Tool** is designed for organizing personal NFC tags/cards, testing interoperable NFC systems, and prototyping legitimate NFC and Host Card Emulation (HCE) projects.

You must only read, write, clone, export, or emulate NFC cards, tags, and readers that you personally own or have explicit permission from the owner/operator to interact with.

## Hardware & Protocol Boundaries

On unrooted, stock Android devices (including the Infinix Hot 11S NFC and other standard Android 8.0+ handsets):
- Android HCE supports ISO-DEP (ISO 14443-4) APDU routing by AID and cannot arbitrarily spoof hardware anti-collision UIDs or proprietary Crypto-1 (MIFARE Classic) challenge-response protocols without dedicated OEM/system privileges.
- `YanNFC Multi Tool` exposes explicit capability diagnostics (`hardware.refreshCapabilities()`) and emulation assessments (`emulation.assessEmulationSupport(cardId)`) so these boundaries are transparent and never silently misreported.
- Destructive operations (such as permanent read-only locking, sector trailer writes, or Block 0 / system page writes) require explicit opt-in flags and validation checks (including MIFARE Classic access-bit complement verification).

## Reporting a Vulnerability

If you discover a security issue in `YanNFC Multi Tool` (for example, in the `.nfccard.json` AES-256-GCM export/import pipeline, SQLite vault persistence, or HCE APDU parser):

1. Please do **not** open a public issue with exploit details before the maintainer can review it.
2. Open a private GitHub Security Advisory on `Yada912/card-scanner` (or contact the maintainer privately) with:
   - Affected module/version
   - Reproduction steps or test case
   - Potential impact and suggested mitigation

We will acknowledge reports as quickly as possible and coordinate a fix before public disclosure.

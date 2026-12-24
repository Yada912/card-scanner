# System Endpoints Reference

`CardScannerSystem` is the single headless entry point exposed by `:core-nfc`. Every operation returns `SystemResult<T>` (`Success` or `Failure(SystemError)`) and exposes reactive `StateFlow` / `SharedFlow` / `Flow` streams so a future UI/UX layer (Jetpack Compose, XML Views, or background automation) can bind directly without touching `android.nfc.*` internals.

## Quick Start Integration (Activity / UI Layer)

```kotlin
class MainActivity : Activity() {
    private val system by lazy { CardScannerSystem.getInstance(applicationContext) }

    override fun onResume() {
        super.onResume()
        system.activityBridge.onActivityResumed(this)
    }

    override fun onPause() {
        system.activityBridge.onActivityPaused(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        system.activityBridge.onNewIntent(intent)
    }
}
```

Or attach `lifecycle.addObserver(system.activityBridge.attach(this))` on any `ComponentActivity`.

---

## Endpoint Summary

| Property | Interface | Responsibility |
|---|---|---|
| `system.hardware` | `NfcHardwareEndpoint` | Probe NFC/HCE/MIFARE capabilities, live adapter state, settings intents, Infinix/XOS tuning tips |
| `system.scan` | `ScanEndpoint` | Arm/stop tag scanning (with dedup cooldown & diff-on-scan), save separate copy, raw APDU/frame sessions, scan history |
| `system.eMoney` | `EMoneyEndpoint` | Read-only e-money balance/metadata reader, snapshots with notes/categories, CSV/Markdown exports, refill app resolution |
| `system.write` | `WriteEndpoint` | Dry-run checks, write NDEF/MIFARE/Ultralight/NFC-V/raw APDUs, erase, permanent read-only lock |
| `system.emulation` | `EmulationEndpoint` | Assess HCE feasibility, generate/clone virtual cards, activate/deactivate HCE, 10 quick slots, Peer-Transfer, live APDU logs |
| `system.vault` | `VaultEndpoint` | CRUD, search/filter/sort, collections, NDEF/block/page edits, revisions & restore, diffing, custom MIFARE keys, stats |
| `system.transfer` | `TransferEndpoint` | Export/import single cards & bundles across 6 formats + FileProvider `ShareableExport` + compact URIs |
| `system.diagnostics` | `DiagnosticsEndpoint` | Real-time structured diagnostic events & JSON bug-report generator |

---

## Detailed API Reference

### 1. `system.hardware` (`NfcHardwareEndpoint`)
- **Streams:** `capabilities: StateFlow<HardwareCapabilities>`, `adapterState: StateFlow<NfcAdapterState>`
- **Methods:**
  - `refreshCapabilities(): SystemResult<HardwareCapabilities>`
  - `getAppReleaseInfo(): AppReleaseInfo` (also exposed directly via `system.appInfo` with version, SDK targets, privacy policy URL, and `PolyForm-Noncommercial-1.0.0` license metadata)
  - `buildOpenNfcSettingsIntent(): Intent`
  - `buildOpenHcePaymentSettingsIntent(): Intent`
  - `buildOpenBatteryOptimizationSettingsIntent(): Intent` (recommended for Infinix / Transsion XOS devices so background HCE is not killed)

### 2. `system.scan` (`ScanEndpoint`)
- **Streams:** `sessionState: StateFlow<ScanSessionState>`, `events: SharedFlow<ScanEvent>`, `lastScannedCard: StateFlow<NfcCard?>`
- **Methods:**
  - `startScan(config: ScanSessionConfig = ScanSessionConfig()): SystemResult<Unit>`
  - `stopScan(): SystemResult<Unit>`
  - `openRawTagSession(timeoutMs: Int = 5000): SystemResult<Unit>`
  - `transceiveRaw(technology: NfcTechnology, commandHex: String): SystemResult<ApduExchange>`
  - `closeRawTagSession(): SystemResult<Unit>`
  - `observeScanHistory(limit: Int = 50): Flow<List<ScanHistoryEntry>>`
  - `clearScanHistory(): SystemResult<Unit>`
  - `saveLastScanAsSeparateCopy(customName: String): SystemResult<NfcCard>`

### 2b. `system.eMoney` (`EMoneyEndpoint`)
- **Streams:** `sessionState: StateFlow<EMoneySessionState>`, `events: SharedFlow<EMoneyEvent>`, `lastCheckedCard: StateFlow<NfcCard?>`, `lastSignatureMatches: StateFlow<List<CardSignatureMatch>>`
- **Methods:**
  - `observeEMoneyCards(): Flow<List<NfcCard>>`
  - `observeBalanceHistory(signatureKey: String? = null, limit: Int = 50): Flow<List<EMoneySnapshot>>`
  - `startBalanceCheck(continuous: Boolean = true, autoSaveToVault: Boolean = true): SystemResult<Unit>`
  - `stopBalanceCheck(): SystemResult<Unit>`
  - `setLowBalanceThreshold(cardId: String, thresholdMinorUnits: Long?): SystemResult<NfcCard>`
  - `labelEMoneyCard(cardId: String, customName: String): SystemResult<NfcCard>`
  - `resolveTopUpApps(issuer: EMoneyIssuer, preferredPackage: String? = null, customPackages: Map<String, String> = emptyMap()): List<ResolvedTopUpApp>`
  - `updateSnapshotMeta(snapshotId: Long, note: String?, category: String?): SystemResult<Unit>`
  - `exportExpensesCsv(signatureKey: String? = null): SystemResult<String>`
  - `exportExpensesMarkdown(signatureKey: String? = null): SystemResult<String>`
  - `exportBalanceReceiptText(cardId: String, includeFullCardNumber: Boolean = false): SystemResult<String>`
  - `clearBalanceHistory(signatureKey: String? = null): SystemResult<Unit>`

### 3. `system.write` (`WriteEndpoint`)
- **Streams:** `sessionState: StateFlow<WriteSessionState>`, `events: SharedFlow<WriteEvent>`
- **Methods:**
  - `armWrite(request: WriteRequest): SystemResult<Unit>`
  - `armCloneToPhysicalTag(sourceCardId: String, options: WriteOptions = WriteOptions()): SystemResult<Unit>`
  - `armWriteNdefRecords(records: List<NdefRecordModel>, options: WriteOptions = WriteOptions()): SystemResult<Unit>`
  - `armEraseTag(options: WriteOptions = WriteOptions()): SystemResult<Unit>`
  - `armMakeReadOnly(confirmIrreversible: Boolean): SystemResult<Unit>` (rejects with `UNSAFE_OPERATION_BLOCKED` unless `confirmIrreversible == true`)
  - `cancelWrite(): SystemResult<Unit>`
  - `dryRunCheck(tag: Tag, request: WriteRequest): SystemResult<WriteDryRunReport>`

### 4. `system.emulation` (`EmulationEndpoint`)
- **Streams:** `emulationState: StateFlow<EmulationState>`, `activeCard: StateFlow<NfcCard?>`, `apduLogs: Flow<List<ApduLogEntry>>`, `liveApduStream: SharedFlow<ApduLogEntry>`, `slots: Flow<List<EmulationSlot>>`
- **Methods:**
  - `assessEmulationSupport(cardId: String): SystemResult<EmulationAssessment>`
  - `createVirtualCard(spec: VirtualCardSpec): SystemResult<NfcCard>`
  - `cloneCardAsVirtual(sourceCardId: String, name: String? = null, cloneMode: VirtualCloneMode = VirtualCloneMode.AUTO): SystemResult<NfcCard>`
  - `updateVirtualProfile(cardId: String, profile: VirtualCardProfile): SystemResult<NfcCard>`
  - `activateVirtualCard(cardId: String): SystemResult<NfcCard>`
  - `deactivateEmulation(): SystemResult<Unit>`
  - `assignSlot(slotIndex: Int, cardId: String?, label: String? = null): SystemResult<EmulationSlot>` (`0..9`)
  - `activateSlot(slotIndex: Int): SystemResult<NfcCard>`
  - `startPeerShareBroadcast(cardId: String): SystemResult<NfcCard>`
  - `clearApduLogs(cardId: String? = null): SystemResult<Unit>`

### 5. `system.vault` (`VaultEndpoint`)
- **Query & CRUD:** `observeCards(filter)`, `listCards(filter)`, `getCard(id)`, `createDraftCard(...)`, `saveCard(card, revisionReason)`, `updateMetadata(id, patch)`, `duplicateCard(...)`, `setArchived(id, archived)`, `deleteCard(id)`
- **NDEF Editing:** `setCardNdefRecords`, `appendNdefRecord`, `updateNdefRecord`, `removeNdefRecord`, `reorderNdefRecords`
- **Low-Level Dump Editing:** `updateMifareClassicBlock` (verifies `MifareAccessBits` and protects Block 0 / sector trailers by default), `updateUltralightPage` (protects system pages `0..3` by default), `updateNfcVBlock`
- **History & Diff:** `listRevisions(cardId)`, `restoreRevision(cardId, revisionId)`, `diffCards(cardAId, cardBId)`
- **Collections:** `observeCollections()`, `createCollection`, `updateCollection`, `deleteCollection`, `addCardToCollection`, `removeCardFromCollection`
- **MIFARE Keys & Stats:** `listMifareKeys()`, `addMifareKey(keyHex, label)`, `removeMifareKey(keyHex)`, `getVaultStats()`

### 6. `system.transfer` (`TransferEndpoint`)
- **Export:** `exportCard`, `exportBundle`, `exportCardToFile`, `exportCardToUri`, `exportBundleToUri`, `prepareShareableExport`, `prepareShareableBundle`, `exportCompactUri`
- **Inspect & Import:** `inspectImportBytes`, `inspectImportUri`, `importFromBytes`, `importFromUri`, `importFromCompactUri`
- **Conflict Policies:** `ImportConflictPolicy.KEEP_BOTH`, `OVERWRITE`, `SKIP`

### 7. `system.diagnostics` (`DiagnosticsEndpoint`)
- **Streams:** `events: Flow<List<DiagnosticEvent>>`, `liveEvents: SharedFlow<DiagnosticEvent>`
- **Methods:** `log(severity, component, message, details)`, `exportDiagnosticReport(includeVaultSummary = true, redactSensitiveIds = false)`, `clearDiagnostics()`

---

## Error Codes (`ErrorCode`)

Every failure returns `SystemResult.Failure(SystemError(code, message, causeMessage, recoverable, details))`:
`NFC_UNSUPPORTED`, `NFC_DISABLED`, `HCE_UNSUPPORTED`, `TAG_LOST`, `TAG_READ_ONLY`, `TAG_CAPACITY_EXCEEDED`, `MIFARE_CLASSIC_UNSUPPORTED`, `AUTH_FAILED`, `VALIDATION_FAILED`, `UNSAFE_OPERATION_BLOCKED`, `CARD_NOT_FOUND`, `COLLECTION_NOT_FOUND`, `SLOT_INVALID`, `EXPORT_FAILED`, `IMPORT_INVALID_FORMAT`, `IMPORT_CHECKSUM_MISMATCH`, `IMPORT_DECRYPTION_FAILED`, `EMULATION_UNSUPPORTED_FOR_CARD`, `ACTIVITY_NOT_ATTACHED`, `IO_ERROR`, `INTERNAL_ERROR`.

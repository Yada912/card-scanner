package io.github.yada912.cardscanner.system.impl

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.nfc.tech.TagTechnology
import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ScanEvent
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.ScanSessionConfig
import io.github.yada912.cardscanner.model.ScanSessionState
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.apdu.ApduResponse
import io.github.yada912.cardscanner.model.assetProfile
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.validation.CardDiffEngine
import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.model.validation.SignatureMatchLevel
import io.github.yada912.cardscanner.model.withAssetLastSeen
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.endpoints.ScanEndpoint
import io.github.yada912.cardscanner.system.nfc.NfcActivityBridge
import io.github.yada912.cardscanner.system.nfc.TagReaderEngine
import io.github.yada912.cardscanner.system.storage.CardStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

class ScanEndpointImpl(
    private val storage: CardStorage,
    private val hardware: NfcHardwareEndpoint,
    private val readerEngine: TagReaderEngine,
    private val activityBridge: NfcActivityBridge,
    private val diagnostics: DiagnosticsEndpoint,
    private val scope: CoroutineScope,
    private val onStopConflictingEMoney: () -> Unit = {},
) : ScanEndpoint {

    private val _sessionState = MutableStateFlow(ScanSessionState.IDLE)
    override val sessionState: StateFlow<ScanSessionState> = _sessionState.asStateFlow()

    private val _events = MutableSharedFlow<ScanEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<ScanEvent> = _events.asSharedFlow()

    private val _lastScannedCard = MutableStateFlow<NfcCard?>(null)
    override val lastScannedCard: StateFlow<NfcCard?> = _lastScannedCard.asStateFlow()

    private val _lastSignatureMatches = MutableStateFlow<List<CardSignatureMatch>>(emptyList())
    override val lastSignatureMatches: StateFlow<List<CardSignatureMatch>> = _lastSignatureMatches.asStateFlow()

    private var activeConfig: ScanSessionConfig = ScanSessionConfig()
    private val rawTagRef = AtomicReference<Tag?>(null)
    private val lastFreshCardRef = AtomicReference<NfcCard?>(null)
    private var lastScannedUid: String? = null
    private var lastScannedAtMs: Long = 0L
    private var openRawTechType: NfcTechnology? = null
    private var openRawTech: TagTechnology? = null
    private var rawTimeoutMs: Int = 5000

    override suspend fun startScan(config: ScanSessionConfig): SystemResult<Unit> {
        val caps = hardware.capabilities.value
        if (!caps.hasNfcHardware) {
            return SystemResult.failure(ErrorCode.NFC_UNSUPPORTED, "Device does not have NFC hardware")
        }
        if (!caps.isNfcEnabled) {
            return SystemResult.failure(ErrorCode.NFC_DISABLED, "NFC adapter is turned off")
        }
        onStopConflictingEMoney()
        closeHeldRawTech()
        activeConfig = config
        _sessionState.value = ScanSessionState.ARMED_WAITING_FOR_TAG
        val delay = config.readerPresenceCheckDelayMs ?: caps.oemGuidance.suggestedReaderPresenceCheckDelayMs
        activityBridge.setMode(NfcActivityBridge.ActiveMode.READER_SCAN, delay, config.muteReaderSound)
        diagnostics.log(DiagnosticSeverity.INFO, "Scan", "Armed NFC scan session", mapOf("delayMs" to delay.toString()))
        return SystemResult.success(Unit)
    }

    override suspend fun stopScan(): SystemResult<Unit> {
        closeHeldRawTech()
        rawTagRef.set(null)
        _sessionState.value = ScanSessionState.IDLE
        activityBridge.setMode(NfcActivityBridge.ActiveMode.IDLE_HCE_PREFERRED)
        return SystemResult.success(Unit)
    }

    internal fun resetIdleWithoutBridgeChange() {
        closeHeldRawTech()
        rawTagRef.set(null)
        _sessionState.value = ScanSessionState.IDLE
    }

    override suspend fun openRawTagSession(timeoutMs: Int): SystemResult<Unit> {
        val caps = hardware.capabilities.value
        if (!caps.hasNfcHardware) {
            return SystemResult.failure(ErrorCode.NFC_UNSUPPORTED, "Device does not have NFC hardware")
        }
        if (!caps.isNfcEnabled) {
            return SystemResult.failure(ErrorCode.NFC_DISABLED, "NFC adapter is turned off")
        }
        onStopConflictingEMoney()
        closeHeldRawTech()
        rawTagRef.set(null)
        rawTimeoutMs = timeoutMs
        _sessionState.value = ScanSessionState.RAW_SESSION_OPEN
        val delay = caps.oemGuidance.suggestedReaderPresenceCheckDelayMs
        activityBridge.setMode(NfcActivityBridge.ActiveMode.READER_RAW, delay, muteReaderSound = false)
        return SystemResult.success(Unit)
    }

    override suspend fun transceiveRaw(
        technology: NfcTechnology,
        commandHex: String,
    ): SystemResult<ApduExchange> = withContext(Dispatchers.IO) {
        if (_sessionState.value != ScanSessionState.RAW_SESSION_OPEN) {
            return@withContext SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Raw tag session is not open")
        }
        val tag = rawTagRef.get()
            ?: return@withContext SystemResult.failure(ErrorCode.TAG_LOST, "No tag tapped yet for raw session")
        val cmdBytes = HexCodec.decodeOrNull(commandHex)
            ?: return@withContext SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Invalid hex command")

        try {
            if (openRawTechType != technology || openRawTech == null) {
                closeHeldRawTech()
                val tech = when (technology) {
                    NfcTechnology.ISO_DEP -> IsoDep.get(tag)
                    NfcTechnology.NFC_A -> NfcA.get(tag)
                    NfcTechnology.NFC_B -> NfcB.get(tag)
                    NfcTechnology.NFC_F -> NfcF.get(tag)
                    NfcTechnology.NFC_V -> NfcV.get(tag)
                    NfcTechnology.MIFARE_ULTRALIGHT -> MifareUltralight.get(tag)
                    else -> null
                } ?: return@withContext SystemResult.failure(
                    ErrorCode.VALIDATION_FAILED,
                    "Tag does not expose ${technology.name}",
                )
                tech.connect()
                if (tech is IsoDep) tech.timeout = rawTimeoutMs
                if (tech is NfcA) tech.timeout = rawTimeoutMs
                openRawTech = tech
                openRawTechType = technology
            }

            val t0 = System.currentTimeMillis()
            val rawResp = when (val t = openRawTech) {
                is IsoDep -> t.transceive(cmdBytes)
                is NfcA -> t.transceive(cmdBytes)
                is NfcB -> t.transceive(cmdBytes)
                is NfcF -> t.transceive(cmdBytes)
                is NfcV -> t.transceive(cmdBytes)
                is MifareUltralight -> t.transceive(cmdBytes)
                else -> return@withContext SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Unsupported raw tech")
            }
            val elapsed = System.currentTimeMillis() - t0
            val parsed = if (technology == NfcTechnology.ISO_DEP) ApduResponse.parse(rawResp) else null
            SystemResult.success(
                ApduExchange(
                    commandHex = HexCodec.encode(cmdBytes),
                    responseHex = parsed?.let { HexCodec.encode(it.data) } ?: HexCodec.encode(rawResp),
                    statusWord = parsed?.statusWordHex ?: "",
                    durationMs = elapsed,
                    label = "Raw ${technology.name}",
                ),
            )
        } catch (e: Exception) {
            closeHeldRawTech()
            SystemResult.failure(ErrorCode.TAG_LOST, "Raw transceive failed: ${e.message}", e.message)
        }
    }

    override suspend fun closeRawTagSession(): SystemResult<Unit> = stopScan()

    override fun observeScanHistory(limit: Int): Flow<List<ScanHistoryEntry>> =
        storage.observeScanHistory(limit)

    override suspend fun clearScanHistory(): SystemResult<Unit> {
        storage.clearScanHistory()
        return SystemResult.success(Unit)
    }

    override suspend fun saveLastScanAsSeparateCopy(customName: String): SystemResult<NfcCard> {
        val clean = customName.trim()
        if (clean.isEmpty()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card name cannot be empty")
        }
        val source = lastFreshCardRef.get() ?: _lastScannedCard.value
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "No recent scan available to save")
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = clean,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            lastUsedAtEpochMs = now,
            usageCount = 1,
        )
        val saved = storage.upsertCard(copy, revisionReason = null)
        _lastScannedCard.value = saved
        return SystemResult.success(saved)
    }

    internal fun onTagDiscovered(tag: Tag): Boolean {
        val state = _sessionState.value
        if (state == ScanSessionState.RAW_SESSION_OPEN) {
            closeHeldRawTech()
            rawTagRef.set(tag)
            diagnostics.log(
                DiagnosticSeverity.INFO,
                "Scan",
                "Attached tag to raw session",
                mapOf("uid" to HexCodec.encode(tag.id ?: ByteArray(0))),
            )
            return true
        }
        if (state != ScanSessionState.ARMED_WAITING_FOR_TAG) {
            return false
        }

        val config = activeConfig
        val tapUidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
        val tapNow = System.currentTimeMillis()
        if (config.continuousMode && config.dedupCooldownMs > 0L &&
            tapUidHex != null && tapUidHex == lastScannedUid &&
            (tapNow - lastScannedAtMs) < config.dedupCooldownMs
        ) {
            return true
        }
        lastScannedUid = tapUidHex
        lastScannedAtMs = tapNow

        scope.launch(Dispatchers.IO) {
            _sessionState.value = ScanSessionState.READING_TAG
            val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
            val techs = tag.techList.mapNotNull { NfcTechnology.fromAndroidClassName(it) }
            val now = System.currentTimeMillis()
            _events.emit(ScanEvent.TagDetected(uidHex, techs, now))

            val t0 = System.currentTimeMillis()
            val keys = storage.listMifareKeys().map { it.keyHex }
            val res = readerEngine.readTag(tag, config, keys, now)
            val elapsed = System.currentTimeMillis() - t0

            when (res) {
                is SystemResult.Success -> {
                    val out = res.data
                    lastFreshCardRef.set(out.card)
                    val vaultCards = storage.listCards(CardFilter(includeArchived = false))
                    val matches = CardSignatureMatcher.findMatches(out.card, vaultCards)
                    _lastSignatureMatches.value = matches

                    val exactMatch = matches.firstOrNull { it.matchLevel == SignatureMatchLevel.EXACT_CARD }
                    val matchedVaultCard = exactMatch?.let { storage.getCard(it.matchedCardId) }
                    val mergedCard = if (matchedVaultCard != null) {
                        val mergedEMoney = out.card.eMoney?.copy(
                            lowBalanceThresholdMinorUnits = matchedVaultCard.eMoney?.lowBalanceThresholdMinorUnits,
                        ) ?: matchedVaultCard.eMoney
                        val nextFields = if (matchedVaultCard.assetProfile().enabled) {
                            matchedVaultCard.customFields.withAssetLastSeen(now)
                        } else {
                            matchedVaultCard.customFields
                        }
                        out.card.copy(
                            id = matchedVaultCard.id,
                            name = matchedVaultCard.name,
                            origin = matchedVaultCard.origin,
                            category = matchedVaultCard.category,
                            notes = matchedVaultCard.notes,
                            tags = matchedVaultCard.tags,
                            favorite = matchedVaultCard.favorite,
                            archived = matchedVaultCard.archived,
                            colorHex = matchedVaultCard.colorHex,
                            iconKey = matchedVaultCard.iconKey,
                            customFields = nextFields,
                            createdAtEpochMs = matchedVaultCard.createdAtEpochMs,
                            updatedAtEpochMs = now,
                            lastUsedAtEpochMs = now,
                            usageCount = matchedVaultCard.usageCount + 1,
                            virtualProfile = matchedVaultCard.virtualProfile,
                            sourceCardId = matchedVaultCard.sourceCardId,
                            eMoney = mergedEMoney,
                        )
                    } else {
                        out.card.copy(lastUsedAtEpochMs = now, usageCount = 1)
                    }

                    val (diffCount, diffSummary) = if (matchedVaultCard != null) {
                        val diff = CardDiffEngine.diff(matchedVaultCard, mergedCard)
                        val meaningful = diff.changes.filterNot {
                            it.path == "name" || it.path == "updatedAtEpochMs"
                        }
                        val balChanged = matchedVaultCard.eMoney?.balanceMinorUnits != null &&
                            mergedCard.eMoney?.balanceMinorUnits != null &&
                            matchedVaultCard.eMoney?.balanceMinorUnits != mergedCard.eMoney?.balanceMinorUnits
                        val count = meaningful.size + if (balChanged) 1 else 0
                        val summary = when {
                            count == 0 -> "UNCHANGED"
                            balChanged && meaningful.isEmpty() -> "BALANCE CHANGED"
                            count == 1 -> "1 FIELD CHANGED"
                            else -> "$count CHANGES"
                        }
                        count to summary
                    } else {
                        0 to null
                    }

                    val finalCard = if (config.autoSaveToVault) {
                        storage.upsertCard(mergedCard, revisionReason = null)
                    } else {
                        mergedCard
                    }

                    finalCard.eMoney?.let { em ->
                        val sigKey = CardSignatureMatcher.computeSignatureKey(finalCard)
                        val prevSnap = storage.getLatestEMoneySnapshot(sigKey)
                        val delta = prevSnap?.let { em.balanceMinorUnits - it.balanceMinorUnits }
                        storage.appendEMoneySnapshot(
                            EMoneySnapshot(
                                cardId = if (config.autoSaveToVault) finalCard.id else matchedVaultCard?.id,
                                signatureKey = sigKey,
                                issuer = em.issuer,
                                cardNumber = em.cardNumber,
                                balanceMinorUnits = em.balanceMinorUnits,
                                deltaMinorUnits = delta,
                                currencyCode = em.currencyCode,
                                timestampEpochMs = now,
                            ),
                        )
                    }

                    _lastScannedCard.value = finalCard
                    storage.appendScanHistory(
                        ScanHistoryEntry(
                            timestampEpochMs = now,
                            uidHex = finalCard.uidHex,
                            chipName = finalCard.chipSummary?.chipName,
                            technologies = finalCard.technologies,
                            savedCardId = if (config.autoSaveToVault) finalCard.id else matchedVaultCard?.id,
                            summary = "${finalCard.name} (${finalCard.technologies.joinToString(",")})",
                        ),
                    )
                    _events.emit(
                        ScanEvent.CardReadSuccess(
                            card = finalCard,
                            savedToVault = config.autoSaveToVault,
                            receivedViaPeerTransfer = out.receivedViaPeerTransfer,
                            signatureMatches = matches,
                            durationMs = elapsed,
                            diffCount = diffCount,
                            diffSummary = diffSummary,
                        ),
                    )
                    diagnostics.log(
                        DiagnosticSeverity.INFO,
                        "Scan",
                        "Read '${finalCard.name}' in ${elapsed}ms",
                        mapOf("cardId" to finalCard.id, "uid" to (finalCard.uidHex ?: "")),
                    )
                }
                is SystemResult.Failure -> {
                    _events.emit(ScanEvent.ReadFailed(uidHex, res.error))
                    diagnostics.log(DiagnosticSeverity.WARN, "Scan", "Read failed: ${res.error.message}")
                }
            }

            if (config.continuousMode && _sessionState.value == ScanSessionState.READING_TAG) {
                _sessionState.value = ScanSessionState.ARMED_WAITING_FOR_TAG
            } else {
                stopScan()
            }
        }
        return true
    }

    private fun closeHeldRawTech() {
        openRawTech?.let { runCatching { it.close() } }
        openRawTech = null
        openRawTechType = null
    }
}

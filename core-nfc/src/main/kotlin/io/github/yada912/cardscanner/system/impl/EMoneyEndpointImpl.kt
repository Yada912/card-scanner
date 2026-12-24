package io.github.yada912.cardscanner.system.impl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.nfc.Tag
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.EMoneyAnalytics
import io.github.yada912.cardscanner.model.EMoneyEvent
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneySessionState
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.SystemError
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.model.validation.SignatureMatchLevel
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.EMoneyEndpoint
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.endpoints.ResolvedTopUpApp
import io.github.yada912.cardscanner.system.nfc.EMoneyReaderEngine
import io.github.yada912.cardscanner.system.nfc.NfcActivityBridge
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EMoneyEndpointImpl(
    private val context: Context,
    private val storage: CardStorage,
    private val hardware: NfcHardwareEndpoint,
    private val eMoneyReader: EMoneyReaderEngine,
    private val activityBridge: NfcActivityBridge,
    private val diagnostics: DiagnosticsEndpoint,
    private val scope: CoroutineScope,
    private val onStopConflictingScan: () -> Unit = {},
) : EMoneyEndpoint {

    private val _sessionState = MutableStateFlow(EMoneySessionState.IDLE)
    override val sessionState: StateFlow<EMoneySessionState> = _sessionState.asStateFlow()

    private val _events = MutableSharedFlow<EMoneyEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<EMoneyEvent> = _events.asSharedFlow()

    private val _lastCheckedCard = MutableStateFlow<NfcCard?>(null)
    override val lastCheckedCard: StateFlow<NfcCard?> = _lastCheckedCard.asStateFlow()

    private val _lastSignatureMatches = MutableStateFlow<List<CardSignatureMatch>>(emptyList())
    override val lastSignatureMatches: StateFlow<List<CardSignatureMatch>> = _lastSignatureMatches.asStateFlow()

    private var continuousMode = true
    private var autoSaveToVault = true

    override fun observeEMoneyCards(): Flow<List<NfcCard>> =
        storage.observeCards(CardFilter(includeArchived = false)).map { cards ->
            cards.filter { it.eMoney != null }
        }

    override fun observeBalanceHistory(signatureKey: String?, limit: Int): Flow<List<EMoneySnapshot>> =
        storage.observeEMoneySnapshots(signatureKey, limit)

    override suspend fun startBalanceCheck(
        continuous: Boolean,
        autoSaveToVault: Boolean,
    ): SystemResult<Unit> {
        val caps = hardware.capabilities.value
        if (!caps.hasNfcHardware) {
            return SystemResult.failure(ErrorCode.NFC_UNSUPPORTED, "Device does not have NFC hardware")
        }
        if (!caps.isNfcEnabled) {
            return SystemResult.failure(ErrorCode.NFC_DISABLED, "NFC adapter is turned off")
        }
        onStopConflictingScan()
        continuousMode = continuous
        this.autoSaveToVault = autoSaveToVault
        _sessionState.value = EMoneySessionState.ARMED_WAITING_FOR_CARD
        val delay = caps.oemGuidance.suggestedReaderPresenceCheckDelayMs
        activityBridge.setMode(NfcActivityBridge.ActiveMode.READER_SCAN, delay, muteReaderSound = false)
        diagnostics.log(DiagnosticSeverity.INFO, "EMoney", "Armed read-only e-money balance check", mapOf("delayMs" to delay.toString()))
        return SystemResult.success(Unit)
    }

    override suspend fun stopBalanceCheck(): SystemResult<Unit> {
        _sessionState.value = EMoneySessionState.IDLE
        activityBridge.setMode(NfcActivityBridge.ActiveMode.IDLE_HCE_PREFERRED)
        return SystemResult.success(Unit)
    }

    internal fun resetIdleWithoutBridgeChange() {
        _sessionState.value = EMoneySessionState.IDLE
    }

    override suspend fun setLowBalanceThreshold(
        cardId: String,
        thresholdMinorUnits: Long?,
    ): SystemResult<NfcCard> {
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val em = existing.eMoney
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card '${existing.name}' has no e-money balance data")
        if (thresholdMinorUnits != null && thresholdMinorUnits < 0L) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Threshold must be >= 0")
        }
        val updated = existing.copy(
            eMoney = em.copy(lowBalanceThresholdMinorUnits = thresholdMinorUnits),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = null)
        if (_lastCheckedCard.value?.id == saved.id) {
            _lastCheckedCard.value = saved
        }
        return SystemResult.success(saved)
    }

    override suspend fun labelEMoneyCard(
        cardId: String,
        customName: String,
    ): SystemResult<NfcCard> {
        val clean = customName.trim()
        if (clean.isEmpty()) {
            return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Custom label cannot be empty")
        }
        val existing = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val updated = existing.copy(
            name = clean,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val saved = storage.upsertCard(updated, revisionReason = "emoney_label")
        if (_lastCheckedCard.value?.id == saved.id) {
            _lastCheckedCard.value = saved
        }
        return SystemResult.success(saved)
    }

    override fun resolveTopUpApps(
        issuer: EMoneyIssuer,
        preferredPackage: String?,
        customPackages: Map<String, String>,
    ): List<ResolvedTopUpApp> {
        val pm = context.packageManager
        return EMoneyTopUpRegistry.appsForIssuer(issuer, preferredPackage, customPackages).map { info ->
            val launchIntent = runCatching { pm.getLaunchIntentForPackage(info.packageName) }.getOrNull()
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            val marketIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=${info.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ResolvedTopUpApp(
                info = info,
                isInstalled = launchIntent != null,
                launchIntent = launchIntent,
                playStoreIntent = marketIntent,
            )
        }
    }

    override suspend fun updateSnapshotMeta(
        snapshotId: Long,
        note: String?,
        category: String?,
    ): SystemResult<Unit> {
        val ok = storage.updateEMoneySnapshotMeta(snapshotId, note, category)
        return if (ok) {
            SystemResult.success(Unit)
        } else {
            SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Snapshot #$snapshotId not found")
        }
    }

    override suspend fun exportExpensesCsv(signatureKey: String?): SystemResult<String> {
        val snaps = storage.observeEMoneySnapshots(signatureKey, limit = 500).firstOrNull().orEmpty()
        val names = storage.listCards(CardFilter(includeArchived = true)).associate { it.id to it.name }
        return SystemResult.success(EMoneyAnalytics.exportExpensesCsv(snaps, names))
    }

    override suspend fun exportExpensesMarkdown(signatureKey: String?): SystemResult<String> {
        val snaps = storage.observeEMoneySnapshots(signatureKey, limit = 500).firstOrNull().orEmpty()
        val names = storage.listCards(CardFilter(includeArchived = true)).associate { it.id to it.name }
        return SystemResult.success(EMoneyAnalytics.exportExpensesMarkdown(snaps, names))
    }

    override suspend fun exportBalanceReceiptText(
        cardId: String,
        includeFullCardNumber: Boolean,
    ): SystemResult<String> {
        val card = storage.getCard(cardId)
            ?: return SystemResult.failure(ErrorCode.CARD_NOT_FOUND, "Card '$cardId' not found")
        val em = card.eMoney
            ?: return SystemResult.failure(ErrorCode.VALIDATION_FAILED, "Card '${card.name}' has no e-money balance data")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val balStr = EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode)
        val cardNoStr = em.cardNumber?.let {
            if (includeFullCardNumber) it else EMoneyTopUpRegistry.maskCardNumber(it)
        } ?: "N/A"
        val receipt = buildString {
            appendLine("=== YanNFC Multi Tool E-Money Receipt ===")
            appendLine("Label: ${card.name}")
            appendLine("Issuer: ${em.issuer.displayName}${em.cardGeneration?.let { " ($it)" } ?: ""}")
            appendLine("Card #: $cardNoStr")
            appendLine("Balance: $balStr")
            appendLine("Checked At: ${fmt.format(Date(em.lastCheckedEpochMs))}")
            appendLine("Mode: Read-Only Snapshot (verify in official bank app before top-up)")
        }.trimEnd()
        return SystemResult.success(receipt)
    }

    override suspend fun clearBalanceHistory(signatureKey: String?): SystemResult<Unit> {
        storage.clearEMoneySnapshots(signatureKey)
        return SystemResult.success(Unit)
    }

    internal fun onTagDiscovered(tag: Tag): Boolean {
        if (_sessionState.value != EMoneySessionState.ARMED_WAITING_FOR_CARD) return false

        scope.launch(Dispatchers.IO) {
            _sessionState.value = EMoneySessionState.READING_CARD
            val uidHex = tag.id?.let { HexCodec.encode(it) }?.ifEmpty { null }
            val techs = tag.techList.mapNotNull { NfcTechnology.fromAndroidClassName(it) }
            val now = System.currentTimeMillis()
            _events.emit(EMoneyEvent.CardDetected(uidHex, techs, now))

            val t0 = System.currentTimeMillis()
            val outcome = runCatching { eMoneyReader.readEMoneyCard(tag, now) }
            val elapsed = System.currentTimeMillis() - t0

            outcome.onSuccess { read ->
                val vaultCards = storage.listCards(CardFilter(includeArchived = false))
                val matches = CardSignatureMatcher.findMatches(read.card, vaultCards)
                _lastSignatureMatches.value = matches

                val em = read.eMoney
                if (em == null) {
                    _events.emit(
                        EMoneyEvent.NotAnEMoneyCard(
                            uidHex = uidHex,
                            chipName = read.card.chipSummary?.chipName,
                            signatureMatches = matches,
                            reason = read.reasonIfNotEMoney ?: "Card does not expose a readable e-money balance.",
                            probeReportJson = read.probeReportJson,
                        ),
                    )
                    diagnostics.log(
                        DiagnosticSeverity.INFO,
                        "EMoney",
                        "Tapped card is not a supported e-money card",
                        mapOf("uid" to (uidHex ?: "")),
                    )
                } else {
                    val exactMatch = matches.firstOrNull { it.matchLevel == SignatureMatchLevel.EXACT_CARD }
                    val existing = exactMatch?.let { storage.getCard(it.matchedCardId) }
                    val mergedCard = if (existing != null) {
                        existing.copy(
                            updatedAtEpochMs = now,
                            lastUsedAtEpochMs = now,
                            usageCount = existing.usageCount + 1,
                            isoDep = read.card.isoDep ?: existing.isoDep,
                            nfcA = read.card.nfcA ?: existing.nfcA,
                            nfcF = read.card.nfcF ?: existing.nfcF,
                            eMoney = em.copy(
                                lowBalanceThresholdMinorUnits = existing.eMoney?.lowBalanceThresholdMinorUnits,
                            ),
                        )
                    } else {
                        read.card.copy(lastUsedAtEpochMs = now, usageCount = 1)
                    }

                    val finalCard = if (autoSaveToVault) {
                        storage.upsertCard(mergedCard, revisionReason = null)
                    } else {
                        mergedCard
                    }

                    val sigKey = CardSignatureMatcher.computeSignatureKey(finalCard)
                    val prevSnap = storage.getLatestEMoneySnapshot(sigKey)
                    val delta = prevSnap?.let { em.balanceMinorUnits - it.balanceMinorUnits }
                    val snapshot = storage.appendEMoneySnapshot(
                        EMoneySnapshot(
                            cardId = if (autoSaveToVault) finalCard.id else existing?.id,
                            signatureKey = sigKey,
                            issuer = em.issuer,
                            cardNumber = em.cardNumber,
                            balanceMinorUnits = em.balanceMinorUnits,
                            deltaMinorUnits = delta,
                            currencyCode = em.currencyCode,
                            timestampEpochMs = now,
                        ),
                    )

                    _lastCheckedCard.value = finalCard
                    _events.emit(
                        EMoneyEvent.BalanceReadSuccess(
                            card = finalCard,
                            snapshot = snapshot,
                            savedToVault = autoSaveToVault,
                            signatureMatches = matches,
                            durationMs = elapsed,
                        ),
                    )
                    diagnostics.log(
                        DiagnosticSeverity.INFO,
                        "EMoney",
                        "Read ${em.issuer.displayName} balance ${EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode)} in ${elapsed}ms",
                        mapOf("cardId" to finalCard.id, "sigKey" to sigKey),
                    )
                }
            }.onFailure { err ->
                _events.emit(
                    EMoneyEvent.ReadFailed(
                        uidHex = uidHex,
                        error = SystemError(
                            code = ErrorCode.TAG_LOST,
                            message = "Failed to read e-money card: ${err.message ?: err::class.java.simpleName}",
                            causeMessage = err.message,
                        ),
                    ),
                )
            }

            if (continuousMode && _sessionState.value == EMoneySessionState.READING_CARD) {
                _sessionState.value = EMoneySessionState.ARMED_WAITING_FOR_CARD
            } else {
                stopBalanceCheck()
            }
        }
        return true
    }
}

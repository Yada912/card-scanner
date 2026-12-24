package io.github.yada912.cardscanner.system

import android.content.Context
import android.nfc.Tag
import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.AppReleaseInfo
import io.github.yada912.cardscanner.model.HardwareCapabilities
import io.github.yada912.cardscanner.model.hce.VirtualCardEngine
import io.github.yada912.cardscanner.system.endpoints.DiagnosticsEndpoint
import io.github.yada912.cardscanner.system.endpoints.EMoneyEndpoint
import io.github.yada912.cardscanner.system.endpoints.EmulationEndpoint
import io.github.yada912.cardscanner.system.endpoints.NfcHardwareEndpoint
import io.github.yada912.cardscanner.system.endpoints.ScanEndpoint
import io.github.yada912.cardscanner.system.endpoints.TransferEndpoint
import io.github.yada912.cardscanner.system.endpoints.VaultEndpoint
import io.github.yada912.cardscanner.system.endpoints.WriteEndpoint
import io.github.yada912.cardscanner.system.hce.HceRegistrationManager
import io.github.yada912.cardscanner.system.impl.DiagnosticsEndpointImpl
import io.github.yada912.cardscanner.system.impl.EMoneyEndpointImpl
import io.github.yada912.cardscanner.system.impl.EmulationEndpointImpl
import io.github.yada912.cardscanner.system.impl.NfcHardwareEndpointImpl
import io.github.yada912.cardscanner.system.impl.ScanEndpointImpl
import io.github.yada912.cardscanner.system.impl.TransferEndpointImpl
import io.github.yada912.cardscanner.system.impl.VaultEndpointImpl
import io.github.yada912.cardscanner.system.impl.WriteEndpointImpl
import io.github.yada912.cardscanner.system.nfc.EMoneyReaderEngine
import io.github.yada912.cardscanner.system.nfc.NfcActivityBridge
import io.github.yada912.cardscanner.system.nfc.NfcHardwareInspector
import io.github.yada912.cardscanner.system.nfc.TagReaderEngine
import io.github.yada912.cardscanner.system.nfc.TagWriterEngine
import io.github.yada912.cardscanner.system.storage.CardStorage
import io.github.yada912.cardscanner.system.storage.InMemoryCardStorage
import io.github.yada912.cardscanner.system.storage.SqliteCardStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Primary headless system entry point for YanNFC Multi Tool.
 *
 * UI/UX layers interact strictly with the 7 exposed endpoints ([hardware], [scan],
 * [write], [emulation], [vault], [transfer], [diagnostics]) and attach the foreground
 * Activity to [activityBridge].
 */
class CardScannerSystem private constructor(
    context: Context,
    internal val storage: CardStorage,
    overrideCapabilities: HardwareCapabilities? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val appContext = context.applicationContext
    private val inspector = NfcHardwareInspector(appContext)
    private val hceRegistrationManager = HceRegistrationManager(appContext, inspector)
    internal val activeVirtualEngineRef = AtomicReference<VirtualCardEngine?>(null)

    private val hardwareImpl = NfcHardwareEndpointImpl(appContext, inspector, overrideCapabilities)
    private val diagnosticsImpl = DiagnosticsEndpointImpl(
        storage = storage,
        capabilitiesProvider = { hardwareImpl.capabilities.value },
        appInfoProvider = { hardwareImpl.getAppReleaseInfo() },
    )

    private lateinit var scanImpl: ScanEndpointImpl
    private lateinit var eMoneyImpl: EMoneyEndpointImpl
    private lateinit var writeImpl: WriteEndpointImpl
    private lateinit var emulationImpl: EmulationEndpointImpl

    val activityBridge: NfcActivityBridge = NfcActivityBridge(
        context = appContext,
        hardwareInspector = inspector,
        onTagDiscovered = { tag -> routeDiscoveredTag(tag) },
        onAdapterStateChanged = { state -> hardwareImpl.onAdapterStateBroadcast(state) },
    )

    init {
        emulationImpl = EmulationEndpointImpl(
            storage = storage,
            hardware = hardwareImpl,
            hceRegistrationManager = hceRegistrationManager,
            activityBridge = activityBridge,
            diagnostics = diagnosticsImpl,
            scope = scope,
            activeEngineRef = activeVirtualEngineRef,
        )
        val sharedEMoneyReader = EMoneyReaderEngine()
        eMoneyImpl = EMoneyEndpointImpl(
            context = appContext,
            storage = storage,
            hardware = hardwareImpl,
            eMoneyReader = sharedEMoneyReader,
            activityBridge = activityBridge,
            diagnostics = diagnosticsImpl,
            scope = scope,
            onStopConflictingScan = { scanImpl.resetIdleWithoutBridgeChange() },
        )
        scanImpl = ScanEndpointImpl(
            storage = storage,
            hardware = hardwareImpl,
            readerEngine = TagReaderEngine(sharedEMoneyReader),
            activityBridge = activityBridge,
            diagnostics = diagnosticsImpl,
            scope = scope,
            onStopConflictingEMoney = { eMoneyImpl.resetIdleWithoutBridgeChange() },
        )
        writeImpl = WriteEndpointImpl(
            storage = storage,
            hardware = hardwareImpl,
            writerEngine = TagWriterEngine(),
            activityBridge = activityBridge,
            diagnostics = diagnosticsImpl,
            scope = scope,
        )
    }

    val appInfo: AppReleaseInfo get() = hardwareImpl.getAppReleaseInfo()
    val hardware: NfcHardwareEndpoint get() = hardwareImpl
    val scan: ScanEndpoint get() = scanImpl
    val eMoney: EMoneyEndpoint get() = eMoneyImpl
    val write: WriteEndpoint get() = writeImpl
    val emulation: EmulationEndpoint get() = emulationImpl
    val vault: VaultEndpoint = VaultEndpointImpl(storage) { updated ->
        emulationImpl.onCardUpdatedInVault(updated)
    }
    val transfer: TransferEndpoint = TransferEndpointImpl(appContext, storage, diagnosticsImpl)
    val diagnostics: DiagnosticsEndpoint get() = diagnosticsImpl

    private fun routeDiscoveredTag(tag: Tag) {
        if (writeImpl.onTagDiscovered(tag)) return
        if (eMoneyImpl.onTagDiscovered(tag)) return
        scanImpl.onTagDiscovered(tag)
    }

    internal fun recordApduExchangeAsync(
        cardId: String?,
        cardName: String?,
        commandHex: String,
        responseHex: String,
        statusWord: String,
        matchedRuleName: String?,
        durationMicros: Long,
    ) {
        scope.launch(Dispatchers.IO) {
            emulationImpl.recordApduExchange(
                ApduLogEntry(
                    timestampEpochMs = System.currentTimeMillis(),
                    cardId = cardId,
                    cardName = cardName,
                    commandHex = commandHex,
                    responseHex = responseHex,
                    statusWord = statusWord,
                    matchedRuleName = matchedRuleName,
                    processingTimeMicros = durationMicros,
                ),
            )
        }
    }

    internal fun notifyHceDeactivatedAsync(reason: Int) {
        scope.launch(Dispatchers.IO) {
            emulationImpl.onDeactivated(reason)
        }
    }

    companion object {
        @Volatile
        private var instance: CardScannerSystem? = null

        fun getInstance(context: Context): CardScannerSystem =
            instance ?: synchronized(this) {
                instance ?: CardScannerSystem(
                    context = context.applicationContext,
                    storage = SqliteCardStorage(context.applicationContext),
                ).also { instance = it }
            }

        /**
         * Creates an isolated [CardScannerSystem] instance backed by custom or in-memory storage,
         * suitable for unit/Robolectric tests without touching singleton state unless requested.
         */
        fun createForTesting(
            context: Context,
            storage: CardStorage = InMemoryCardStorage(),
            overrideCapabilities: HardwareCapabilities? = null,
            installAsSingletonForHceService: Boolean = false,
        ): CardScannerSystem {
            val sys = CardScannerSystem(context, storage, overrideCapabilities)
            if (installAsSingletonForHceService) {
                synchronized(this) { instance = sys }
            }
            return sys
        }
    }
}

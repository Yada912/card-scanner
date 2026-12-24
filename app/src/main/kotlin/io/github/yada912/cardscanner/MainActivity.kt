package io.github.yada912.cardscanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.ErrorCode
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteRequest
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.systemui.EMoneyWidgetProvider
import io.github.yada912.cardscanner.ui.CardScannerApp
import io.github.yada912.cardscanner.ui.config.UiConfigRepository
import io.github.yada912.cardscanner.ui.feedback.FeedbackEngine
import io.github.yada912.cardscanner.ui.icons.SfIconRegistry
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Host Activity wiring Android NFC lifecycle, SAF file pickers, clipboard,
 * feedback haptics, home widgets, quick settings tile actions, deep-link/NFC intents,
 * and the Pure Black OLED Compose UI to [CardScannerSystem].
 */
class MainActivity : ComponentActivity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val uiNotifications = MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 16)
    private val externalActions = MutableSharedFlow<Pair<String?, String?>>(replay = 1, extraBufferCapacity = 8)

    private var pendingCreateDocCallback: ((Uri) -> Unit)? = null
    private var pendingOpenDocCallback: ((Uri) -> Unit)? = null
    private var dryRunActive = false

    private val createDocLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val cb = pendingCreateDocCallback
        pendingCreateDocCallback = null
        if (uri != null) cb?.invoke(uri)
    }

    private val openDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val cb = pendingOpenDocCallback
        pendingOpenDocCallback = null
        if (uri != null) cb?.invoke(uri)
    }

    val system: CardScannerSystem
        get() = (application as CardScannerApplication).system

    private val feedbackEngine: FeedbackEngine by lazy {
        FeedbackEngine(applicationContext)
    }

    private val uiConfigRepository: UiConfigRepository by lazy {
        UiConfigRepository(
            context = applicationContext,
            knownSymbolNames = SfIconRegistry.allSymbols.keys,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )

        val platformBridge = PlatformBridge(
            startActivityIntent = { intent ->
                runCatching { startActivity(intent) }.onFailure { err ->
                    uiNotifications.tryEmit("Unable to open settings: ${err.message}" to true)
                }
            },
            copyToClipboard = { label, text ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText(label, text))
                uiNotifications.tryEmit("Copied $label to clipboard" to false)
            },
            createDocument = { suggestedName, _, onUri ->
                pendingCreateDocCallback = onUri
                createDocLauncher.launch(suggestedName)
            },
            openDocument = { onUri ->
                pendingOpenDocCallback = onUri
                openDocLauncher.launch(arrayOf("*/*"))
            },
            armDryRunCheck = { request, onResult ->
                armSingleTagDryRun(request, onResult)
            },
            cancelDryRunCheck = {
                cancelSingleTagDryRun()
            },
            exportDirectoryPath = {
                (getExternalFilesDir("exports") ?: filesDir).absolutePath
            },
            triggerFeedback = { cue, haptics, sound ->
                feedbackEngine.play(cue, haptics, sound)
            },
            launchPackage = { pkg ->
                runCatching {
                    val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    true
                }.getOrDefault(false)
            },
            refreshWidgets = {
                EMoneyWidgetProvider.requestUpdate(applicationContext)
            },
        )

        setContent {
            CardScannerApp(
                system = system,
                configRepository = uiConfigRepository,
                platformBridge = platformBridge,
                externalNotifications = uiNotifications,
                externalActions = externalActions,
            )
        }

        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!dryRunActive) {
            system.activityBridge.onActivityResumed(this)
        }
    }

    override fun onPause() {
        if (dryRunActive) {
            cancelSingleTagDryRun(restoreBridge = false)
        }
        system.activityBridge.onActivityPaused(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    private fun armSingleTagDryRun(
        request: WriteRequest,
        onResult: (SystemResult<WriteDryRunReport>) -> Unit,
    ) {
        val adapter = NfcAdapter.getDefaultAdapter(this)
        if (adapter == null) {
            onResult(SystemResult.failure(ErrorCode.NFC_UNSUPPORTED, "Device has no NFC hardware"))
            return
        }
        if (!adapter.isEnabled) {
            onResult(SystemResult.failure(ErrorCode.NFC_DISABLED, "NFC adapter is disabled"))
            return
        }

        dryRunActive = true
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_NFC_BARCODE
        val extras = Bundle().apply {
            putInt(
                NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY,
                system.hardware.capabilities.value.oemGuidance.suggestedReaderPresenceCheckDelayMs,
            )
        }

        runCatching {
            adapter.enableReaderMode(
                this,
                { tag ->
                    if (tag != null) {
                        dryRunActive = false
                        activityScope.launch {
                            runCatching { adapter.disableReaderMode(this@MainActivity) }
                            val result = withContext(Dispatchers.IO) {
                                system.write.dryRunCheck(tag, request)
                            }
                            system.activityBridge.onActivityResumed(this@MainActivity)
                            onResult(result)
                        }
                    }
                },
                flags,
                extras,
            )
        }.onFailure { err ->
            dryRunActive = false
            onResult(SystemResult.failure(ErrorCode.INTERNAL_ERROR, "Failed to arm dry-run check", err.message))
        }
    }

    private fun cancelSingleTagDryRun(restoreBridge: Boolean = true) {
        if (!dryRunActive) return
        dryRunActive = false
        val adapter = NfcAdapter.getDefaultAdapter(this)
        runCatching { adapter?.disableReaderMode(this) }
        if (restoreBridge) {
            system.activityBridge.onActivityResumed(this)
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        system.activityBridge.onNewIntent(intent)

        val openTab = intent.getStringExtra(EXTRA_OPEN_TAB)
        val autoAction = intent.getStringExtra(EXTRA_AUTO_ACTION)
        if (!openTab.isNullOrBlank() || !autoAction.isNullOrBlank()) {
            externalActions.tryEmit(openTab to autoAction)
        }

        val dataUri = intent.data
        if (intent.action == Intent.ACTION_VIEW && dataUri != null) {
            val rawUri = dataUri.toString()
            activityScope.launch {
                val res = if (rawUri.startsWith("cardscanner://")) {
                    system.transfer.importFromCompactUri(rawUri)
                } else {
                    system.transfer.importFromUri(dataUri)
                }
                res.onSuccess { imported ->
                    uiNotifications.tryEmit("Imported ${imported.importedCards.size} card(s) from link" to false)
                }.onFailure { err ->
                    system.diagnostics.log(
                        DiagnosticSeverity.WARN,
                        "MainActivity",
                        "Failed importing incoming URI: ${err.message}",
                    )
                    uiNotifications.tryEmit("Import failed: ${err.message}" to true)
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "io.github.yada912.cardscanner.extra.OPEN_TAB"
        const val EXTRA_AUTO_ACTION = "io.github.yada912.cardscanner.extra.AUTO_ACTION"
    }
}

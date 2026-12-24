package io.github.yada912.cardscanner.ui.screens.scan

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.R
import io.github.yada912.cardscanner.model.ApduExchange
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import io.github.yada912.cardscanner.model.NfcAdapterState
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ScanEvent
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.ScanSessionConfig
import io.github.yada912.cardscanner.model.ScanSessionState
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.TapActionType
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.tapTriggerAction
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledDangerButton
import io.github.yada912.cardscanner.ui.components.OledDivider
import io.github.yada912.cardscanner.ui.components.OledKeyValueRow
import io.github.yada912.cardscanner.ui.components.OledModalDialog
import io.github.yada912.cardscanner.ui.components.OledMonospaceBox
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledSwitchRow
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.icons.SfIcon
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.screens.emoney.SignatureMatchBanner
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ScanTabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val uiConfig = LocalUiConfig.current
    val scope = rememberCoroutineScope()

    val appInfo = remember(system) { system.appInfo }
    val capabilities by system.hardware.capabilities.collectAsStateWithLifecycle()
    val adapterState by system.hardware.adapterState.collectAsStateWithLifecycle()
    val sessionState by system.scan.sessionState.collectAsStateWithLifecycle()
    val lastCard by system.scan.lastScannedCard.collectAsStateWithLifecycle()
    val lastSignatureMatches by system.scan.lastSignatureMatches.collectAsStateWithLifecycle()
    val historyLimit = uiConfig.layouts.scanHistoryLimit.coerceIn(1, 200)
    val scanHistory by remember(historyLimit) {
        system.scan.observeScanHistory(historyLimit)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var lastEventSummary by remember { mutableStateOf("Ready to scan NFC tags or HCE devices") }
    var lastEventError by remember { mutableStateOf(false) }
    var lastDiffSummary by remember { mutableStateOf<String?>(null) }
    var showSeparateCopyDialog by remember { mutableStateOf(false) }
    var showTriggerNote by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(system) {
        system.scan.events.collect { event ->
            when (event) {
                is ScanEvent.TagDetected -> {
                    lastEventError = false
                    lastEventSummary = "Tag detected: ${event.uidHex ?: "No UID"} (${event.technologies.joinToString { it.name }})"
                }
                is ScanEvent.CardReadSuccess -> {
                    lastEventError = false
                    lastDiffSummary = event.diffSummary
                    val peer = if (event.receivedViaPeerTransfer) " via Peer-Transfer" else ""
                    val saved = if (event.savedToVault) " · Saved" else ""
                    lastEventSummary = "Read '${event.card.name}' in ${event.durationMs}ms$peer$saved"
                }
                is ScanEvent.ReadFailed -> {
                    lastEventError = true
                    lastDiffSummary = null
                    lastEventSummary = "Read failed (${event.error.code}): ${event.error.message}"
                }
            }
        }
    }

    var scanConfig by remember { mutableStateOf(ScanSessionConfig()) }
    var showScanOptions by rememberSaveable { mutableStateOf(false) }
    var showCapabilitiesDetails by rememberSaveable { mutableStateOf(false) }
    var showRawTerminal by rememberSaveable { mutableStateOf(false) }
    var cardToLabel by remember { mutableStateOf<NfcCard?>(null) }

    val adapterBadge = when (adapterState) {
        NfcAdapterState.ENABLED -> "NFC: READY" to palette.accent
        NfcAdapterState.DISABLED -> "NFC: DISABLED" to palette.warning
        NfcAdapterState.TURNING_ON -> "NFC: TURNING ON" to palette.warning
        NfcAdapterState.TURNING_OFF -> "NFC: TURNING OFF" to palette.warning
        NfcAdapterState.UNSUPPORTED -> "NFC: UNSUPPORTED" to palette.error
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Scan & Hardware",
            subtitle = "v${appInfo.versionName} (${appInfo.versionCode}) · ${appInfo.packageName}",
            leading = {
                Image(
                    painter = painterResource(R.drawable.ic_brand_logo),
                    contentDescription = "YanNFC Multi Tool Logo",
                    modifier = Modifier.size(26.dp),
                )
            },
            trailing = {
                OledStatusBadge(text = adapterBadge.first, color = adapterBadge.second)
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            // 1. Hardware Capabilities Card
            item {
                OledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader(
                            title = "Hardware Capabilities",
                            modifier = Modifier.weight(1f),
                        )
                        OledPillChip(
                            label = if (showCapabilitiesDetails) "Compact" else "Details",
                            selected = showCapabilitiesDetails,
                            onClick = { showCapabilitiesDetails = !showCapabilitiesDetails },
                        )
                    }
                    Spacer(Modifier.height(10.dp))

                    CapabilityGrid(
                        items = listOf(
                            "NFC Radio" to if (capabilities.hasNfcHardware) "PRESENT" else "NONE",
                            "HCE ISO-DEP" to if (capabilities.supportsHceIsoDep) "SUPPORTED" else "NO",
                            "HCE-F (FeliCa)" to if (capabilities.supportsHceF) "SUPPORTED" else "NO",
                            "MIFARE Classic" to if (capabilities.supportsMifareClassicFeature) "HW OK" else "LIMITED",
                            "Off-Host UICC" to if (capabilities.supportsOffHostUicc) "YES" else "NO",
                            "Off-Host eSE" to if (capabilities.supportsOffHostEse) "YES" else "NO",
                        ),
                    )

                    if (showCapabilitiesDetails) {
                        Spacer(Modifier.height(10.dp))
                        OledDivider()
                        Spacer(Modifier.height(8.dp))
                        OledKeyValueRow("Device", "${capabilities.deviceManufacturer} ${capabilities.deviceModel}")
                        OledKeyValueRow("Android SDK", "API ${capabilities.sdkInt} (${capabilities.androidVersionRelease})")
                        OledKeyValueRow("Reader Mode", if (capabilities.supportsReaderMode) "Supported" else "Unavailable")
                        OledKeyValueRow("HCE Other Mode", capabilities.hceSelectionModeOther)
                        Text(
                            text = capabilities.mifareClassicNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        if (capabilities.oemGuidance.tips.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            capabilities.oemGuidance.tips.forEach { tip ->
                                Text(
                                    text = "• $tip",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.warning,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OledPillChip(
                            label = "NFC Settings",
                            selected = false,
                            iconKey = "action_settings",
                            fallbackSymbol = "slider.horizontal.3",
                            onClick = { platform.startActivityIntent(system.hardware.buildOpenNfcSettingsIntent()) },
                        )
                        OledPillChip(
                            label = "HCE / Tap & Pay",
                            selected = false,
                            iconKey = "tab_emulate",
                            fallbackSymbol = "creditcard.fill",
                            onClick = { platform.startActivityIntent(system.hardware.buildOpenHcePaymentSettingsIntent()) },
                        )
                        OledPillChip(
                            label = "Battery Opt.",
                            selected = false,
                            iconKey = "status_warn",
                            fallbackSymbol = "bolt",
                            onClick = { platform.startActivityIntent(system.hardware.buildOpenBatteryOptimizationSettingsIntent()) },
                        )
                        OledPillChip(
                            label = "Refresh",
                            selected = false,
                            iconKey = "action_refresh",
                            fallbackSymbol = "arrow.clockwise",
                            onClick = {
                                scope.launch {
                                    when (val res = system.hardware.refreshCapabilities()) {
                                        is SystemResult.Success -> navigator.showMessage("Hardware capabilities refreshed")
                                        is SystemResult.Failure -> navigator.showMessage(res.error.message, isError = true)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // 2. Primary Scan Hero Module
            item {
                val isScanning = sessionState == ScanSessionState.ARMED_WAITING_FOR_TAG ||
                    sessionState == ScanSessionState.READING_TAG
                OledCard(
                    borderColor = if (isScanning) palette.accent else palette.outline,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader(title = "NFC Reader Session", modifier = Modifier.weight(1f))
                        OledStatusBadge(
                            text = sessionState.name,
                            color = when (sessionState) {
                                ScanSessionState.ARMED_WAITING_FOR_TAG,
                                ScanSessionState.READING_TAG,
                                -> palette.accent
                                ScanSessionState.RAW_SESSION_OPEN -> palette.warning
                                ScanSessionState.ERROR -> palette.error
                                ScanSessionState.IDLE -> palette.textSecondary
                            },
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        RadarOutlineHero(
                            active = isScanning,
                            accentColor = palette.accent,
                            idleColor = palette.outline,
                            iconKey = "action_scan",
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = when (sessionState) {
                            ScanSessionState.ARMED_WAITING_FOR_TAG -> "Hold card or HCE device near the back NFC antenna"
                            ScanSessionState.READING_TAG -> "Reading card sectors, NDEF & AIDs..."
                            ScanSessionState.RAW_SESSION_OPEN -> "Raw interactive tag session open"
                            ScanSessionState.ERROR -> "Reader error — check NFC adapter state"
                            ScanSessionState.IDLE -> "Reader idle"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isScanning) palette.accent else palette.textPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = lastEventSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lastEventError) palette.error else palette.textSecondary,
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledPillChip(
                            label = if (showScanOptions) "Hide Config" else "Scan Config",
                            selected = showScanOptions,
                            iconKey = "action_settings",
                            fallbackSymbol = "slider.horizontal.3",
                            onClick = { showScanOptions = !showScanOptions },
                        )
                        Text(
                            text = if (scanConfig.autoSaveToVault) "Auto-save ON" else "Manual save",
                            style = metrics.monoTextStyle,
                            color = palette.textSecondary,
                        )
                    }

                    if (showScanOptions) {
                        Spacer(Modifier.height(8.dp))
                        OledDivider()
                        OledSwitchRow("Auto-save to Vault", scanConfig.autoSaveToVault) {
                            scanConfig = scanConfig.copy(autoSaveToVault = it)
                        }
                        OledSwitchRow("Continuous Mode", scanConfig.continuousMode) {
                            scanConfig = scanConfig.copy(continuousMode = it)
                        }
                        OledSwitchRow("Mute Reader Sound", scanConfig.muteReaderSound) {
                            scanConfig = scanConfig.copy(muteReaderSound = it)
                        }
                        OledSwitchRow("Read MIFARE Classic Sectors", scanConfig.readMifareClassicSectors) {
                            scanConfig = scanConfig.copy(readMifareClassicSectors = it)
                        }
                        OledSwitchRow("Read Ultralight / NTAG Pages", scanConfig.readMifareUltralightPages) {
                            scanConfig = scanConfig.copy(readMifareUltralightPages = it)
                        }
                        OledSwitchRow("Read NFC-V Blocks", scanConfig.readNfcVBlocks) {
                            scanConfig = scanConfig.copy(readNfcVBlocks = it)
                        }
                        OledSwitchRow("Probe Known ISO-DEP AIDs", scanConfig.probeKnownAids) {
                            scanConfig = scanConfig.copy(probeKnownAids = it)
                        }
                        OledSwitchRow("Accept Peer-Transfer", scanConfig.acceptPeerTransfer) {
                            scanConfig = scanConfig.copy(acceptPeerTransfer = it)
                        }
                        Spacer(Modifier.height(6.dp))
                        val delayMs = scanConfig.readerPresenceCheckDelayMs ?: capabilities.oemGuidance.suggestedReaderPresenceCheckDelayMs
                        Text("Antenna Presence Check Delay: ${delayMs}ms", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        Slider(
                            value = delayMs.toFloat().coerceIn(150f, 500f),
                            onValueChange = { scanConfig = scanConfig.copy(readerPresenceCheckDelayMs = it.toInt()) },
                            valueRange = 150f..500f,
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.outline,
                            ),
                        )
                        Text("Continuous Dedup Cooldown", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0L to "Off", 2000L to "2s", 5000L to "5s").forEach { (ms, label) ->
                                OledPillChip(label, scanConfig.dedupCooldownMs == ms, { scanConfig = scanConfig.copy(dedupCooldownMs = ms) })
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    if (isScanning) {
                        OledOutlinedButton(
                            text = "Stop Scan",
                            iconKey = "action_stop",
                            fallbackSymbol = "stop.circle",
                            tint = palette.accent,
                            borderColor = palette.accent,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    system.scan.stopScan()
                                }
                            },
                        )
                    } else {
                        OledPrimaryButton(
                            text = "Start Scan",
                            iconKey = "action_scan",
                            fallbackSymbol = "antenna.radiowaves.left.and.right",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    when (val res = system.scan.startScan(scanConfig)) {
                                        is SystemResult.Success -> Unit
                                        is SystemResult.Failure -> navigator.showMessage(res.error.message, isError = true)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // 3. Signature Match Banner
            if (lastSignatureMatches.isNotEmpty()) {
                item {
                    SignatureMatchBanner(
                        matches = lastSignatureMatches,
                        onOpenCard = { cardId -> navigator.openSubRoute(SubRoute.CardDetail(cardId)) },
                        diffSummary = lastDiffSummary,
                        onSaveAsSeparateCopy = { showSeparateCopyDialog = true },
                    )
                }
            }

            // 3b. Local Tap-Trigger Action Bar (for custom labeled cards)
            lastCard?.takeIf { it.tapTriggerAction().type != TapActionType.NONE }?.let { trigCard ->
                val action = trigCard.tapTriggerAction()
                item {
                    OledCard(borderColor = palette.accent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("TAP ACTION", style = MaterialTheme.typography.labelSmall, color = palette.accent, fontWeight = FontWeight.SemiBold)
                                Text(action.label.ifBlank { action.type.label }, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                            }
                            OledPrimaryButton(
                                text = "Run",
                                iconKey = "action_trigger",
                                fallbackSymbol = "bolt.fill",
                                onClick = {
                                    when (action.type) {
                                        TapActionType.LAUNCH_APP -> {
                                            if (!platform.launchPackage(action.value)) {
                                                navigator.showMessage("App '${action.value}' not installed", isError = true)
                                            }
                                        }
                                        TapActionType.COPY_TEXT -> platform.copyToClipboard(action.label.ifBlank { trigCard.name }, action.value)
                                        TapActionType.ACTIVATE_HCE_SLOT -> {
                                            val slotIdx = (action.value.toIntOrNull() ?: 1) - 1
                                            scope.launch {
                                                system.emulation.activateSlot(slotIdx.coerceIn(0, 3))
                                                    .onSuccess { navigator.showMessage("Activated Slot ${slotIdx + 1}: ${it.name}") }
                                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                                            }
                                        }
                                        TapActionType.SHOW_NOTE -> showTriggerNote = trigCard.name to action.value
                                        TapActionType.NONE -> Unit
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // 4. Last Scanned Card Preview
            item {
                LastScannedCardSection(
                    card = lastCard,
                    onSaveToVault = { card ->
                        scope.launch {
                            when (val res = system.vault.saveCard(card, "scan_preview_save")) {
                                is SystemResult.Success -> navigator.showMessage("Saved '${res.data.name}' to Vault")
                                is SystemResult.Failure -> navigator.showMessage(res.error.message, isError = true)
                            }
                        }
                    },
                    onLabelCard = { card -> cardToLabel = card },
                    onOpenEMoney = { card -> navigator.navigateToEMoney(card.id) },
                    onClone = { card -> navigator.navigateToClone(card.id) },
                    onEmulate = { card -> navigator.navigateToEmulate(card.id) },
                    onOpenDetail = { card -> navigator.openSubRoute(SubRoute.CardDetail(card.id)) },
                )
            }

            // 4. Collapsible Raw Tag Session
            item {
                OledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader(title = "Raw Tag Session", modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OledPillChip(
                                label = "Expand",
                                selected = false,
                                iconKey = "action_terminal",
                                fallbackSymbol = "terminal",
                                onClick = { navigator.openSubRoute(SubRoute.RawTagSession) },
                            )
                            OledPillChip(
                                label = if (showRawTerminal) "Collapse" else "Open",
                                selected = showRawTerminal,
                                onClick = { showRawTerminal = !showRawTerminal },
                            )
                        }
                    }
                    if (showRawTerminal) {
                        Spacer(Modifier.height(10.dp))
                        RawTagSessionPanel(
                            system = system,
                            sessionState = sessionState,
                            navigator = navigator,
                            platform = platform,
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Interactive hex transceive console for ISO-DEP, NfcA/B/F/V & Ultralight.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }
            }

            // 5. Recent Scans Header
            item {
                OledSectionHeader(
                    title = "Recent Scans (${scanHistory.size}/$historyLimit)",
                    trailing = {
                        if (scanHistory.isNotEmpty()) {
                            OledPillChip(
                                label = "Clear",
                                selected = false,
                                iconKey = "action_erase",
                                fallbackSymbol = "trash",
                                semanticColor = palette.error,
                                onClick = {
                                    scope.launch {
                                        system.scan.clearScanHistory()
                                        navigator.showMessage("Scan history cleared")
                                    }
                                },
                            )
                        }
                    },
                )
            }

            if (scanHistory.isEmpty()) {
                item {
                    OledCard {
                        Text(
                            text = "No recent scans recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }
            } else {
                items(scanHistory, key = { it.id }) { entry ->
                    ScanHistoryRow(
                        entry = entry,
                        onClick = {
                            val cardId = entry.savedCardId
                            if (cardId != null) {
                                navigator.openSubRoute(SubRoute.CardDetail(cardId))
                            } else {
                                navigator.showMessage("This scan was not saved to Vault")
                            }
                        },
                    )
                }
            }
        }
    }

    if (showSeparateCopyDialog) {
        var copyName by remember { mutableStateOf("${lastCard?.name ?: "Card"} (Copy)") }
        OledModalDialog(
            title = "Save as Separate Copy",
            subtitle = "Useful for cloned fobs sharing the same UID",
            onDismiss = { showSeparateCopyDialog = false },
        ) {
            OledTextField(copyName, { copyName = it }, "New Card Name")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showSeparateCopyDialog = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Save Copy",
                    enabled = copyName.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showSeparateCopyDialog = false
                        scope.launch {
                            system.scan.saveLastScanAsSeparateCopy(copyName)
                                .onSuccess { navigator.showMessage("Saved separate copy '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    showTriggerNote?.let { (title, body) ->
        OledModalDialog(title = title, subtitle = "Offline Tag Note", onDismiss = { showTriggerNote = null }) {
            OledMonospaceBox(body, maxHeight = 240.dp)
            OledOutlinedButton(
                text = "Copy Note",
                iconKey = "action_copy",
                fallbackSymbol = "doc.on.doc",
                modifier = Modifier.fillMaxWidth(),
                onClick = { platform.copyToClipboard(title, body) },
            )
        }
    }

    cardToLabel?.let { target ->
        var labelInput by remember(target.id) { mutableStateOf(target.name) }
        OledModalDialog(
            title = "Label Card / Object",
            subtitle = "Future scans with matching signatures will recognize this label",
            onDismiss = { cardToLabel = null },
        ) {
            OledTextField(labelInput, { labelInput = it }, "Custom Label (e.g. My Bike Key)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { cardToLabel = null }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Save Label",
                    enabled = labelInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val clean = labelInput.trim()
                        cardToLabel = null
                        scope.launch {
                            val exists = system.vault.getCard(target.id) is SystemResult.Success
                            val res = if (exists) {
                                system.vault.updateMetadata(target.id, CardMetadataPatch(name = clean))
                            } else {
                                system.vault.saveCard(target.copy(name = clean), "custom_label")
                            }
                            res.onSuccess { navigator.showMessage("Labeled as '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CapabilityGrid(items: List<Pair<String, String>>) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { (label, value) ->
                    val ok = value in setOf("PRESENT", "SUPPORTED", "HW OK", "YES")
                    val shape = RoundedCornerShape((metrics.cornerRadius * 0.7f).coerceAtLeast(4.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(Color(0xFF080808))
                            .border(metrics.outlineWidth, palette.outline, shape)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = value,
                            style = metrics.monoTextStyle,
                            color = if (ok) palette.textPrimary else palette.textSecondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RadarOutlineHero(
    active: Boolean,
    accentColor: Color,
    idleColor: Color,
    iconKey: String,
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "radarPulse",
    )

    Box(
        modifier = Modifier.size(132.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = this.center
            val maxR = size.minDimension / 2f - 4f
            val baseStroke = Stroke(width = 1.2.dp.toPx())
            listOf(0.45f, 0.72f, 1.0f).forEach { factor ->
                drawCircle(
                    color = if (active) accentColor.copy(alpha = 0.28f) else idleColor,
                    radius = maxR * factor,
                    center = center,
                    style = baseStroke,
                )
            }
            if (active) {
                val animatedR = maxR * (0.35f + 0.65f * pulse)
                drawCircle(
                    color = accentColor.copy(alpha = (1f - pulse) * 0.85f),
                    radius = animatedR,
                    center = center,
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
        }
        SfIcon(
            iconKey = iconKey,
            fallbackSymbol = "antenna.radiowaves.left.and.right",
            contentDescription = "NFC Scanner",
            tint = if (active) accentColor else LocalOledPalette.current.textSecondary,
            size = 28.dp,
        )
    }
}

@Composable
private fun LastScannedCardSection(
    card: NfcCard?,
    onSaveToVault: (NfcCard) -> Unit,
    onLabelCard: (NfcCard) -> Unit,
    onOpenEMoney: (NfcCard) -> Unit,
    onClone: (NfcCard) -> Unit,
    onEmulate: (NfcCard) -> Unit,
    onOpenDetail: (NfcCard) -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    OledCard {
        OledSectionHeader(title = "Last Scanned Card")
        Spacer(Modifier.height(8.dp))
        if (card == null) {
            Text(
                text = "Tap a tag to inspect UID, chip family, NDEF records, and sector/page dumps.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            return@OledCard
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenDetail(card) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "UID: ${card.uidHex ?: "N/A"}",
                    style = metrics.monoTextStyle,
                    color = palette.accent,
                )
                card.chipSummary?.let { chip ->
                    Text(
                        text = "${chip.chipName} · ${chip.family}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                }
            }
            SfIcon(
                iconKey = "action_chevron_right",
                fallbackSymbol = "chevron.right",
                contentDescription = "Open card details",
                tint = palette.textSecondary,
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            card.technologies.forEach { tech ->
                OledStatusBadge(text = tech.name, color = palette.textSecondary)
            }
            if (card.ndefRecords.isNotEmpty()) {
                OledStatusBadge(text = "NDEF:${card.ndefRecords.size}", color = palette.accent)
            }
            card.eMoney?.let { em ->
                OledStatusBadge(
                    text = "${em.issuer.displayName}: ${EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode)}",
                    color = palette.accent,
                )
            }
        }

        card.eMoney?.let {
            Spacer(Modifier.height(8.dp))
            OledOutlinedButton(
                text = "Open in E-Money Hub →",
                iconKey = "tab_emoney",
                fallbackSymbol = "banknote",
                tint = palette.accent,
                borderColor = palette.accent,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onOpenEMoney(card) },
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OledOutlinedButton(
                text = "Label",
                iconKey = "status_signature",
                fallbackSymbol = "tag",
                modifier = Modifier.weight(1f),
                onClick = { onLabelCard(card) },
            )
            OledOutlinedButton(
                text = "Save",
                iconKey = "action_save",
                fallbackSymbol = "square.and.arrow.down",
                modifier = Modifier.weight(1f),
                onClick = { onSaveToVault(card) },
            )
            OledOutlinedButton(
                text = "Clone",
                iconKey = "action_clone",
                fallbackSymbol = "doc.on.doc",
                modifier = Modifier.weight(1f),
                onClick = { onClone(card) },
            )
            OledOutlinedButton(
                text = "Emulate",
                iconKey = "action_emulate",
                fallbackSymbol = "play.circle",
                modifier = Modifier.weight(1f),
                onClick = { onEmulate(card) },
            )
        }
    }
}

@Composable
fun RawTagSessionScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val sessionState by system.scan.sessionState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Raw Tag Session",
            subtitle = "Interactive APDU / Frame Transceive",
            onBack = { navigator.popSubRoute() },
            trailing = {
                OledStatusBadge(
                    text = sessionState.name,
                    color = if (sessionState == ScanSessionState.RAW_SESSION_OPEN) palette.accent else palette.textSecondary,
                )
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(metrics.containerPadding),
        ) {
            OledCard {
                RawTagSessionPanel(system = system, sessionState = sessionState, navigator = navigator, platform = platform)
            }
        }
    }
}

@Composable
fun RawTagSessionPanel(
    system: CardScannerSystem,
    sessionState: ScanSessionState,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val scope = rememberCoroutineScope()
    val rawTechs = remember {
        listOf(
            NfcTechnology.ISO_DEP,
            NfcTechnology.NFC_A,
            NfcTechnology.NFC_B,
            NfcTechnology.NFC_F,
            NfcTechnology.NFC_V,
            NfcTechnology.MIFARE_ULTRALIGHT,
        )
    }
    var selectedTech by remember { mutableStateOf(NfcTechnology.ISO_DEP) }
    var timeoutText by rememberSaveable { mutableStateOf("5000") }
    var commandHex by rememberSaveable { mutableStateOf("00A404000E325041592E5359532E444446303100") }
    val exchanges = remember { mutableStateListOf<ApduExchange>() }
    val isRawOpen = sessionState == ScanSessionState.RAW_SESSION_OPEN

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            rawTechs.forEach { tech ->
                OledPillChip(
                    label = tech.name,
                    selected = selectedTech == tech,
                    onClick = { selectedTech = tech },
                )
            }
        }

        OledTextField(
            value = timeoutText,
            onValueChange = { timeoutText = it.filter(Char::isDigit) },
            label = "Transceive Timeout (ms)",
            monospace = true,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isRawOpen) {
                OledPrimaryButton(
                    text = "Open Raw Session",
                    iconKey = "action_terminal",
                    fallbackSymbol = "terminal",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val ms = timeoutText.toIntOrNull()?.coerceIn(500, 30000) ?: 5000
                        scope.launch {
                            when (val res = system.scan.openRawTagSession(ms)) {
                                is SystemResult.Success -> navigator.showMessage("Raw session open — tap tag")
                                is SystemResult.Failure -> navigator.showMessage(res.error.message, isError = true)
                            }
                        }
                    },
                )
            } else {
                OledDangerButton(
                    text = "Close Session",
                    iconKey = "action_stop",
                    fallbackSymbol = "stop.circle",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            system.scan.closeRawTagSession()
                            navigator.showMessage("Raw tag session closed")
                        }
                    },
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "SELECT PPSE" to "00A404000E325041592E5359532E444446303100",
                "MANDIRI SEL" to "00A40400080000000000000001",
                "SELECT NDEF" to "00A4040007D276000085010100",
                "NTAG VER" to "60",
                "DESFIRE APPS" to "906A000000",
                "GET UID (PCSC)" to "FFCA000000",
            ).forEach { (label, hex) ->
                OledPillChip(
                    label = label,
                    selected = commandHex.equals(hex, ignoreCase = true),
                    onClick = { commandHex = hex },
                )
            }
        }

        OledTextField(
            value = commandHex,
            onValueChange = { commandHex = it.uppercase() },
            label = "Command Hex",
            monospace = true,
            singleLine = false,
            minLines = 2,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OledPrimaryButton(
                text = "Transceive",
                enabled = isRawOpen && commandHex.isNotBlank(),
                iconKey = "action_terminal",
                fallbackSymbol = "terminal",
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        when (val res = system.scan.transceiveRaw(selectedTech, commandHex)) {
                            is SystemResult.Success -> exchanges.add(0, res.data)
                            is SystemResult.Failure -> navigator.showMessage(res.error.message, isError = true)
                        }
                    }
                },
            )
            if (exchanges.isNotEmpty()) {
                OledOutlinedButton(
                    text = "Clear Log",
                    onClick = { exchanges.clear() },
                )
            }
        }

        val terminalText = if (exchanges.isEmpty()) {
            "// No APDU/frame exchanges yet. Open Raw Session, tap a tag, and send hex."
        } else {
            exchanges.joinToString("\n\n") { ex ->
                val swInfo = NfcProtocolAnalyzer.decodeStatusWord(ex.statusWord)
                buildString {
                    appendLine("> ${ex.commandHex}")
                    appendLine("< ${ex.responseHex} [SW=${ex.statusWord}: $swInfo] (${ex.durationMs}ms)")
                }.trimEnd()
            }
        }
        OledMonospaceBox(text = terminalText, maxHeight = 200.dp)
        if (exchanges.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton(
                    text = "Copy Log",
                    iconKey = "action_copy",
                    fallbackSymbol = "doc.on.doc",
                    modifier = Modifier.weight(1f),
                    onClick = { platform.copyToClipboard("APDU Transcript", terminalText) },
                )
                OledOutlinedButton(
                    text = "Inspect TLV",
                    iconKey = "action_lab",
                    fallbackSymbol = "wrench.and.screwdriver",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        navigator.openSubRoute(SubRoute.ProtocolLab(initialHex = exchanges.first().responseHex))
                    },
                )
            }
        }
    }
}

@Composable
private fun ScanHistoryRow(
    entry: ScanHistoryEntry,
    onClick: () -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    OledCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.chipName ?: entry.summary,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "UID: ${entry.uidHex ?: "N/A"} · ${entry.technologies.joinToString(",") { it.name }}",
                    style = metrics.monoTextStyle,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = timeFmt.format(Date(entry.timestampEpochMs)),
                    style = metrics.monoTextStyle,
                    color = palette.textSecondary,
                )
                if (entry.savedCardId != null) {
                    Text(
                        text = "VAULT",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

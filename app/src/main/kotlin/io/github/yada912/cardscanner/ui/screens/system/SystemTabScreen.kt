package io.github.yada912.cardscanner.ui.screens.system

import android.content.Intent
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.R
import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledDangerButton
import io.github.yada912.cardscanner.ui.components.OledDivider
import io.github.yada912.cardscanner.ui.components.OledIconButton
import io.github.yada912.cardscanner.ui.components.OledKeyValueRow
import io.github.yada912.cardscanner.ui.components.OledModalDialog
import io.github.yada912.cardscanner.ui.components.OledMonospaceBox
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledSegmentedBar
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledSwitchRow
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.config.UiConfig
import io.github.yada912.cardscanner.ui.config.UiConfigPresets
import io.github.yada912.cardscanner.ui.config.UiConfigRepository
import io.github.yada912.cardscanner.ui.config.UiConfigValidationResult
import io.github.yada912.cardscanner.ui.config.UiConfigValidator
import io.github.yada912.cardscanner.ui.icons.SfIcon
import io.github.yada912.cardscanner.ui.icons.SfIconRegistry
import io.github.yada912.cardscanner.ui.icons.SfSymbolIcon
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig
import io.github.yada912.cardscanner.ui.theme.parseHexColorOrDefault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SystemTabScreen(
    system: CardScannerSystem,
    configRepository: UiConfigRepository,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    var sectionIndex by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "System & UI Engine",
            subtitle = "Diagnostics, Theme & ui_config.json",
            trailing = {
                OledPillChip(
                    label = "JSON",
                    selected = false,
                    iconKey = "action_terminal",
                    fallbackSymbol = "terminal",
                    onClick = { navigator.openSubRoute(SubRoute.JsonConfigEditor) },
                )
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.containerPadding, vertical = 10.dp),
        ) {
            OledSegmentedBar(
                options = listOf("UI & Theme Engine", "Diagnostics"),
                selectedIndex = sectionIndex,
                onSelect = { sectionIndex = it },
            )
        }

        if (sectionIndex == 0) {
            UiEngineSubSection(
                configRepository = configRepository,
                navigator = navigator,
            )
        } else {
            DiagnosticsSubSection(
                system = system,
                navigator = navigator,
                platform = platform,
            )
        }
    }
}

@Composable
private fun DiagnosticsSubSection(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    val events by system.diagnostics.events.collectAsStateWithLifecycle(initialValue = emptyList())
    var livePulse by remember { mutableStateOf<String?>(null) }
    var reportPreview by remember { mutableStateOf<String?>(null) }
    var showLogModal by remember { mutableStateOf(false) }
    var redactIds by rememberSaveable { mutableStateOf(true) }
    var componentFilter by rememberSaveable { mutableStateOf("ALL") }
    var severityFilter by rememberSaveable { mutableStateOf("ALL") }

    val filteredEvents = remember(events, componentFilter, severityFilter) {
        events.filter { ev ->
            (componentFilter == "ALL" || ev.component.equals(componentFilter, ignoreCase = true)) &&
                (severityFilter == "ALL" || ev.severity.name == severityFilter)
        }
    }

    LaunchedEffect(system) {
        system.diagnostics.liveEvents.collect { ev ->
            livePulse = "[${ev.severity}] ${ev.component}: ${ev.message}"
        }
    }

    val appInfo = remember(system) { system.appInfo }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(metrics.containerPadding),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
    ) {
        item {
            OledCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_brand_logo),
                        contentDescription = "YanNFC Multi Tool Logo",
                        modifier = Modifier.size(32.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        OledSectionHeader("App & Build Info")
                        Text(
                            text = "YanNFC Multi Tool v${appInfo.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OledKeyValueRow("Package", appInfo.packageName)
                OledKeyValueRow("Version", "${appInfo.versionName} (${appInfo.versionCode})")
                OledKeyValueRow("SDK Targets", "min ${appInfo.minSdk} / target ${appInfo.targetSdk}")
                OledKeyValueRow("License", appInfo.licenseSpdx)
                OledKeyValueRow("Offline-First", if (!appInfo.hasInternetPermission) "YES (No INTERNET perm)" else "NO")
            }
        }

        item {
            OledCard {
                OledSectionHeader("Diagnostic Actions")
                Spacer(Modifier.height(6.dp))
                OledSwitchRow("Redact UIDs & Card #s in Export", redactIds) { redactIds = it }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OledPrimaryButton(
                        text = "Export Report",
                        iconKey = "action_export",
                        fallbackSymbol = "square.and.arrow.up",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                system.diagnostics.exportDiagnosticReport(
                                    includeVaultSummary = true,
                                    redactSensitiveIds = redactIds,
                                )
                                    .onSuccess { reportPreview = it }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                    )
                    OledOutlinedButton(
                        text = "+ Log Entry",
                        iconKey = "action_add",
                        fallbackSymbol = "plus",
                        modifier = Modifier.weight(1f),
                        onClick = { showLogModal = true },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OledDangerButton(
                    text = "Clear Diagnostics",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            system.diagnostics.clearDiagnostics()
                            livePulse = null
                            navigator.showMessage("Diagnostics cleared")
                        }
                    },
                )
                livePulse?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = metrics.monoTextStyle, color = palette.accent)
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OledSectionHeader("Live Event Feed (${filteredEvents.size}/${events.size})")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("ALL", "Scan", "EMoney", "Write", "HCE", "Transfer").forEach { comp ->
                        OledPillChip(comp, componentFilter == comp, { componentFilter = comp })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL", "INFO", "WARN", "ERROR").forEach { sev ->
                        OledPillChip(sev, severityFilter == sev, { severityFilter = sev })
                    }
                }
            }
        }

        if (filteredEvents.isEmpty()) {
            item {
                OledCard {
                    Text("No diagnostic events match filter.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
            }
        } else {
            items(filteredEvents, key = { it.id }) { ev ->
                DiagnosticEventRow(event = ev, timeFmt = timeFmt)
            }
        }
    }

    reportPreview?.let { report ->
        OledModalDialog(
            title = "Diagnostic Report JSON",
            subtitle = "includeVaultSummary = true",
            onDismiss = { reportPreview = null },
        ) {
            OledMonospaceBox(report, maxHeight = 320.dp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton(
                    text = "Copy JSON",
                    iconKey = "action_copy",
                    fallbackSymbol = "doc.on.doc",
                    modifier = Modifier.weight(1f),
                    onClick = { platform.copyToClipboard("Diagnostic Report", report) },
                )
                OledPrimaryButton(
                    text = "Share Text",
                    iconKey = "action_share",
                    fallbackSymbol = "square.and.arrow.up",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, report)
                        }
                        platform.startActivityIntent(Intent.createChooser(send, "Share Diagnostic Report"))
                    },
                )
            }
        }
    }

    if (showLogModal) {
        var severity by remember { mutableStateOf(DiagnosticSeverity.INFO) }
        var component by remember { mutableStateOf("ManualTest") }
        var message by remember { mutableStateOf("") }
        var detailKey by remember { mutableStateOf("source") }
        var detailVal by remember { mutableStateOf("ui_diagnostics") }

        OledModalDialog("Log Manual Diagnostic Event", onDismiss = { showLogModal = false }) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DiagnosticSeverity.entries.forEach { sev ->
                    OledPillChip(sev.name, severity == sev, { severity = sev })
                }
            }
            OledTextField(component, { component = it }, "Component")
            OledTextField(message, { message = it }, "Message")
            OledTextField(detailKey, { detailKey = it }, "Detail Key (optional)")
            OledTextField(detailVal, { detailVal = it }, "Detail Value (optional)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showLogModal = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Emit Log",
                    enabled = component.isNotBlank() && message.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val details = if (detailKey.isNotBlank()) mapOf(detailKey.trim() to detailVal.trim()) else emptyMap()
                        system.diagnostics.log(severity, component.trim(), message.trim(), details)
                        showLogModal = false
                        navigator.showMessage("Logged diagnostic event")
                    },
                )
            }
        }
    }
}

@Composable
private fun DiagnosticEventRow(event: DiagnosticEvent, timeFmt: SimpleDateFormat) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val sevColor = when (event.severity) {
        DiagnosticSeverity.INFO -> palette.accent
        DiagnosticSeverity.WARN -> palette.warning
        DiagnosticSeverity.ERROR -> palette.error
    }
    OledCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OledStatusBadge(event.severity.name, sevColor)
                Text(event.component, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
            }
            Text(timeFmt.format(Date(event.timestampEpochMs)), style = metrics.monoTextStyle, color = palette.textSecondary)
        }
        Spacer(Modifier.height(4.dp))
        Text(event.message, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
        if (event.details.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = event.details.entries.joinToString(" · ") { "${it.key}=${it.value}" },
                style = metrics.monoTextStyle,
                color = palette.textSecondary,
            )
        }
    }
}

@Composable
private fun UiEngineSubSection(
    configRepository: UiConfigRepository,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val config = LocalUiConfig.current

    var editingColorField by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingIconKey by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(metrics.containerPadding),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
    ) {
        // Quick JSON Controls
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledPrimaryButton(
                    text = "Open JSON Editor",
                    iconKey = "action_terminal",
                    fallbackSymbol = "terminal",
                    modifier = Modifier.weight(1f),
                    onClick = { navigator.openSubRoute(SubRoute.JsonConfigEditor) },
                )
                OledOutlinedButton(
                    text = "Reset Default",
                    iconKey = "action_refresh",
                    fallbackSymbol = "arrow.clockwise",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        configRepository.resetToDefault()
                        navigator.showMessage("Reset UI config to OLED defaults")
                    },
                )
            }
        }

        // 0. Curated 1-Tap Presets + Live Mini Preview
        item {
            OledCard(borderColor = palette.accent.copy(alpha = 0.7f)) {
                OledSectionHeader("Live Preview & 1-Tap Presets")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("YanNFC Multi Tool", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text("UID: 91920BB3 · OLED", style = metrics.monoTextStyle, color = palette.textSecondary)
                    }
                    OledStatusBadge("READY", palette.accent)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UiConfigPresets.ALL.forEach { preset ->
                        OledPillChip(
                            label = preset.title,
                            selected = config.theme.accent.equals(preset.config.theme.accent, ignoreCase = true) &&
                                config.navigation.startTab == preset.config.navigation.startTab,
                            onClick = {
                                configRepository.update { preset.config }
                                navigator.showMessage("Applied preset '${preset.title}'")
                            },
                        )
                    }
                }
            }
        }

        // 0b. Feedback & E-Money Defaults
        item {
            OledCard {
                OledSectionHeader("Feedback & E-Money Preferences")
                Spacer(Modifier.height(6.dp))
                OledSwitchRow("Tactile Haptic Feedback", config.feedback.hapticsEnabled) { en ->
                    configRepository.update { it.copy(feedback = it.feedback.copy(hapticsEnabled = en)) }
                }
                OledSwitchRow("Short Audio Tone Cues", config.feedback.soundEnabled) { en ->
                    configRepository.update { it.copy(feedback = it.feedback.copy(soundEnabled = en)) }
                }
                OledSwitchRow("Auto-Route E-Money Taps to Hub", config.eMoney.autoRouteOnNfcTap) { en ->
                    configRepository.update { it.copy(eMoney = it.eMoney.copy(autoRouteOnNfcTap = en)) }
                }
            }
        }

        // 1. Colors
        item {
            OledCard {
                OledSectionHeader("Colors & Accent")
                Spacer(Modifier.height(8.dp))
                Text("Accent Presets", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "#00E676" to "Signal Green",
                        "#0A84FF" to "Electric Blue",
                        "#FF9F0A" to "Amber",
                        "#FF375F" to "Crimson",
                        "#BF5AF2" to "Violet",
                        "#FFFFFF" to "Pure White",
                    ).forEach { (hex, label) ->
                        OledPillChip(
                            label = label,
                            selected = config.theme.accent.equals(hex, ignoreCase = true),
                            semanticColor = parseHexColorOrDefault(hex, palette.accent),
                            onClick = {
                                configRepository.update { it.copy(theme = it.theme.copy(accent = hex)) }
                            },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val colorEntries = listOf(
                    "background" to config.theme.background,
                    "surface" to config.theme.surface,
                    "outline" to config.theme.outline,
                    "textPrimary" to config.theme.textPrimary,
                    "textSecondary" to config.theme.textSecondary,
                    "accent" to config.theme.accent,
                    "error" to config.theme.error,
                    "warning" to config.theme.warning,
                )
                colorEntries.forEach { (field, hex) ->
                    ColorFieldRow(
                        label = field,
                        hex = hex,
                        onClick = { editingColorField = field to hex },
                    )
                }
            }
        }

        // 2. Typography
        item {
            OledCard {
                OledSectionHeader("Typography")
                Spacer(Modifier.height(8.dp))
                Text("Sans Family", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Inter", "SF Pro", "System", "Serif").forEach { font ->
                        OledPillChip(font, config.typography.sansFont == font, {
                            configRepository.update { it.copy(typography = it.typography.copy(sansFont = font)) }
                        })
                    }
                }
                Text("Mono Family", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("JetBrains Mono", "SF Mono", "Monospace").forEach { font ->
                        OledPillChip(font, config.typography.monoFont == font, {
                            configRepository.update { it.copy(typography = it.typography.copy(monoFont = font)) }
                        })
                    }
                }

                OledSliderRow(
                    label = "Text Scale (${String.format(Locale.US, "%.2fx", config.typography.textScale)})",
                    value = config.typography.textScale,
                    range = 0.8f..1.5f,
                    onValueChange = { v ->
                        val rounded = (v * 20f).roundToInt() / 20f
                        configRepository.update { it.copy(typography = it.typography.copy(textScale = rounded)) }
                    },
                )
                OledSliderRow(
                    label = "Mono Scale (${String.format(Locale.US, "%.2fx", config.typography.monoScale)})",
                    value = config.typography.monoScale,
                    range = 0.8f..1.5f,
                    onValueChange = { v ->
                        val rounded = (v * 20f).roundToInt() / 20f
                        configRepository.update { it.copy(typography = it.typography.copy(monoScale = rounded)) }
                    },
                )
                OledSliderRow(
                    label = "Dump Font Size (${config.typography.monoDumpFontSizeSp.roundToInt()}sp)",
                    value = config.typography.monoDumpFontSizeSp,
                    range = 9f..18f,
                    onValueChange = { v ->
                        configRepository.update { it.copy(typography = it.typography.copy(monoDumpFontSizeSp = v.roundToInt().toFloat())) }
                    },
                )
                OledSliderRow(
                    label = "Letter Spacing (${String.format(Locale.US, "%.1fsp", config.typography.letterSpacingSp)})",
                    value = config.typography.letterSpacingSp,
                    range = -0.5f..2.0f,
                    onValueChange = { v ->
                        val rounded = (v * 10f).roundToInt() / 10f
                        configRepository.update { it.copy(typography = it.typography.copy(letterSpacingSp = rounded)) }
                    },
                )
            }
        }

        // 3. Layout & Density
        item {
            OledCard {
                OledSectionHeader("Layout & Density")
                Spacer(Modifier.height(8.dp))
                Text("Content Density", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("compact", "comfortable", "spacious").forEach { d ->
                        OledPillChip(d, config.geometry.contentDensity == d, {
                            configRepository.update { it.copy(geometry = it.geometry.copy(contentDensity = d)) }
                        })
                    }
                }

                Text("Vault Preview Limit", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(2, 4, 6, 8).forEach { limit ->
                        OledPillChip("$limit cards", config.layouts.vaultPreviewLimit == limit, {
                            configRepository.update { it.copy(layouts = it.layouts.copy(vaultPreviewLimit = limit)) }
                        })
                    }
                }

                Text("Vault Preview Layout", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UiConfig.VALID_LAYOUT_MODES.forEach { mode ->
                        OledPillChip(mode, config.layouts.vaultPreviewMode == mode, {
                            configRepository.update { it.copy(layouts = it.layouts.copy(vaultPreviewMode = mode)) }
                        })
                    }
                }

                Text("Full Vault Default Layout", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UiConfig.VALID_LAYOUT_MODES.forEach { mode ->
                        OledPillChip(mode, config.layouts.vaultFullPageMode == mode, {
                            configRepository.update { it.copy(layouts = it.layouts.copy(vaultFullPageMode = mode)) }
                        })
                    }
                }

                Text("Emulation Slots / Row", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(1, 2, 4).forEach { cols ->
                        OledPillChip("$cols col", config.layouts.emulationSlotsPerRow == cols, {
                            configRepository.update { it.copy(layouts = it.layouts.copy(emulationSlotsPerRow = cols)) }
                        })
                    }
                }

                Text("Scan History Limit", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(5, 10, 20, 50).forEach { limit ->
                        OledPillChip("$limit items", config.layouts.scanHistoryLimit == limit, {
                            configRepository.update { it.copy(layouts = it.layouts.copy(scanHistoryLimit = limit)) }
                        })
                    }
                }
            }
        }

        // 4. Geometry & Component Scale
        item {
            OledCard {
                OledSectionHeader("Geometry & Component Scale")
                OledSliderRow(
                    label = "Button Scale (${String.format(Locale.US, "%.2fx", config.geometry.buttonScale)})",
                    value = config.geometry.buttonScale,
                    range = 0.8f..1.35f,
                    onValueChange = { v ->
                        val r = (v * 20f).roundToInt() / 20f
                        configRepository.update { it.copy(geometry = it.geometry.copy(buttonScale = r)) }
                    },
                )
                OledSliderRow(
                    label = "Corner Radius (${config.geometry.cornerRadiusDp.roundToInt()}dp)",
                    value = config.geometry.cornerRadiusDp,
                    range = 0f..20f,
                    onValueChange = { v ->
                        configRepository.update { it.copy(geometry = it.geometry.copy(cornerRadiusDp = v.roundToInt().toFloat())) }
                    },
                )
                OledSliderRow(
                    label = "Outline Width (${String.format(Locale.US, "%.1fdp", config.geometry.outlineWidthDp)})",
                    value = config.geometry.outlineWidthDp,
                    range = 0.5f..2.0f,
                    onValueChange = { v ->
                        val r = (v * 4f).roundToInt() / 4f
                        configRepository.update { it.copy(geometry = it.geometry.copy(outlineWidthDp = r)) }
                    },
                )
                OledSliderRow(
                    label = "Container Padding (${config.geometry.containerPaddingDp.roundToInt()}dp)",
                    value = config.geometry.containerPaddingDp,
                    range = 8f..24f,
                    onValueChange = { v ->
                        configRepository.update { it.copy(geometry = it.geometry.copy(containerPaddingDp = v.roundToInt().toFloat())) }
                    },
                )
            }
        }

        // 5. Navigation & Positioning
        item {
            OledCard {
                OledSectionHeader("Navigation & Positioning")
                Spacer(Modifier.height(6.dp))
                OledSwitchRow("Show Bottom Tab Labels", config.navigation.showLabels) { show ->
                    configRepository.update { it.copy(navigation = it.navigation.copy(showLabels = show)) }
                }
                OledSwitchRow("Auto-Hide 6-Tab Labels on Large Text", config.navigation.compactNavAutoHideLabels) { auto ->
                    configRepository.update { it.copy(navigation = it.navigation.copy(compactNavAutoHideLabels = auto)) }
                }
                Text("Default Start Tab", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UiConfig.KNOWN_TABS.forEach { tab ->
                        OledPillChip(tab.uppercase(), config.navigation.startTab == tab, {
                            configRepository.update { it.copy(navigation = it.navigation.copy(startTab = tab)) }
                        })
                    }
                }
                Text("Header Title Alignment", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("left", "center").forEach { align ->
                        OledPillChip(align.uppercase(), config.navigation.headerAlignment == align, {
                            configRepository.update { it.copy(navigation = it.navigation.copy(headerAlignment = align)) }
                        })
                    }
                }
                OledDivider()
                Spacer(Modifier.height(8.dp))
                Text("Tab Order & Visibility", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Spacer(Modifier.height(6.dp))
                config.navigation.order.forEachIndexed { idx, tabId ->
                    val visible = tabId !in config.navigation.hiddenTabs
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SfIcon("tab_$tabId", null, palette.textPrimary, fallbackSymbol = "gearshape")
                            Text(tabId.uppercase(), style = metrics.monoTextStyle, color = palette.textPrimary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (idx > 0) {
                                OledIconButton("up", "Move up", fallbackSymbol = "chevron.up", onClick = {
                                    val list = config.navigation.order.toMutableList()
                                    val tmp = list[idx - 1]
                                    list[idx - 1] = list[idx]
                                    list[idx] = tmp
                                    configRepository.update { it.copy(navigation = it.navigation.copy(order = list)) }
                                })
                            }
                            if (idx < config.navigation.order.lastIndex) {
                                OledIconButton("down", "Move down", fallbackSymbol = "chevron.down", onClick = {
                                    val list = config.navigation.order.toMutableList()
                                    val tmp = list[idx + 1]
                                    list[idx + 1] = list[idx]
                                    list[idx] = tmp
                                    configRepository.update { it.copy(navigation = it.navigation.copy(order = list)) }
                                })
                            }
                            if (tabId == "system") {
                                OledStatusBadge("LOCKED", palette.textSecondary)
                            } else {
                                OledPillChip(
                                    label = if (visible) "Visible" else "Hidden",
                                    selected = visible,
                                    onClick = {
                                        val hidden = config.navigation.hiddenTabs.toMutableSet()
                                        if (visible) hidden.add(tabId) else hidden.remove(tabId)
                                        configRepository.update { it.copy(navigation = it.navigation.copy(hiddenTabs = hidden.toList())) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Icon Mapping
        item {
            OledCard {
                OledSectionHeader("SF-Style Icon Key Mapping (${config.icons.size})")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tap any iconKey to reassign its geometric outline symbol live across the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(8.dp))
                config.icons.entries.forEach { (key, symbol) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingIconKey = key }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SfIcon(key, null, palette.accent, size = 18.dp, fallbackSymbol = symbol)
                            Text(key, style = metrics.monoTextStyle, color = palette.textPrimary)
                        }
                        Text(symbol, style = metrics.monoTextStyle, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OledDivider()
                }
            }
        }
    }

    editingColorField?.let { (field, currentHex) ->
        var hexInput by remember(field) { mutableStateOf(currentHex) }
        var hexErr by remember { mutableStateOf<String?>(null) }
        OledModalDialog("Edit theme.$field", onDismiss = { editingColorField = null }) {
            OledTextField(hexInput, { hexInput = it.uppercase(); hexErr = null }, "Hex Color (#RRGGBB or #AARRGGBB)", monospace = true)
            if (hexErr != null) {
                Text(hexErr!!, style = MaterialTheme.typography.bodySmall, color = palette.error)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { editingColorField = null }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Apply",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (!UiConfigValidator.isValidHexColor(hexInput)) {
                            hexErr = "Invalid hex color format"
                            return@OledPrimaryButton
                        }
                        val clean = hexInput.trim()
                        configRepository.update { cfg ->
                            val t = cfg.theme
                            val next = when (field) {
                                "background" -> t.copy(background = clean)
                                "surface" -> t.copy(surface = clean)
                                "outline" -> t.copy(outline = clean)
                                "textPrimary" -> t.copy(textPrimary = clean)
                                "textSecondary" -> t.copy(textSecondary = clean)
                                "accent" -> t.copy(accent = clean)
                                "error" -> t.copy(error = clean)
                                "warning" -> t.copy(warning = clean)
                                else -> t
                            }
                            cfg.copy(theme = next)
                        }
                        editingColorField = null
                    },
                )
            }
        }
    }

    editingIconKey?.let { key ->
        val currentSymbol = config.icons[key].orEmpty()
        OledModalDialog("Pick Icon for '$key'", subtitle = "Current: $currentSymbol", onDismiss = { editingIconKey = null }) {
            SfIconRegistry.symbolNames.chunked(3).forEach { rowSymbols ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowSymbols.forEach { sym ->
                        val selected = sym == currentSymbol
                        val shape = RoundedCornerShape(8.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(if (selected) palette.accent.copy(alpha = 0.12f) else palette.background)
                                .border(metrics.outlineWidth, if (selected) palette.accent else palette.outline, shape)
                                .clickable {
                                    configRepository.update { cfg ->
                                        val nextIcons = cfg.icons.toMutableMap().apply { put(key, sym) }
                                        cfg.copy(icons = nextIcons)
                                    }
                                    editingIconKey = null
                                }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SfSymbolIcon(
                                symbolName = sym,
                                contentDescription = sym,
                                tint = if (selected) palette.accent else palette.textPrimary,
                            )
                            Text(
                                text = sym,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.accent else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(3 - rowSymbols.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ColorFieldRow(
    label: String,
    hex: String,
    onClick: () -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val preview = parseHexColorOrDefault(hex, palette.outline)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hex, style = metrics.monoTextStyle, color = palette.textSecondary)
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(preview)
                    .border(1.dp, palette.outline, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun OledSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val palette = LocalOledPalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = palette.accent,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.outline,
            ),
        )
    }
}

@Composable
fun JsonConfigEditorScreen(
    configRepository: UiConfigRepository,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var jsonText by remember { mutableStateOf(configRepository.exportRawJson()) }
    var validationResult by remember { mutableStateOf<UiConfigValidationResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "ui_config.json Editor",
            subtitle = "Live Schema Validation & Import/Export",
            onBack = { navigator.popSubRoute() },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledPrimaryButton(
                    text = "Apply",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val res = configRepository.applyRawJson(jsonText)
                        validationResult = res
                        if (res.isValid) {
                            jsonText = configRepository.exportRawJson()
                            navigator.showMessage("Applied ui_config.json")
                        } else {
                            navigator.showMessage("Validation failed (${res.errors.size} error(s))", isError = true)
                        }
                    },
                )
                OledOutlinedButton(
                    text = "Validate Schema",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val res = UiConfigValidator.validate(jsonText, SfIconRegistry.allSymbols.keys)
                        validationResult = res
                        if (res.isValid) {
                            navigator.showMessage("Schema valid")
                        } else {
                            navigator.showMessage("Invalid schema", isError = true)
                        }
                    },
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton(
                    text = "Copy JSON",
                    iconKey = "action_copy",
                    fallbackSymbol = "doc.on.doc",
                    modifier = Modifier.weight(1f),
                    onClick = { platform.copyToClipboard("ui_config.json", jsonText) },
                )
                OledOutlinedButton(
                    text = "Export JSON",
                    iconKey = "action_export",
                    fallbackSymbol = "square.and.arrow.up",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        platform.createDocument("ui_config.json", "application/json") { uri ->
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        context.contentResolver.openOutputStream(uri)?.use { out ->
                                            out.write(jsonText.toByteArray(Charsets.UTF_8))
                                        } ?: error("Cannot open output stream")
                                    }
                                }.onSuccess {
                                    navigator.showMessage("Exported ui_config.json")
                                }.onFailure { err ->
                                    navigator.showMessage("Export failed: ${err.message}", isError = true)
                                }
                            }
                        }
                    },
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton(
                    text = "Import JSON",
                    iconKey = "action_import",
                    fallbackSymbol = "square.and.arrow.down",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        platform.openDocument { uri ->
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        context.contentResolver.openInputStream(uri)?.use { inp ->
                                            inp.readBytes().toString(Charsets.UTF_8)
                                        } ?: error("Cannot read file")
                                    }
                                }.onSuccess { loaded ->
                                    jsonText = loaded
                                    val res = UiConfigValidator.validate(loaded, SfIconRegistry.allSymbols.keys)
                                    validationResult = res
                                    navigator.showMessage(
                                        if (res.isValid) "Loaded JSON — tap Apply to activate" else "Loaded JSON with validation errors",
                                        isError = !res.isValid,
                                    )
                                }.onFailure { err ->
                                    navigator.showMessage("Import failed: ${err.message}", isError = true)
                                }
                            }
                        }
                    },
                )
                OledDangerButton(
                    text = "Reset Default",
                    iconKey = "action_refresh",
                    fallbackSymbol = "arrow.clockwise",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        configRepository.resetToDefault()
                        jsonText = configRepository.exportRawJson()
                        validationResult = null
                        navigator.showMessage("Reset ui_config.json to defaults")
                    },
                )
            }

            validationResult?.let { res ->
                OledCard(borderColor = if (res.isValid) palette.accent else palette.error) {
                    Text(
                        text = if (res.isValid) "Schema Validation: OK" else "Schema Validation: FAILED",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (res.isValid) palette.accent else palette.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                    res.errors.forEach { err ->
                        Text("• ERROR: $err", style = MaterialTheme.typography.bodySmall, color = palette.error)
                    }
                    res.warnings.forEach { warn ->
                        Text("• WARN: $warn", style = MaterialTheme.typography.bodySmall, color = palette.warning)
                    }
                }
            }

            OledTextField(
                value = jsonText,
                onValueChange = { jsonText = it },
                label = "ui_config.json",
                monospace = true,
                singleLine = false,
                minLines = 18,
                maxLines = 40,
            )
        }
    }
}

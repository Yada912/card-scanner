package io.github.yada912.cardscanner.ui.screens.emoney

import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.EMoneyAnalytics
import io.github.yada912.cardscanner.model.EMoneyEvent
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneySessionState
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.preferredRefillPackage
import io.github.yada912.cardscanner.model.validation.CardSignatureMatch
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.model.validation.SignatureMatchLevel
import io.github.yada912.cardscanner.model.withPreferredRefillPackage
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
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
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EMoneyTabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val uiConfig = LocalUiConfig.current
    val scope = rememberCoroutineScope()

    val sessionState by system.eMoney.sessionState.collectAsStateWithLifecycle()
    val lastCheckedCard by system.eMoney.lastCheckedCard.collectAsStateWithLifecycle()
    val lastMatches by system.eMoney.lastSignatureMatches.collectAsStateWithLifecycle()
    val savedEMoneyCards by remember(system) {
        system.eMoney.observeEMoneyCards()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val allSnapshots by remember(system) {
        system.eMoney.observeBalanceHistory(null, limit = 200)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var continuousMode by rememberSaveable { mutableStateOf(true) }
    var autoSave by rememberSaveable { mutableStateOf(true) }
    var revealFullCardNo by rememberSaveable { mutableStateOf(false) }
    var showTranscript by rememberSaveable { mutableStateOf(false) }
    var showLimits by rememberSaveable { mutableStateOf(false) }
    var showProbeReport by rememberSaveable { mutableStateOf(false) }

    var statusText by remember { mutableStateOf("Tap an e-money or transit card to check its public balance") }
    var statusIsError by remember { mutableStateOf(false) }
    var lastProbeReportJson by remember { mutableStateOf<String?>(null) }

    var showLabelModal by remember { mutableStateOf(false) }
    var showThresholdModal by remember { mutableStateOf(false) }
    var editingSnapshot by remember { mutableStateOf<EMoneySnapshot?>(null) }
    var receiptPreview by remember { mutableStateOf<String?>(null) }
    var expensePreview by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(navigator.selectedEMoneyCardId) {
        val pre = navigator.selectedEMoneyCardId
        if (pre != null) {
            selectedCardId = pre
            navigator.selectedEMoneyCardId = null
        }
    }

    LaunchedEffect(system) {
        system.eMoney.events.collect { event ->
            when (event) {
                is EMoneyEvent.CardDetected -> {
                    statusIsError = false
                    lastProbeReportJson = null
                    statusText = "Card detected: ${event.uidHex ?: "No UID"} (${event.technologies.joinToString { it.name }})"
                }
                is EMoneyEvent.BalanceReadSuccess -> {
                    statusIsError = false
                    lastProbeReportJson = null
                    selectedCardId = event.card.id
                    val em = event.card.eMoney
                    val balStr = if (em != null) EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode) else ""
                    statusText = "Read '${event.card.name}': $balStr (${event.durationMs}ms)"
                }
                is EMoneyEvent.NotAnEMoneyCard -> {
                    statusIsError = true
                    statusText = event.reason
                    lastProbeReportJson = event.probeReportJson
                }
                is EMoneyEvent.ReadFailed -> {
                    statusIsError = true
                    statusText = "Read failed (${event.error.code}): ${event.error.message}"
                }
            }
        }
    }

    val portfolio = remember(savedEMoneyCards, allSnapshots) {
        EMoneyAnalytics.summarize(savedEMoneyCards, allSnapshots)
    }

    val activeCard: NfcCard? = remember(selectedCardId, lastCheckedCard, savedEMoneyCards) {
        when {
            selectedCardId != null -> savedEMoneyCards.firstOrNull { it.id == selectedCardId }
                ?: lastCheckedCard?.takeIf { it.id == selectedCardId }
            lastCheckedCard?.eMoney != null -> lastCheckedCard
            else -> savedEMoneyCards.firstOrNull()
        }
    }

    val activeSigKey = remember(activeCard) {
        activeCard?.let { CardSignatureMatcher.computeSignatureKey(it) }
    }
    val historySnapshots by remember(activeSigKey) {
        system.eMoney.observeBalanceHistory(activeSigKey, limit = 30)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val isReading = sessionState == EMoneySessionState.ARMED_WAITING_FOR_CARD ||
        sessionState == EMoneySessionState.READING_CARD
    val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "E-Money Hub",
            subtitle = "Read-Only Balance & Refill Launcher",
            trailing = {
                OledStatusBadge(
                    text = "READ-ONLY",
                    color = palette.accent,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            // 0. Portfolio Summary & 30-day Rollup
            if (portfolio.cardCount > 0) {
                item {
                    OledCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OledSectionHeader("Portfolio (${portfolio.cardCount} card(s))", modifier = Modifier.weight(1f))
                            if (portfolio.lowBalanceCardCount > 0) {
                                OledStatusBadge("${portfolio.lowBalanceCardCount} LOW", palette.warning)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        portfolio.totalBalancesByCurrency.forEach { (cur, total) ->
                            val topUp = portfolio.topUp30dByCurrency[cur] ?: 0L
                            val spend = portfolio.spend30dByCurrency[cur] ?: 0L
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = EMoneyTopUpRegistry.formatBalance(total, cur),
                                    style = metrics.monoTextStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                    color = palette.textPrimary,
                                )
                                Text(
                                    text = "30d: +${EMoneyTopUpRegistry.formatBalance(topUp, cur)} / -${EMoneyTopUpRegistry.formatBalance(spend, cur)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OledPillChip(
                                label = "Export CSV",
                                selected = false,
                                iconKey = "action_export",
                                fallbackSymbol = "square.and.arrow.up",
                                onClick = {
                                    scope.launch {
                                        system.eMoney.exportExpensesCsv(null)
                                            .onSuccess { expensePreview = "E-Money Logbook (CSV)" to it }
                                    }
                                },
                            )
                            OledPillChip(
                                label = "Export Markdown",
                                selected = false,
                                iconKey = "action_receipt",
                                fallbackSymbol = "doc.text",
                                onClick = {
                                    scope.launch {
                                        system.eMoney.exportExpensesMarkdown(null)
                                            .onSuccess { expensePreview = "E-Money Logbook (Markdown)" to it }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // 1. Tap-to-Check Hero Card
            item {
                OledCard(borderColor = if (isReading) palette.accent else palette.outline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader("Balance Reader", modifier = Modifier.weight(1f))
                        OledStatusBadge(
                            text = sessionState.name,
                            color = when (sessionState) {
                                EMoneySessionState.ARMED_WAITING_FOR_CARD,
                                EMoneySessionState.READING_CARD,
                                -> palette.accent
                                EMoneySessionState.ERROR -> palette.error
                                EMoneySessionState.IDLE -> palette.textSecondary
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        EMoneyHeroRing(active = isReading, accentColor = palette.accent, idleColor = palette.outline)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) palette.warning else if (isReading) palette.accent else palette.textSecondary,
                    )
                    lastProbeReportJson?.let { probeJson ->
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OledPillChip(
                                label = if (showProbeReport) "Hide Probe" else "Probe Report",
                                selected = showProbeReport,
                                iconKey = "action_terminal",
                                fallbackSymbol = "terminal",
                                onClick = { showProbeReport = !showProbeReport },
                            )
                            OledPillChip(
                                label = "Copy Probe JSON",
                                selected = false,
                                iconKey = "action_copy",
                                fallbackSymbol = "doc.on.doc",
                                onClick = { platform.copyToClipboard("E-Money Probe JSON", probeJson) },
                            )
                        }
                        if (showProbeReport) {
                            Spacer(Modifier.height(8.dp))
                            OledMonospaceBox(probeJson, maxHeight = 180.dp)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OledSwitchRow("Continuous Mode", continuousMode) { continuousMode = it }
                    OledSwitchRow("Auto-save snapshot to Vault", autoSave) { autoSave = it }
                    Spacer(Modifier.height(10.dp))
                    if (isReading) {
                        OledOutlinedButton(
                            text = "Stop Checking",
                            iconKey = "action_stop",
                            fallbackSymbol = "stop.circle",
                            tint = palette.accent,
                            borderColor = palette.accent,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { scope.launch { system.eMoney.stopBalanceCheck() } },
                        )
                    } else {
                        OledPrimaryButton(
                            text = "Check E-Money Balance",
                            iconKey = "tab_emoney",
                            fallbackSymbol = "banknote",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    system.eMoney.startBalanceCheck(continuous = continuousMode, autoSaveToVault = autoSave)
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                    }
                }
            }

            // 2. Saved E-Money Cards Strip
            if (savedEMoneyCards.isNotEmpty()) {
                item {
                    OledSectionHeader("Saved E-Money Cards (${savedEMoneyCards.size})")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        savedEMoneyCards.forEach { card ->
                            val em = card.eMoney
                            val selected = activeCard?.id == card.id
                            val balShort = em?.let { EMoneyTopUpRegistry.formatBalance(it.balanceMinorUnits, it.currencyCode) }.orEmpty()
                            OledPillChip(
                                label = "${card.name} · $balShort",
                                selected = selected,
                                iconKey = "tab_emoney",
                                fallbackSymbol = "banknote",
                                onClick = { selectedCardId = card.id },
                            )
                        }
                    }
                }
            }

            // 3. Signature Match Banner (if recognized against Vault labels)
            if (lastMatches.isNotEmpty()) {
                item {
                    SignatureMatchBanner(
                        matches = lastMatches,
                        onOpenCard = { cardId -> navigator.openSubRoute(SubRoute.CardDetail(cardId)) },
                    )
                }
            }

            // 4. Active Balance Showcase Card
            if (activeCard?.eMoney != null) {
                val card = activeCard
                val em = card.eMoney!!
                val latestSnap = historySnapshots.firstOrNull()
                val isEmvMeta = em.issuer == EMoneyIssuer.EMV_BANK_CARD
                val isLow = !isEmvMeta && em.lowBalanceThresholdMinorUnits != null &&
                    em.balanceMinorUnits <= em.lowBalanceThresholdMinorUnits!!

                item {
                    OledCard(borderColor = if (isLow) palette.warning else palette.accent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${em.issuer.displayName}${em.cardGeneration?.let { " · $it" } ?: ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                )
                            }
                            if (!isEmvMeta && latestSnap?.deltaMinorUnits != null && latestSnap.deltaMinorUnits != 0L) {
                                val deltaColor = if (latestSnap.deltaMinorUnits!! > 0) palette.accent else palette.warning
                                OledStatusBadge(
                                    text = EMoneyTopUpRegistry.formatDelta(latestSnap.deltaMinorUnits!!, em.currencyCode),
                                    color = deltaColor,
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode),
                            style = metrics.monoTextStyle.copy(fontSize = if (isEmvMeta) 20.sp else 30.sp, fontWeight = FontWeight.Bold),
                            color = if (isLow) palette.warning else palette.textPrimary,
                        )
                        em.notes?.takeIf { it.isNotBlank() }?.let { note ->
                            Spacer(Modifier.height(4.dp))
                            Text(note, style = MaterialTheme.typography.bodySmall, color = palette.warning)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Last checked ${timeFmt.format(Date(em.lastCheckedEpochMs))} (snapshot only)",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )

                        if (isLow) {
                            Spacer(Modifier.height(8.dp))
                            val threshStr = EMoneyTopUpRegistry.formatBalance(em.lowBalanceThresholdMinorUnits!!, em.currencyCode)
                            OledStatusBadge("LOW BALANCE ALERT (<= $threshStr)", palette.warning)
                        }

                        if (!em.cardNumber.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            OledDivider()
                            Spacer(Modifier.height(8.dp))
                            val displayNo = if (revealFullCardNo || isEmvMeta) em.cardNumber!! else EMoneyTopUpRegistry.maskCardNumber(em.cardNumber!!)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("CARD NUMBER", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                    Text(displayNo, style = metrics.monoTextStyle, color = palette.textPrimary)
                                }
                                if (!isEmvMeta) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OledPillChip(if (revealFullCardNo) "Hide" else "Reveal", revealFullCardNo, { revealFullCardNo = !revealFullCardNo })
                                        OledPillChip("Copy", false, iconKey = "action_copy", fallbackSymbol = "doc.on.doc", onClick = {
                                            platform.copyToClipboard("Card Number", em.cardNumber!!)
                                        })
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OledOutlinedButton("Label Card", iconKey = "status_signature", fallbackSymbol = "tag", onClick = { showLabelModal = true })
                            if (!isEmvMeta) {
                                OledOutlinedButton("Low Alert", iconKey = "status_low_balance", fallbackSymbol = "bell", onClick = { showThresholdModal = true })
                                OledOutlinedButton("Receipt", iconKey = "action_receipt", fallbackSymbol = "doc.text", onClick = {
                                    scope.launch {
                                        system.eMoney.exportBalanceReceiptText(card.id, includeFullCardNumber = false)
                                            .onSuccess { receiptPreview = it }
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                })
                            }
                            OledOutlinedButton("APDU Log", iconKey = "action_terminal", fallbackSymbol = "terminal", onClick = { showTranscript = !showTranscript })
                        }

                        if (showTranscript && em.readOnlyTranscript.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            val text = em.readOnlyTranscript.joinToString("\n\n") { ex ->
                                "${ex.label ?: "APDU"} (${ex.durationMs}ms)\n> ${ex.commandHex}\n< ${ex.responseHex} [SW=${ex.statusWord}]"
                            }
                            OledMonospaceBox(text, maxHeight = 180.dp)
                        }
                    }
                }

                // 5. Smart Refill App Launcher
                if (!isEmvMeta) {
                    item {
                        val preferredPkg = card.preferredRefillPackage()
                        val resolvedApps = remember(em.issuer, preferredPkg, uiConfig.eMoney.customTopUpPackages) {
                            system.eMoney.resolveTopUpApps(
                                issuer = em.issuer,
                                preferredPackage = preferredPkg,
                                customPackages = uiConfig.eMoney.customTopUpPackages,
                            )
                        }
                        OledCard {
                            OledSectionHeader("Suggested Refill Apps (${em.issuer.displayName})")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap a row to copy card # & launch app. Tap Pin to keep your favorite app on top.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                resolvedApps.forEach { app ->
                                    val isPinned = preferredPkg == app.info.packageName
                                    val rowShape = RoundedCornerShape((metrics.cornerRadius * 0.75f).coerceAtLeast(4.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(rowShape)
                                            .background(Color(0xFF080808))
                                            .border(
                                                metrics.outlineWidth,
                                                if (app.isInstalled) palette.accent.copy(alpha = 0.6f) else palette.outline,
                                                rowShape,
                                            )
                                            .clickable {
                                                if (!em.cardNumber.isNullOrBlank()) {
                                                    platform.copyToClipboard("Card Number", em.cardNumber!!)
                                                }
                                                platform.startActivityIntent(app.launchIntent ?: app.playStoreIntent)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(app.info.displayName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                            Text(app.info.category, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OledPillChip(
                                                label = if (isPinned) "Pinned" else "Pin",
                                                selected = isPinned,
                                                onClick = {
                                                    scope.launch {
                                                        val nextFields = card.customFields.withPreferredRefillPackage(
                                                            if (isPinned) null else app.info.packageName,
                                                        )
                                                        system.vault.updateMetadata(card.id, CardMetadataPatch(customFields = nextFields))
                                                            .onSuccess {
                                                                navigator.showMessage(
                                                                    if (isPinned) "Unpinned ${app.info.displayName}"
                                                                    else "Pinned ${app.info.displayName} as default refill app",
                                                                )
                                                            }
                                                    }
                                                },
                                            )
                                            OledStatusBadge(
                                                text = if (app.isInstalled) "COPY & OPEN" else "STORE",
                                                color = if (app.isInstalled) palette.accent else palette.textSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. On-Card Public Transaction History
                item {
                    OledCard {
                        OledSectionHeader("On-Card Transaction Log (${em.transactions.size})")
                        Spacer(Modifier.height(8.dp))
                        if (em.transactions.isEmpty()) {
                            Text(
                                text = if (em.issuer.supportsPublicTxLog) {
                                    "No public transaction records returned on the last tap."
                                } else {
                                    "${em.issuer.displayName} does not expose unauthenticated transaction logs on the chip."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                em.transactions.forEach { tx ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(tx.typeLabel, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                            tx.timestampText?.let {
                                                Text(it, style = metrics.monoTextStyle, color = palette.textSecondary)
                                            }
                                        }
                                        val amountStr = tx.amountMinorUnits?.let { EMoneyTopUpRegistry.formatDelta(it, em.currencyCode) }
                                            ?: tx.balanceAfterMinorUnits?.let { "Bal ${EMoneyTopUpRegistry.formatBalance(it, em.currencyCode)}" }
                                            ?: ""
                                        Text(amountStr, style = metrics.monoTextStyle, color = palette.textPrimary)
                                    }
                                    OledDivider()
                                }
                            }
                        }
                    }
                }

                // 7. Local Balance History & Interactive Sparkline
                if (!isEmvMeta) {
                    item {
                        OledCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OledSectionHeader("Local Balance History (${historySnapshots.size})", modifier = Modifier.weight(1f))
                                if (historySnapshots.isNotEmpty() && activeSigKey != null) {
                                    OledPillChip(
                                        label = "Clear",
                                        selected = false,
                                        semanticColor = palette.error,
                                        onClick = {
                                            scope.launch {
                                                system.eMoney.clearBalanceHistory(activeSigKey)
                                                navigator.showMessage("Cleared balance history for this card")
                                            }
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            if (historySnapshots.size >= 2) {
                                BalanceSparkline(
                                    snapshots = historySnapshots.reversed(),
                                    lineColor = palette.accent,
                                    gridColor = palette.outline,
                                    onSelectSnapshot = { editingSnapshot = it },
                                )
                                Text(
                                    text = "Tap any snapshot row below to add a category or note.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Spacer(Modifier.height(10.dp))
                            }
                            if (historySnapshots.isEmpty()) {
                                Text("No historical snapshots yet.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    historySnapshots.take(15).forEach { snap ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { editingSnapshot = snap }
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    EMoneyTopUpRegistry.formatBalance(snap.balanceMinorUnits, snap.currencyCode),
                                                    style = metrics.monoTextStyle,
                                                    color = palette.textPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    buildString {
                                                        append(timeFmt.format(Date(snap.timestampEpochMs)))
                                                        snap.category?.let { append(" · $it") }
                                                        snap.note?.let { append(" — $it") }
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary,
                                                )
                                            }
                                            snap.deltaMinorUnits?.takeIf { it != 0L }?.let { d ->
                                                OledStatusBadge(
                                                    text = EMoneyTopUpRegistry.formatDelta(d, snap.currencyCode),
                                                    color = if (d > 0) palette.accent else palette.warning,
                                                )
                                            }
                                        }
                                        OledDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 8. Collapsible Read-Only Hardware Boundaries Card
            item {
                OledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader("Read-Only Boundaries", modifier = Modifier.weight(1f))
                        OledPillChip(if (showLimits) "Hide" else "Info", showLimits, { showLimits = !showLimits })
                    }
                    if (showLimits) {
                        Spacer(Modifier.height(8.dp))
                        Text("• Strictly read-only: never sends credit, debit, write, or auth commands.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        Text("• Pending top-ups ('Update Saldo') require the official bank/transit app.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        Text("• EMV bank debit/credit cards (Visa/Mastercard/GPN) store balances server-side, not on the chip.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        Text("• E-money cards cannot be cloned or emulated via stock Android HCE.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        }
    }

    if (showLabelModal && activeCard != null) {
        var labelInput by remember(activeCard.id) { mutableStateOf(activeCard.name) }
        OledModalDialog("Label E-Money Card", subtitle = "Recognized automatically on future taps", onDismiss = { showLabelModal = false }) {
            OledTextField(labelInput, { labelInput = it }, "Custom Label (e.g. Commuter Wallet)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showLabelModal = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Save Label",
                    enabled = labelInput.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showLabelModal = false
                        scope.launch {
                            system.eMoney.labelEMoneyCard(activeCard.id, labelInput.trim())
                                .onSuccess { navigator.showMessage("Labeled as '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    if (showThresholdModal && activeCard?.eMoney != null) {
        var thresholdInput by remember(activeCard.id) {
            mutableStateOf(activeCard.eMoney?.lowBalanceThresholdMinorUnits?.toString() ?: "20000")
        }
        OledModalDialog("Low-Balance Alert Threshold", subtitle = "Currency: ${activeCard.eMoney!!.currencyCode}", onDismiss = { showThresholdModal = false }) {
            OledTextField(thresholdInput, { thresholdInput = it.filter(Char::isDigit) }, "Threshold amount (empty = disable)", monospace = true)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Disable", {
                    showThresholdModal = false
                    scope.launch {
                        system.eMoney.setLowBalanceThreshold(activeCard.id, null)
                        navigator.showMessage("Low-balance alert disabled")
                    }
                }, Modifier.weight(1f))
                OledPrimaryButton("Save", modifier = Modifier.weight(1f), onClick = {
                    showThresholdModal = false
                    val parsed = thresholdInput.toLongOrNull()
                    scope.launch {
                        system.eMoney.setLowBalanceThreshold(activeCard.id, parsed)
                            .onSuccess { navigator.showMessage("Low-balance alert updated") }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                })
            }
        }
    }

    editingSnapshot?.let { snap ->
        var cat by remember(snap.id) { mutableStateOf(snap.category.orEmpty()) }
        var note by remember(snap.id) { mutableStateOf(snap.note.orEmpty()) }
        OledModalDialog(
            title = "Snapshot Note & Category",
            subtitle = "${EMoneyTopUpRegistry.formatBalance(snap.balanceMinorUnits, snap.currencyCode)} · ${timeFmt.format(Date(snap.timestampEpochMs))}",
            onDismiss = { editingSnapshot = null },
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EMoneyAnalytics.STANDARD_CATEGORIES.forEach { c ->
                    OledPillChip(c, cat.equals(c, ignoreCase = true), { cat = if (cat == c) "" else c })
                }
            }
            OledTextField(note, { note = it }, "Memo (e.g. Tol Dalam Kota)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { editingSnapshot = null }, Modifier.weight(1f))
                OledPrimaryButton("Save", modifier = Modifier.weight(1f), onClick = {
                    editingSnapshot = null
                    scope.launch {
                        system.eMoney.updateSnapshotMeta(snap.id, note.ifBlank { null }, cat.ifBlank { null })
                            .onSuccess { navigator.showMessage("Updated snapshot tag") }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                })
            }
        }
    }

    receiptPreview?.let { text ->
        OledModalDialog("Balance Receipt Snapshot", onDismiss = { receiptPreview = null }) {
            OledMonospaceBox(text, maxHeight = 240.dp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Copy", iconKey = "action_copy", fallbackSymbol = "doc.on.doc", modifier = Modifier.weight(1f), onClick = {
                    platform.copyToClipboard("E-Money Receipt", text)
                })
                OledPrimaryButton("Share", iconKey = "action_share", fallbackSymbol = "square.and.arrow.up", modifier = Modifier.weight(1f), onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    platform.startActivityIntent(Intent.createChooser(send, "Share E-Money Receipt"))
                })
            }
        }
    }

    expensePreview?.let { (title, content) ->
        OledModalDialog(title, onDismiss = { expensePreview = null }) {
            OledMonospaceBox(content, maxHeight = 280.dp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Copy", iconKey = "action_copy", fallbackSymbol = "doc.on.doc", modifier = Modifier.weight(1f), onClick = {
                    platform.copyToClipboard(title, content)
                })
                OledPrimaryButton("Share", iconKey = "action_share", fallbackSymbol = "square.and.arrow.up", modifier = Modifier.weight(1f), onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, content)
                    }
                    platform.startActivityIntent(Intent.createChooser(send, title))
                })
            }
        }
    }
}

@Composable
fun SignatureMatchBanner(
    matches: List<CardSignatureMatch>,
    onOpenCard: (String) -> Unit,
    diffSummary: String? = null,
    onSaveAsSeparateCopy: (() -> Unit)? = null,
) {
    val top = matches.firstOrNull() ?: return
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    var showBreakdown by remember(top.matchedCardId, top.score) { mutableStateOf(false) }

    val borderColor = when (top.matchLevel) {
        SignatureMatchLevel.EXACT_CARD -> palette.accent
        SignatureMatchLevel.STRONG_SIGNATURE -> palette.warning
        SignatureMatchLevel.SIMILAR_SIGNATURE -> palette.outline
    }
    val headline = when (top.matchLevel) {
        SignatureMatchLevel.EXACT_CARD -> "Recognized: showing the same signatures as '${top.matchedCardName}'"
        SignatureMatchLevel.STRONG_SIGNATURE -> "Strong match: showing the same signatures as '${top.matchedCardName}'"
        SignatureMatchLevel.SIMILAR_SIGNATURE -> "Similar signatures to '${top.matchedCardName}'"
    }
    OledCard(borderColor = borderColor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SfIcon("status_signature", null, borderColor, size = 16.dp, fallbackSymbol = "tag")
                Text("SIGNATURE MATCH", style = MaterialTheme.typography.labelSmall, color = borderColor, fontWeight = FontWeight.SemiBold)
            }
            OledStatusBadge(
                text = "${top.score}% · ${if (showBreakdown) "▲" else "▼"}",
                color = borderColor,
                modifier = Modifier.clickable { showBreakdown = !showBreakdown },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(headline, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
        if (!diffSummary.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            OledStatusBadge(
                text = "DIFF: $diffSummary",
                color = if (diffSummary == "UNCHANGED") palette.textSecondary else palette.warning,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            top.matchedSignals.forEach { sig ->
                OledStatusBadge(sig, palette.textSecondary)
            }
        }
        if (showBreakdown && top.signalBreakdown.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OledDivider()
            Spacer(Modifier.height(6.dp))
            top.signalBreakdown.forEach { entry ->
                OledKeyValueRow(entry.signal, "+${entry.points} pts")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OledOutlinedButton(
                text = "Open '${top.matchedCardName}'",
                iconKey = "action_chevron_right",
                fallbackSymbol = "chevron.right",
                modifier = Modifier.weight(1f),
                onClick = { onOpenCard(top.matchedCardId) },
            )
            if (onSaveAsSeparateCopy != null) {
                OledOutlinedButton(
                    text = "Save Copy",
                    iconKey = "action_copy",
                    fallbackSymbol = "doc.on.doc",
                    onClick = onSaveAsSeparateCopy,
                )
            }
        }
    }
}

@Composable
private fun EMoneyHeroRing(
    active: Boolean,
    accentColor: Color,
    idleColor: Color,
) {
    val transition = rememberInfiniteTransition(label = "emoney_radar")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "emoneyPulse",
    )
    Box(modifier = Modifier.size(116.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f - 4f
            drawCircle(color = if (active) accentColor.copy(alpha = 0.25f) else idleColor, radius = maxR, style = Stroke(1.2.dp.toPx()))
            drawCircle(color = if (active) accentColor.copy(alpha = 0.35f) else idleColor, radius = maxR * 0.65f, style = Stroke(1.2.dp.toPx()))
            if (active) {
                drawCircle(
                    color = accentColor.copy(alpha = (1f - pulse) * 0.9f),
                    radius = maxR * (0.3f + 0.7f * pulse),
                    style = Stroke(1.8.dp.toPx()),
                )
            }
        }
        SfIcon(
            iconKey = "tab_emoney",
            fallbackSymbol = "banknote",
            contentDescription = "E-Money Balance Check",
            tint = if (active) accentColor else LocalOledPalette.current.textSecondary,
            size = 28.dp,
        )
    }
}

@Composable
private fun BalanceSparkline(
    snapshots: List<EMoneySnapshot>,
    lineColor: Color,
    gridColor: Color,
    onSelectSnapshot: ((EMoneySnapshot) -> Unit)? = null,
) {
    val values = snapshots.map { it.balanceMinorUnits.toFloat() }
    val minVal = values.minOrNull() ?: 0f
    val maxVal = values.maxOrNull() ?: 1f
    val range = (maxVal - minVal).takeIf { it > 0f } ?: 1f

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF060606))
            .border(1.dp, gridColor, RoundedCornerShape(6.dp))
            .let { mod ->
                if (onSelectSnapshot != null && snapshots.isNotEmpty()) {
                    mod.clickable { onSelectSnapshot(snapshots.last()) }
                } else mod
            }
            .padding(8.dp),
    ) {
        val stepX = if (values.size > 1) size.width / (values.size - 1) else size.width
        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - ((v - minVal) / range) * size.height
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(color = lineColor, radius = 2.6.dp.toPx(), center = Offset(x, y))
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 1.6.dp.toPx()))
    }
}

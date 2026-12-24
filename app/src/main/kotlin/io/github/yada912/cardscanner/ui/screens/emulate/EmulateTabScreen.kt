package io.github.yada912.cardscanner.ui.screens.emulate

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.ApduMatchMode
import io.github.yada912.cardscanner.model.ApduRule
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.EmulationAssessment
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.EmulationState
import io.github.yada912.cardscanner.model.EmulationSupportLevel
import io.github.yada912.cardscanner.model.HceFile
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VirtualCardMode
import io.github.yada912.cardscanner.model.VirtualCardProfile
import io.github.yada912.cardscanner.model.VirtualCardSpec
import io.github.yada912.cardscanner.model.VirtualCloneMode
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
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
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun EmulateTabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val uiConfig = LocalUiConfig.current
    val scope = rememberCoroutineScope()

    val emulationState by system.emulation.emulationState.collectAsStateWithLifecycle()
    val activeCard by system.emulation.activeCard.collectAsStateWithLifecycle()
    val slots by system.emulation.slots.collectAsStateWithLifecycle(initialValue = emptyList())
    val apduLogs by system.emulation.apduLogs.collectAsStateWithLifecycle(initialValue = emptyList())
    val vaultCards by remember(system) {
        system.vault.observeCards(CardFilter(includeArchived = false))
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val assessments = remember { mutableStateMapOf<String, EmulationAssessment>() }
    var livePulseText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(system) {
        system.emulation.liveApduStream.collect { entry ->
            livePulseText = "LIVE APDU: ${entry.commandHex} -> ${entry.statusWord} (${entry.processingTimeMicros}µs)"
        }
    }

    LaunchedEffect(vaultCards) {
        vaultCards.forEach { card ->
            val res = system.emulation.assessEmulationSupport(card.id)
            if (res is SystemResult.Success) {
                assessments[card.id] = res.data
            }
        }
    }

    var assignSlotDialogIndex by remember { mutableStateOf<Int?>(null) }
    var showCreateVirtualModal by remember { mutableStateOf(false) }
    var cloneSourceCard by remember { mutableStateOf<NfcCard?>(null) }
    var editProfileCard by remember { mutableStateOf<NfcCard?>(null) }
    var expandedAssessmentId by remember { mutableStateOf<String?>(null) }
    var replayRuleSeedCmd by remember { mutableStateOf<String?>(null) }
    val capabilities by system.hardware.capabilities.collectAsStateWithLifecycle()

    LaunchedEffect(navigator.preselectedEmulateCardId, vaultCards) {
        val pre = navigator.preselectedEmulateCardId
        if (pre != null) {
            val target = vaultCards.firstOrNull { it.id == pre }
            navigator.preselectedEmulateCardId = null
            if (target != null) {
                val assess = system.emulation.assessEmulationSupport(target.id).getOrNull()
                if (assess?.canActivateHce == true) {
                    system.emulation.activateVirtualCard(target.id)
                        .onSuccess { navigator.showMessage("Emulating '${it.name}'") }
                        .onFailure { navigator.showMessage(it.message, isError = true) }
                } else {
                    cloneSourceCard = target
                }
            }
        }
    }

    val quickSlots = remember(slots) {
        (0..3).map { idx -> slots.firstOrNull { it.slotIndex == idx } ?: EmulationSlot(slotIndex = idx, cardId = null) }
    }
    val slotsPerRow = uiConfig.layouts.emulationSlotsPerRow.coerceIn(1, 4)
    val isActive = emulationState == EmulationState.ACTIVE_READY || emulationState == EmulationState.ENGAGED_WITH_READER

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Emulation / HCE",
            subtitle = "Quick Slots, Virtual Cards & Live APDU",
            trailing = {
                OledStatusBadge(
                    text = emulationState.name,
                    color = when (emulationState) {
                        EmulationState.ACTIVE_READY, EmulationState.ENGAGED_WITH_READER -> palette.accent
                        EmulationState.HCE_UNAVAILABLE, EmulationState.ERROR -> palette.error
                        EmulationState.DEACTIVATED -> palette.warning
                        EmulationState.INACTIVE -> palette.textSecondary
                    },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            // 1. 4-Slot Quick Grid
            item {
                OledSectionHeader(
                    title = "4-Slot Quick Grid",
                    trailing = {
                        Text(
                            text = "Tap = activate · Hold = assign",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                        )
                    },
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickSlots.chunked(slotsPerRow).forEach { rowSlots ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowSlots.forEach { slot ->
                                val assignedCard = vaultCards.firstOrNull { it.id == slot.cardId }
                                val slotActive = isActive && activeCard?.id != null && activeCard?.id == slot.cardId
                                QuickSlotCard(
                                    slot = slot,
                                    assignedCard = assignedCard,
                                    isActive = slotActive,
                                    modifier = Modifier.weight(1f),
                                    onTap = {
                                        if (slot.cardId == null) {
                                            assignSlotDialogIndex = slot.slotIndex
                                        } else {
                                            scope.launch {
                                                system.emulation.activateSlot(slot.slotIndex)
                                                    .onSuccess { navigator.showMessage("Slot ${slot.slotIndex + 1} active: ${it.name}") }
                                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                                            }
                                        }
                                    },
                                    onLongPress = { assignSlotDialogIndex = slot.slotIndex },
                                )
                            }
                            repeat(slotsPerRow - rowSlots.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 2. Active Emulation Status & Live APDU Terminal
            item {
                OledCard(borderColor = if (isActive) palette.accent else palette.outline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader("Active HCE Status", modifier = Modifier.weight(1f))
                        if (isActive) {
                            OledStatusBadge("BROADCASTING", palette.accent)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (activeCard == null) {
                        Text(
                            text = "No virtual card active. Select a Quick Slot or activate a card below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    } else {
                        val card = activeCard!!
                        Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        OledKeyValueRow("Mode", card.virtualProfile?.mode?.name ?: "N/A")
                        OledKeyValueRow(
                            "AIDs",
                            card.virtualProfile?.aids?.joinToString(", ").orEmpty().ifBlank { "None" },
                        )
                        OledKeyValueRow("HCE Routing Mode", capabilities.hceSelectionModeOther)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OledDangerButton(
                                text = "Deactivate HCE",
                                iconKey = "action_stop",
                                fallbackSymbol = "stop.circle",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        system.emulation.deactivateEmulation()
                                        navigator.showMessage("HCE emulation deactivated")
                                    }
                                },
                            )
                            OledOutlinedButton(
                                text = "Peer Share",
                                iconKey = "action_share",
                                fallbackSymbol = "arrow.left.arrow.right",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        system.emulation.startPeerShareBroadcast(card.id)
                                            .onSuccess { navigator.showMessage("Peer-Transfer broadcasting '${it.name}'") }
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OledDivider()
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader("Live APDU Terminal (${apduLogs.size})", modifier = Modifier.weight(1f))
                        if (apduLogs.isNotEmpty()) {
                            OledPillChip(
                                label = "Clear Logs",
                                selected = false,
                                iconKey = "action_erase",
                                fallbackSymbol = "trash",
                                onClick = {
                                    scope.launch {
                                        system.emulation.clearApduLogs(null)
                                        livePulseText = null
                                        navigator.showMessage("APDU logs cleared")
                                    }
                                },
                            )
                        }
                    }
                    if (livePulseText != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(livePulseText!!, style = metrics.monoTextStyle, color = palette.accent)
                    }
                    Spacer(Modifier.height(8.dp))
                    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                    val logText = if (apduLogs.isEmpty()) {
                        "// Waiting for external reader APDU commands..."
                    } else {
                        apduLogs.take(40).joinToString("\n\n") { log ->
                            val t = timeFmt.format(Date(log.timestampEpochMs))
                            val rule = log.matchedRuleName?.let { " [$it]" } ?: ""
                            "[$t] ${log.cardName ?: "HCE"}$rule (${log.processingTimeMicros}µs)\nC: ${log.commandHex}\nR: ${log.responseHex} SW=${log.statusWord}"
                        }
                    }
                    OledMonospaceBox(text = logText, maxHeight = 200.dp)
                    if (apduLogs.isNotEmpty() && activeCard != null) {
                        Spacer(Modifier.height(6.dp))
                        OledPillChip(
                            label = "Turn Latest APDU into Replay Rule",
                            selected = false,
                            iconKey = "action_add",
                            fallbackSymbol = "plus",
                            onClick = { replayRuleSeedCmd = apduLogs.first().commandHex },
                        )
                    }
                }
            }

            // 3. Virtual Card Management Header
            item {
                OledSectionHeader(
                    title = "Virtual & Vault Cards (${vaultCards.size})",
                    trailing = {
                        OledPillChip(
                            label = "+ Virtual Card",
                            selected = true,
                            iconKey = "action_add",
                            fallbackSymbol = "plus",
                            onClick = { showCreateVirtualModal = true },
                        )
                    },
                )
            }

            if (vaultCards.isEmpty()) {
                item {
                    OledCard {
                        Text(
                            text = "Create a virtual card or scan a tag to start emulating.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }
            } else {
                items(vaultCards, key = { it.id }) { card ->
                    val assess = assessments[card.id]
                    val cardActive = isActive && activeCard?.id == card.id
                    VirtualCardManageRow(
                        card = card,
                        assessment = assess,
                        isActive = cardActive,
                        expandedAssessment = expandedAssessmentId == card.id,
                        onToggleAssessment = {
                            expandedAssessmentId = if (expandedAssessmentId == card.id) null else card.id
                        },
                        onActivate = {
                            scope.launch {
                                system.emulation.activateVirtualCard(card.id)
                                    .onSuccess { navigator.showMessage("Activated HCE for '${it.name}'") }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                        onDeactivate = {
                            scope.launch { system.emulation.deactivateEmulation() }
                        },
                        onPeerShare = {
                            scope.launch {
                                system.emulation.startPeerShareBroadcast(card.id)
                                    .onSuccess { navigator.showMessage("Peer-Transfer broadcasting '${it.name}'") }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                        onCloneAsVirtual = { cloneSourceCard = card },
                        onEditProfile = { editProfileCard = card },
                    )
                }
            }
        }
    }

    // Assign Slot Modal
    assignSlotDialogIndex?.let { slotIdx ->
        val currentSlot = quickSlots.firstOrNull { it.slotIndex == slotIdx }
        var labelInput by remember(slotIdx) { mutableStateOf(currentSlot?.label.orEmpty()) }
        OledModalDialog(
            title = "Assign Quick Slot ${slotIdx + 1}",
            subtitle = "Long-press any slot anytime to reassign",
            onDismiss = { assignSlotDialogIndex = null },
        ) {
            OledTextField(labelInput, { labelInput = it }, "Custom Slot Label (optional)")
            OledDangerButton(
                text = "Clear Slot",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    assignSlotDialogIndex = null
                    scope.launch {
                        system.emulation.assignSlot(slotIdx, null, "")
                        navigator.showMessage("Cleared Slot ${slotIdx + 1}")
                    }
                },
            )
            OledDivider()
            vaultCards.forEach { card ->
                OledCard(
                    onClick = {
                        assignSlotDialogIndex = null
                        scope.launch {
                            system.emulation.assignSlot(slotIdx, card.id, labelInput.ifBlank { card.name })
                                .onSuccess { navigator.showMessage("Assigned '${card.name}' to Slot ${slotIdx + 1}") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                ) {
                    Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        text = "${card.origin.name} · UID: ${card.uidHex ?: "Virtual"}",
                        style = metrics.monoTextStyle,
                        color = palette.textSecondary,
                    )
                }
            }
        }
    }

    // Capture-to-Replay Rule Builder Modal
    replayRuleSeedCmd?.let { seedCmd ->
        val targetCard = activeCard
        var matchHex by remember(seedCmd) { mutableStateOf(seedCmd) }
        var respHex by remember(seedCmd) { mutableStateOf("") }
        var swHex by remember(seedCmd) { mutableStateOf("9000") }
        var ruleName by remember(seedCmd) { mutableStateOf("Captured ${seedCmd.take(8)}") }
        OledModalDialog("Capture → Replay Rule", subtitle = "Bind APDU response onto ${targetCard?.name ?: "active card"}", onDismiss = { replayRuleSeedCmd = null }) {
            OledTextField(ruleName, { ruleName = it }, "Rule Label")
            OledTextField(matchHex, { matchHex = it.uppercase() }, "Match Command Hex", monospace = true)
            OledTextField(respHex, { respHex = it.uppercase() }, "Response Data Hex (optional)", monospace = true)
            OledTextField(swHex, { swHex = it.uppercase().take(4) }, "Status Word (4 hex)", monospace = true)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { replayRuleSeedCmd = null }, Modifier.weight(1f))
                OledPrimaryButton("Add Rule", enabled = targetCard != null && matchHex.isNotBlank(), modifier = Modifier.weight(1f), onClick = {
                    replayRuleSeedCmd = null
                    val c = targetCard ?: return@OledPrimaryButton
                    val existing = c.virtualProfile ?: VirtualCardProfile(aids = listOf("D2760000850101"))
                    val newRule = ApduRule(
                        id = UUID.randomUUID().toString(),
                        name = ruleName.trim().ifBlank { "Replay Rule" },
                        matchMode = ApduMatchMode.PREFIX,
                        matchHex = matchHex.trim(),
                        responseHex = respHex.trim(),
                        statusWordHex = swHex.trim().ifBlank { "9000" },
                    )
                    scope.launch {
                        system.emulation.updateVirtualProfile(c.id, existing.copy(apduRules = existing.apduRules + newRule))
                            .onSuccess { navigator.showMessage("Added replay rule '${newRule.name}'") }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                })
            }
        }
    }

    // Create Virtual Card Modal
    if (showCreateVirtualModal) {
        CreateVirtualCardDialog(
            onDismiss = { showCreateVirtualModal = false },
            onCreate = { spec ->
                showCreateVirtualModal = false
                scope.launch {
                    system.emulation.createVirtualCard(spec)
                        .onSuccess { navigator.showMessage("Created virtual card '${it.name}'") }
                        .onFailure { navigator.showMessage(it.message, isError = true) }
                }
            },
        )
    }

    // Clone Physical as Virtual Modal
    cloneSourceCard?.let { src ->
        var cloneName by remember(src.id) { mutableStateOf("${src.name} (Virtual)") }
        var cloneMode by remember(src.id) { mutableStateOf(VirtualCloneMode.AUTO) }
        OledModalDialog(
            title = "Clone as Virtual Card",
            subtitle = "Source: ${src.name}",
            onDismiss = { cloneSourceCard = null },
        ) {
            OledTextField(cloneName, { cloneName = it }, "Virtual Card Name")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VirtualCloneMode.entries.forEach { m ->
                    OledPillChip(m.name, cloneMode == m, { cloneMode = m })
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OledOutlinedButton("Cancel", { cloneSourceCard = null }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Create Virtual Clone",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        cloneSourceCard = null
                        scope.launch {
                            system.emulation.cloneCardAsVirtual(src.id, cloneName.ifBlank { null }, cloneMode)
                                .onSuccess { navigator.showMessage("Cloned '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    // Edit Virtual Profile Modal
    editProfileCard?.let { card ->
        EditVirtualProfileDialog(
            card = card,
            onDismiss = { editProfileCard = null },
            onSave = { profile ->
                editProfileCard = null
                scope.launch {
                    system.emulation.updateVirtualProfile(card.id, profile)
                        .onSuccess { navigator.showMessage("Updated HCE profile for '${it.name}'") }
                        .onFailure { navigator.showMessage(it.message, isError = true) }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickSlotCard(
    slot: EmulationSlot,
    assignedCard: NfcCard?,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (isActive) palette.accent.copy(alpha = 0.08f) else palette.surface)
            .border(metrics.outlineWidth, if (isActive) palette.accent else palette.outline, shape)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "SLOT ${slot.slotIndex + 1}",
                style = metrics.monoTextStyle,
                color = if (isActive) palette.accent else palette.textSecondary,
                fontWeight = FontWeight.SemiBold,
            )
            if (isActive) {
                OledStatusBadge("ACTIVE", palette.accent)
            } else {
                SfIcon(
                    iconKey = "tab_emulate",
                    fallbackSymbol = "creditcard.fill",
                    contentDescription = null,
                    tint = palette.textSecondary,
                    size = 15.dp,
                )
            }
        }
        Text(
            text = slot.label.ifBlank { assignedCard?.name ?: "Unassigned" },
            style = MaterialTheme.typography.titleMedium,
            color = if (assignedCard != null) palette.textPrimary else palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = assignedCard?.virtualProfile?.mode?.name ?: if (assignedCard != null) assignedCard.origin.name else "Tap to assign",
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VirtualCardManageRow(
    card: NfcCard,
    assessment: EmulationAssessment?,
    isActive: Boolean,
    expandedAssessment: Boolean,
    onToggleAssessment: () -> Unit,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onPeerShare: () -> Unit,
    onCloneAsVirtual: () -> Unit,
    onEditProfile: () -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val (levelLabel, levelColor) = when (assessment?.level) {
        EmulationSupportLevel.FULL_HCE_SUPPORTED -> "FULL HCE" to palette.accent
        EmulationSupportLevel.PARTIAL_HCE_AID_ONLY -> "PARTIAL HCE" to palette.warning
        EmulationSupportLevel.CONVERTIBLE_TO_NDEF_VIRTUAL -> "CONVERTIBLE" to palette.warning
        EmulationSupportLevel.HARDWARE_UID_OR_CRYPTO_UNSUPPORTED -> "UID/CRYPTO LOCK" to palette.error
        null -> "CHECKING" to palette.textSecondary
    }

    OledCard(borderColor = if (isActive) palette.accent else palette.outline) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Text(
                    text = "${card.origin.name} · ${card.virtualProfile?.aids?.joinToString(",") ?: card.uidHex ?: "N/A"}",
                    style = metrics.monoTextStyle,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            OledPillChip(
                label = levelLabel,
                selected = expandedAssessment,
                semanticColor = levelColor,
                onClick = onToggleAssessment,
            )
        }

        if (expandedAssessment && assessment != null) {
            Spacer(Modifier.height(8.dp))
            OledDivider()
            Spacer(Modifier.height(6.dp))
            assessment.limitations.forEach { lim ->
                Text("• Limit: $lim", style = MaterialTheme.typography.bodySmall, color = palette.warning)
            }
            assessment.recommendations.forEach { rec ->
                Text("• Tip: $rec", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isActive) {
                OledDangerButton("Deactivate", onClick = onDeactivate, iconKey = "action_stop", fallbackSymbol = "stop.circle")
            } else if (assessment?.canActivateHce == true) {
                OledPrimaryButton("Activate HCE", onClick = onActivate, iconKey = "action_emulate", fallbackSymbol = "play.circle")
            }
            OledOutlinedButton("Peer Share", onClick = onPeerShare, iconKey = "action_share", fallbackSymbol = "arrow.left.arrow.right")
            OledOutlinedButton("Edit Profile", onClick = onEditProfile, iconKey = "action_edit", fallbackSymbol = "square.and.pencil")
            OledOutlinedButton("Clone Virtual", onClick = onCloneAsVirtual, iconKey = "action_clone", fallbackSymbol = "doc.on.doc")
        }
    }
}

@Composable
private fun CreateVirtualCardDialog(
    onDismiss: () -> Unit,
    onCreate: (VirtualCardSpec) -> Unit,
) {
    var name by remember { mutableStateOf("Virtual NDEF Tag") }
    var category by remember { mutableStateOf(CardCategory.CUSTOM) }
    var mode by remember { mutableStateOf(VirtualCardMode.TYPE4_NDEF_TAG) }
    var aidsText by remember { mutableStateOf("D2760000850101") }
    var ndefText by remember { mutableStateOf("Hello from YanNFC Multi Tool HCE") }
    var allowRemoteWrite by remember { mutableStateOf(false) }
    var defaultSw by remember { mutableStateOf("9000") }

    OledModalDialog(
        title = "Create Virtual Card",
        subtitle = "EmulationEndpoint.createVirtualCard",
        onDismiss = onDismiss,
    ) {
        Text("Starter Templates", style = MaterialTheme.typography.labelSmall, color = LocalOledPalette.current.textSecondary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OledPillChip("Type-4 NDEF", false, {
                name = "Virtual NDEF Tag"
                mode = VirtualCardMode.TYPE4_NDEF_TAG
                aidsText = "D2760000850101"
                ndefText = "Hello from YanNFC Multi Tool"
                defaultSw = "9000"
            })
            OledPillChip("Echo Tester", false, {
                name = "APDU Echo Sandbox"
                mode = VirtualCardMode.ISO_DEP_REPLAY
                aidsText = "F0010203040506"
                ndefText = ""
                defaultSw = "9000"
            })
            OledPillChip("Demo Loyalty", false, {
                name = "Demo Loyalty Pass"
                mode = VirtualCardMode.TYPE4_NDEF_TAG
                category = CardCategory.CUSTOM
                aidsText = "D2760000850101"
                ndefText = "MEMBER:DEMO-001"
                defaultSw = "9000"
            })
        }
        OledTextField(name, { name = it }, "Card Name")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            VirtualCardMode.entries.forEach { m ->
                OledPillChip(m.name, mode == m, { mode = m })
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(CardCategory.CUSTOM, CardCategory.ACCESS_BADGE, CardCategory.SMART_TAG, CardCategory.IDENTITY).forEach { cat ->
                OledPillChip(cat.name, category == cat, { category = cat })
            }
        }
        OledTextField(aidsText, { aidsText = it.uppercase() }, "AIDs (comma-separated hex)", monospace = true)
        OledTextField(ndefText, { ndefText = it }, "Initial NDEF Text (optional)")
        OledTextField(defaultSw, { defaultSw = it.uppercase() }, "Default SELECT SW Hex", monospace = true)
        OledSwitchRow("Allow Remote NDEF Write", allowRemoteWrite) { allowRemoteWrite = it }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OledOutlinedButton("Cancel", onDismiss, Modifier.weight(1f))
            OledPrimaryButton(
                text = "Create",
                enabled = name.isNotBlank(),
                modifier = Modifier.weight(1f),
                onClick = {
                    val aids = aidsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val records = if (ndefText.isBlank()) emptyList() else listOf(NdefPayloadBuilder.text(ndefText.trim()))
                    onCreate(
                        VirtualCardSpec(
                            name = name.trim(),
                            category = category,
                            mode = mode,
                            aids = aids.ifEmpty { listOf("D2760000850101") },
                            ndefRecords = records,
                            allowRemoteNdefWrite = allowRemoteWrite,
                            defaultSelectResponseHex = defaultSw.ifBlank { "9000" },
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun EditVirtualProfileDialog(
    card: NfcCard,
    onDismiss: () -> Unit,
    onSave: (VirtualCardProfile) -> Unit,
) {
    val existing = card.virtualProfile ?: VirtualCardProfile(aids = listOf("D2760000850101"))
    var mode by remember { mutableStateOf(existing.mode) }
    var aidsText by remember { mutableStateOf(existing.aids.joinToString(", ")) }
    var emulateType4 by remember { mutableStateOf(existing.emulateType4Ndef) }
    var allowRemoteWrite by remember { mutableStateOf(existing.allowRemoteNdefWrite) }
    var requireUnlock by remember { mutableStateOf(existing.requireDeviceUnlock) }
    var defaultSw by remember { mutableStateOf(existing.defaultSelectResponseHex) }

    var rules by remember { mutableStateOf(existing.apduRules) }
    var newRuleMatch by remember { mutableStateOf("00A40400") }
    var newRuleResp by remember { mutableStateOf("") }
    var newRuleSw by remember { mutableStateOf("9000") }

    var files by remember { mutableStateOf(existing.files) }
    var newFileId by remember { mutableStateOf("E104") }
    var newFileContent by remember { mutableStateOf("") }

    OledModalDialog(
        title = "Edit Virtual Profile",
        subtitle = card.name,
        onDismiss = onDismiss,
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            VirtualCardMode.entries.forEach { m ->
                OledPillChip(m.name, mode == m, { mode = m })
            }
        }
        OledTextField(aidsText, { aidsText = it.uppercase() }, "AIDs (comma-separated hex)", monospace = true)
        OledTextField(defaultSw, { defaultSw = it.uppercase() }, "Default SELECT SW Hex", monospace = true)
        OledSwitchRow("Emulate Type 4 NDEF", emulateType4) { emulateType4 = it }
        OledSwitchRow("Allow Remote NDEF Write", allowRemoteWrite) { allowRemoteWrite = it }
        OledSwitchRow("Require Device Unlock", requireUnlock) { requireUnlock = it }

        OledDivider()
        OledSectionHeader("APDU Rules (${rules.size})")
        rules.forEachIndexed { idx, r ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${r.matchMode.name}: ${r.matchHex} -> ${r.responseHex} ${r.statusWordHex}",
                    style = LocalOledMetrics.current.monoTextStyle,
                    modifier = Modifier.weight(1f),
                )
                OledPillChip("Del", false, onClick = { rules = rules.filterIndexed { i, _ -> i != idx } })
            }
        }
        OledTextField(newRuleMatch, { newRuleMatch = it.uppercase() }, "Rule Match Hex (prefix)", monospace = true)
        OledTextField(newRuleResp, { newRuleResp = it.uppercase() }, "Rule Response Hex", monospace = true)
        OledTextField(newRuleSw, { newRuleSw = it.uppercase() }, "Rule SW Hex", monospace = true)
        OledOutlinedButton(
            text = "+ Add APDU Rule",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (newRuleMatch.isNotBlank()) {
                    rules = rules + ApduRule(
                        id = UUID.randomUUID().toString(),
                        name = "Rule ${rules.size + 1}",
                        matchMode = ApduMatchMode.PREFIX,
                        matchHex = newRuleMatch.trim(),
                        responseHex = newRuleResp.trim(),
                        statusWordHex = newRuleSw.ifBlank { "9000" },
                    )
                }
            },
        )

        OledDivider()
        OledSectionHeader("HCE Files (${files.size})")
        files.forEachIndexed { idx, f ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "FID=${f.fileIdHex} (${f.contentHex.length / 2}B)",
                    style = LocalOledMetrics.current.monoTextStyle,
                )
                OledPillChip("Del", false, onClick = { files = files.filterIndexed { i, _ -> i != idx } })
            }
        }
        OledTextField(newFileId, { newFileId = it.uppercase() }, "File ID Hex", monospace = true)
        OledTextField(newFileContent, { newFileContent = it.uppercase() }, "File Content Hex", monospace = true)
        OledOutlinedButton(
            text = "+ Add HCE File",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (newFileId.isNotBlank()) {
                    files = files + HceFile(fileIdHex = newFileId.trim(), contentHex = newFileContent.trim())
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OledOutlinedButton("Cancel", onDismiss, Modifier.weight(1f))
            OledPrimaryButton(
                text = "Save Profile",
                modifier = Modifier.weight(1f),
                onClick = {
                    val aids = aidsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(
                        existing.copy(
                            mode = mode,
                            aids = aids,
                            emulateType4Ndef = emulateType4,
                            allowRemoteNdefWrite = allowRemoteWrite,
                            requireDeviceUnlock = requireUnlock,
                            defaultSelectResponseHex = defaultSw.ifBlank { "9000" },
                            apduRules = rules,
                            files = files,
                        ),
                    )
                },
            )
        }
    }
}

package io.github.yada912.cardscanner.ui.screens.write

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardOrigin
import io.github.yada912.cardscanner.model.MifareUltralightVariant
import io.github.yada912.cardscanner.model.NdefRecordModel
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ParsedNdefPayload
import io.github.yada912.cardscanner.model.SectorAuthStatus
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.WriteDryRunReport
import io.github.yada912.cardscanner.model.WriteEvent
import io.github.yada912.cardscanner.model.WriteMode
import io.github.yada912.cardscanner.model.WriteOptions
import io.github.yada912.cardscanner.model.WriteRequest
import io.github.yada912.cardscanner.model.WriteSessionState
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.codec.NdefCodec
import io.github.yada912.cardscanner.model.codec.NdefPayloadBuilder
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledDangerButton
import io.github.yada912.cardscanner.ui.components.OledDivider
import io.github.yada912.cardscanner.ui.components.OledIconButton
import io.github.yada912.cardscanner.ui.components.OledKeyValueRow
import io.github.yada912.cardscanner.ui.components.OledModalDialog
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledSegmentedBar
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledSwitchRow
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import kotlinx.coroutines.launch

@Composable
fun WriteTabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    val sessionState by system.write.sessionState.collectAsStateWithLifecycle()
    val vaultCards by remember(system) {
        system.vault.observeCards(CardFilter(includeArchived = false))
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    val modes = listOf("Write Payload", "Clone Tag", "Erase Tag", "Read-Only")

    var selectedCloneCardId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(navigator.preselectedCloneCardId) {
        val pre = navigator.preselectedCloneCardId
        if (pre != null) {
            selectedCloneCardId = pre
            modeIndex = 1
            navigator.preselectedCloneCardId = null
        }
    }

    val queuedRecords = remember { mutableStateListOf<NdefRecordModel>() }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    var useRawSequence by rememberSaveable { mutableStateOf(false) }
    var rawTech by remember { mutableStateOf(NfcTechnology.ISO_DEP) }
    var rawCommandsText by rememberSaveable { mutableStateOf("00A4040007D276000085010100") }

    var writeOptions by remember { mutableStateOf(WriteOptions()) }

    var lastWriteEventText by remember { mutableStateOf("Idle — configure payload and arm NFC write") }
    var lastWriteEventError by remember { mutableStateOf(false) }

    var batchMode by rememberSaveable { mutableStateOf(false) }
    var batchCount by rememberSaveable { mutableIntStateOf(0) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var showNtagHelper by rememberSaveable { mutableStateOf(false) }

    val templateCards = remember(vaultCards) { vaultCards.filter { it.origin == CardOrigin.TEMPLATE } }

    fun expandBatchRecords(base: List<NdefRecordModel>, index: Int): List<NdefRecordModel> =
        base.map { rec ->
            when (val p = rec.parsed) {
                is ParsedNdefPayload.Text -> if (p.text.contains("{{index}}")) {
                    NdefPayloadBuilder.text(p.text.replace("{{index}}", "%03d".format(index)), p.languageCode)
                } else rec
                is ParsedNdefPayload.Uri -> if (p.uri.contains("{{index}}")) {
                    NdefPayloadBuilder.uri(p.uri.replace("{{index}}", "%03d".format(index)))
                } else rec
                else -> rec
            }
        }

    var dryRunWaiting by remember { mutableStateOf(false) }
    var dryRunReport by remember { mutableStateOf<WriteDryRunReport?>(null) }
    var dryRunError by remember { mutableStateOf<String?>(null) }

    var showReadOnlyModal by remember { mutableStateOf(false) }
    var readOnlyAck by remember { mutableStateOf(false) }
    var readOnlyConfirmText by remember { mutableStateOf("") }

    LaunchedEffect(system) {
        system.write.events.collect { event ->
            when (event) {
                is WriteEvent.ReadyForTag -> {
                    lastWriteEventError = false
                    lastWriteEventText = "Armed (${event.mode}) — tap target physical tag"
                }
                is WriteEvent.Completed -> {
                    lastWriteEventError = false
                    val r = event.result
                    lastWriteEventText = "Completed ${r.mode}: ${r.bytesOrBlocksWritten} units, verified=${r.verified} (${r.durationMs}ms)"
                    if (batchMode && modeIndex == 0 && !useRawSequence && queuedRecords.isNotEmpty()) {
                        batchCount++
                        val nextRecs = expandBatchRecords(queuedRecords.toList(), batchCount + 1)
                        system.write.armWriteNdefRecords(nextRecs, writeOptions)
                        lastWriteEventText = "Batch #$batchCount written — armed for tag #${batchCount + 1}"
                    }
                }
                is WriteEvent.Failed -> {
                    lastWriteEventError = true
                    lastWriteEventText = "Failed (${event.error.code}): ${event.error.message}"
                }
            }
        }
    }

    fun buildCurrentRequest(): WriteRequest? = when (modeIndex) {
        0 -> if (useRawSequence) {
            val cmds = rawCommandsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (cmds.isEmpty()) null else WriteRequest(
                mode = if (rawTech == NfcTechnology.ISO_DEP) WriteMode.ISO_DEP_APDU_SEQUENCE else WriteMode.RAW_TECH_TRANSCEIVE_SEQUENCE,
                rawTechnology = rawTech,
                rawCommandsHex = cmds,
                options = writeOptions,
            )
        } else {
            if (queuedRecords.isEmpty()) null else WriteRequest(
                mode = WriteMode.NDEF_FROM_CARD_OR_RECORDS,
                ndefRecords = queuedRecords.toList(),
                options = writeOptions,
            )
        }
        1 -> selectedCloneCardId?.let { id ->
            val card = vaultCards.firstOrNull { it.id == id }
            val mode = when {
                card == null -> WriteMode.NDEF_FROM_CARD_OR_RECORDS
                card.ndefRecords.isNotEmpty() || !card.rawNdefHex.isNullOrBlank() -> WriteMode.NDEF_FROM_CARD_OR_RECORDS
                card.mifareUltralight != null -> WriteMode.MIFARE_ULTRALIGHT_PAGES
                card.mifareClassic != null -> WriteMode.MIFARE_CLASSIC_BLOCKS
                card.nfcV != null -> WriteMode.NFC_V_BLOCKS
                else -> WriteMode.NDEF_FROM_CARD_OR_RECORDS
            }
            WriteRequest(mode = mode, sourceCardId = id, options = writeOptions)
        }
        2 -> WriteRequest(mode = WriteMode.ERASE_NDEF_BLANK, options = writeOptions)
        else -> WriteRequest(
            mode = WriteMode.MAKE_NDEF_READ_ONLY,
            options = writeOptions.copy(confirmIrreversibleReadOnly = true),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Write & Payload Builder",
            subtitle = "NDEF, Cloning, Raw APDU & Dry-Run",
            trailing = {
                OledStatusBadge(
                    text = sessionState.name,
                    color = when (sessionState) {
                        WriteSessionState.ARMED_WAITING_FOR_TAG,
                        WriteSessionState.WRITING_TAG,
                        -> palette.accent
                        WriteSessionState.ERROR -> palette.error
                        WriteSessionState.IDLE -> palette.textSecondary
                    },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            item {
                OledSegmentedBar(
                    options = modes,
                    selectedIndex = modeIndex,
                    onSelect = { modeIndex = it },
                )
            }

            // Write Session Status Card
            item {
                val isArmed = sessionState == WriteSessionState.ARMED_WAITING_FOR_TAG ||
                    sessionState == WriteSessionState.WRITING_TAG
                OledCard(borderColor = if (isArmed) palette.accent else palette.outline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OledSectionHeader("Write Session", modifier = Modifier.weight(1f))
                        if (isArmed) {
                            OledPillChip(
                                label = "Cancel",
                                selected = true,
                                semanticColor = palette.warning,
                                onClick = {
                                    scope.launch {
                                        system.write.cancelWrite()
                                        navigator.showMessage("Write cancelled")
                                    }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = lastWriteEventText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            lastWriteEventError -> palette.error
                            isArmed -> palette.accent
                            else -> palette.textSecondary
                        },
                    )
                }
            }

            when (modeIndex) {
                0 -> {
                    // Typed NDEF Payload Builder
                    item {
                        OledCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OledSectionHeader("Payload Mode", modifier = Modifier.weight(1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OledPillChip("NDEF Records", !useRawSequence, { useRawSequence = false })
                                    OledPillChip("Raw Sequence", useRawSequence, { useRawSequence = true })
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            if (!useRawSequence) {
                                val encodedBytes = remember(queuedRecords.toList()) {
                                    if (queuedRecords.isEmpty()) 0 else runCatching { NdefCodec.encode(queuedRecords).size }.getOrDefault(0)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${queuedRecords.size} record(s) · $encodedBytes bytes",
                                        style = metrics.monoTextStyle,
                                        color = palette.textSecondary,
                                    )
                                    OledPillChip(
                                        label = "+ Add Record",
                                        selected = true,
                                        iconKey = "action_add",
                                        fallbackSymbol = "plus",
                                        onClick = { showAddDialog = true },
                                    )
                                }
                                Spacer(Modifier.height(8.dp))

                                if (templateCards.isNotEmpty() || queuedRecords.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (queuedRecords.isNotEmpty()) {
                                            OledPillChip(
                                                label = "Save Template",
                                                selected = false,
                                                iconKey = "action_save",
                                                fallbackSymbol = "square.and.arrow.down",
                                                onClick = { showSaveTemplateDialog = true },
                                            )
                                        }
                                        templateCards.forEach { tpl ->
                                            OledPillChip(
                                                label = "Tpl: ${tpl.name}",
                                                selected = false,
                                                onClick = {
                                                    queuedRecords.clear()
                                                    queuedRecords.addAll(tpl.ndefRecords)
                                                    navigator.showMessage("Loaded template '${tpl.name}'")
                                                },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }

                                if (queuedRecords.isEmpty()) {
                                    Text(
                                        text = "Queue Text, URI, Wi-Fi, vCard, MIME, AAR, External, or Smart Poster records.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        queuedRecords.forEachIndexed { idx, rec ->
                                            val (typeLabel, summary) = summarizeNdefRecord(rec)
                                            val rowShape = RoundedCornerShape((metrics.cornerRadius * 0.7f).coerceAtLeast(4.dp))
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(rowShape)
                                                    .background(Color(0xFF080808))
                                                    .border(metrics.outlineWidth, palette.outline, rowShape)
                                                    .padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${idx + 1}. $typeLabel",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = palette.accent,
                                                    )
                                                    Text(
                                                        text = summary,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = palette.textPrimary,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    if (idx > 0) {
                                                        OledIconButton("up", "Move up", fallbackSymbol = "chevron.up", onClick = {
                                                            val item = queuedRecords.removeAt(idx)
                                                            queuedRecords.add(idx - 1, item)
                                                        })
                                                    }
                                                    if (idx < queuedRecords.lastIndex) {
                                                        OledIconButton("down", "Move down", fallbackSymbol = "chevron.down", onClick = {
                                                            val item = queuedRecords.removeAt(idx)
                                                            queuedRecords.add(idx + 1, item)
                                                        })
                                                    }
                                                    OledIconButton("action_edit", "Edit", fallbackSymbol = "square.and.pencil", onClick = {
                                                        editingIndex = idx
                                                    })
                                                    OledIconButton(
                                                        "action_delete",
                                                        "Remove",
                                                        fallbackSymbol = "trash",
                                                        tint = palette.error,
                                                        onClick = { queuedRecords.removeAt(idx) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        NfcTechnology.ISO_DEP,
                                        NfcTechnology.NFC_A,
                                        NfcTechnology.NFC_B,
                                        NfcTechnology.NFC_F,
                                        NfcTechnology.NFC_V,
                                    ).forEach { tech ->
                                        OledPillChip(tech.name, rawTech == tech, { rawTech = tech })
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                OledTextField(
                                    value = rawCommandsText,
                                    onValueChange = { rawCommandsText = it.uppercase() },
                                    label = "Hex Commands (one per line)",
                                    monospace = true,
                                    singleLine = false,
                                    minLines = 3,
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            OledDivider()
                            OledSwitchRow("Format if NDEF-formatable", writeOptions.formatIfNdefFormatable) {
                                writeOptions = writeOptions.copy(formatIfNdefFormatable = it)
                            }
                            OledSwitchRow("Verify after write", writeOptions.verifyAfterWrite) {
                                writeOptions = writeOptions.copy(verifyAfterWrite = it)
                            }
                            if (!useRawSequence) {
                                OledSwitchRow("Batch multi-tag mode ({{index}})", batchMode) {
                                    batchMode = it
                                    if (!it) batchCount = 0
                                }
                                if (batchMode) {
                                    Text(
                                        text = "Written in batch: $batchCount · Use {{index}} in Text/URI for auto-numbering.",
                                        style = metrics.monoTextStyle,
                                        color = palette.accent,
                                    )
                                }
                            } else {
                                Spacer(Modifier.height(6.dp))
                                OledPillChip(
                                    label = if (showNtagHelper) "Hide NTAG21x Config" else "NTAG21x Safe Config",
                                    selected = showNtagHelper,
                                    onClick = { showNtagHelper = !showNtagHelper },
                                )
                                if (showNtagHelper) {
                                    var ntagVariant by remember { mutableStateOf(MifareUltralightVariant.NTAG_215) }
                                    var ntagPwd by remember { mutableStateOf("12345678") }
                                    var ntagPack by remember { mutableStateOf("ABCD") }
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            MifareUltralightVariant.NTAG_213,
                                            MifareUltralightVariant.NTAG_215,
                                            MifareUltralightVariant.NTAG_216,
                                        ).forEach { v ->
                                            OledPillChip(v.displayName, ntagVariant == v, { ntagVariant = v })
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    OledTextField(ntagPwd, { ntagPwd = it.uppercase().take(8) }, "4-byte Password (8 hex)", monospace = true)
                                    Spacer(Modifier.height(6.dp))
                                    OledTextField(ntagPack, { ntagPack = it.uppercase().take(4) }, "2-byte PACK (4 hex)", monospace = true)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OledPillChip("Load READ_CNT", false, {
                                            rawTech = NfcTechnology.NFC_A
                                            rawCommandsText = NfcProtocolAnalyzer.NtagConfigBuilder.readCounterCommandHex()
                                        })
                                        OledPillChip("Load PWD Setup", false, {
                                            val cmds = NfcProtocolAnalyzer.NtagConfigBuilder.buildPasswordProtectCommands(
                                                ntagVariant, ntagPwd, ntagPack, 4,
                                            )
                                            if (cmds != null) {
                                                rawTech = NfcTechnology.NFC_A
                                                rawCommandsText = cmds.joinToString("\n")
                                                navigator.showMessage("Loaded reversible PWD commands for ${ntagVariant.displayName}")
                                            } else {
                                                navigator.showMessage("Enter 8 hex chars for PWD & 4 for PACK", isError = true)
                                            }
                                        })
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            OledPrimaryButton(
                                text = if (useRawSequence) "Arm Raw Command Write" else "Arm NDEF Write",
                                iconKey = "tab_write",
                                fallbackSymbol = "square.and.pencil",
                                enabled = if (useRawSequence) rawCommandsText.isNotBlank() else queuedRecords.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    scope.launch {
                                        val res = if (useRawSequence) {
                                            val req = buildCurrentRequest() ?: return@launch
                                            system.write.armWrite(req)
                                        } else {
                                            val recs = if (batchMode) {
                                                expandBatchRecords(queuedRecords.toList(), batchCount + 1)
                                            } else {
                                                queuedRecords.toList()
                                            }
                                            system.write.armWriteNdefRecords(recs, writeOptions)
                                        }
                                        res.onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                    }
                }

                1 -> {
                    // Clone Tag Mode
                    item {
                        OledCard {
                            OledSectionHeader("Select Source Card from Vault")
                            Spacer(Modifier.height(8.dp))
                            if (vaultCards.isEmpty()) {
                                Text(
                                    text = "No cards in Vault yet. Scan or import a card first.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    vaultCards.forEach { card ->
                                        OledPillChip(
                                            label = card.name,
                                            selected = selectedCloneCardId == card.id,
                                            iconKey = "card_default",
                                            fallbackSymbol = "creditcard",
                                            onClick = { selectedCloneCardId = card.id },
                                        )
                                    }
                                }
                            }
                            val selected = vaultCards.firstOrNull { it.id == selectedCloneCardId }
                            if (selected != null) {
                                Spacer(Modifier.height(8.dp))
                                OledKeyValueRow("UID", selected.uidHex ?: "N/A")
                                OledKeyValueRow("NDEF Records", selected.ndefRecords.size.toString())
                                OledKeyValueRow(
                                    "Low-Level Dump",
                                    when {
                                        selected.mifareClassic != null -> "${selected.mifareClassic!!.variant.displayName}"
                                        selected.mifareUltralight != null -> "${selected.mifareUltralight!!.pageCount} pages"
                                        selected.nfcV != null -> "${selected.nfcV!!.blocks.size} blocks"
                                        else -> "None"
                                    },
                                )
                                selected.mifareClassic?.let { mc ->
                                    Spacer(Modifier.height(8.dp))
                                    Text("SECTOR READ COVERAGE (${mc.sectors.count { it.authStatus != SectorAuthStatus.AUTH_FAILED && it.authStatus != SectorAuthStatus.NOT_ATTEMPTED }}/${mc.sectorCount})", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                    Spacer(Modifier.height(6.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        mc.sectors.chunked(8).forEach { row ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                row.forEach { sec ->
                                                    val ok = sec.authStatus != SectorAuthStatus.AUTH_FAILED && sec.authStatus != SectorAuthStatus.NOT_ATTEMPTED
                                                    Box(
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(if (ok) palette.accent.copy(alpha = 0.22f) else palette.background)
                                                            .border(1.dp, if (ok) palette.accent else palette.outline, RoundedCornerShape(4.dp)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(sec.index.toString(), style = metrics.monoTextStyle, color = if (ok) palette.accent else palette.textSecondary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("Block 0 / UID cloning requires a Gen2/CUID magic blank tag.", style = MaterialTheme.typography.labelSmall, color = palette.warning)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OledDivider()
                            OledSwitchRow("Format if NDEF-formatable", writeOptions.formatIfNdefFormatable) {
                                writeOptions = writeOptions.copy(formatIfNdefFormatable = it)
                            }
                            OledSwitchRow("Verify after write", writeOptions.verifyAfterWrite) {
                                writeOptions = writeOptions.copy(verifyAfterWrite = it)
                            }
                            OledSwitchRow("Allow sector trailer write", writeOptions.allowSectorTrailerWrite) {
                                writeOptions = writeOptions.copy(allowSectorTrailerWrite = it)
                            }
                            OledSwitchRow("Allow Block 0 (UID) write", writeOptions.allowBlock0Write) {
                                writeOptions = writeOptions.copy(allowBlock0Write = it)
                            }
                            OledSwitchRow("Allow Ultralight system pages", writeOptions.allowSystemPageWrite) {
                                writeOptions = writeOptions.copy(allowSystemPageWrite = it)
                            }
                            Spacer(Modifier.height(10.dp))
                            OledPrimaryButton(
                                text = "Arm Clone to Physical Tag",
                                iconKey = "action_clone",
                                fallbackSymbol = "doc.on.doc",
                                enabled = selectedCloneCardId != null,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val id = selectedCloneCardId ?: return@OledPrimaryButton
                                    scope.launch {
                                        system.write.armCloneToPhysicalTag(id, writeOptions)
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                    }
                }

                2 -> {
                    // Erase Tag Mode
                    item {
                        OledCard(borderColor = palette.error.copy(alpha = 0.6f)) {
                            OledSectionHeader("Erase NDEF Tag")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Overwrites the next tapped tag with an empty NDEF message.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                            Spacer(Modifier.height(8.dp))
                            OledSwitchRow("Format if NDEF-formatable", writeOptions.formatIfNdefFormatable) {
                                writeOptions = writeOptions.copy(formatIfNdefFormatable = it)
                            }
                            OledSwitchRow("Verify after erase", writeOptions.verifyAfterWrite) {
                                writeOptions = writeOptions.copy(verifyAfterWrite = it)
                            }
                            Spacer(Modifier.height(10.dp))
                            OledDangerButton(
                                text = "Arm Erase Tag",
                                iconKey = "action_erase",
                                fallbackSymbol = "trash",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    scope.launch {
                                        system.write.armEraseTag(writeOptions)
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                    }
                }

                else -> {
                    // Read-Only Irreversible Lock Mode
                    item {
                        OledCard(borderColor = palette.error) {
                            OledSectionHeader("Irreversible Read-Only Lock")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "WARNING: Permanently locks an NDEF tag read-only at the hardware level. Locked tags can NEVER be rewritten or erased again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.error,
                            )
                            Spacer(Modifier.height(12.dp))
                            OledDangerButton(
                                text = "Configure Permanent Lock...",
                                iconKey = "action_lock",
                                fallbackSymbol = "lock.fill",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    readOnlyAck = false
                                    readOnlyConfirmText = ""
                                    showReadOnlyModal = true
                                },
                            )
                        }
                    }
                }
            }

            // Dry-Run Compatibility Check Card
            item {
                OledCard {
                    OledSectionHeader("Dry-Run Compatibility Check")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Runs WriteEndpoint.dryRunCheck(tag, request) without modifying the physical tag.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (dryRunWaiting) {
                            OledOutlinedButton(
                                text = "Waiting for tag (Cancel)",
                                tint = palette.warning,
                                borderColor = palette.warning,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    platform.cancelDryRunCheck()
                                    dryRunWaiting = false
                                },
                            )
                        } else {
                            OledOutlinedButton(
                                text = "Tap Tag for Dry-Run Check",
                                iconKey = "status_ready",
                                fallbackSymbol = "checkmark.circle",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val req = buildCurrentRequest()
                                    if (req == null) {
                                        navigator.showMessage("Configure a payload or source card first", isError = true)
                                        return@OledOutlinedButton
                                    }
                                    dryRunError = null
                                    dryRunWaiting = true
                                    platform.armDryRunCheck(req) { res ->
                                        dryRunWaiting = false
                                        when (res) {
                                            is SystemResult.Success -> dryRunReport = res.data
                                            is SystemResult.Failure -> dryRunError = "${res.error.code}: ${res.error.message}"
                                        }
                                    }
                                },
                            )
                        }
                    }

                    dryRunError?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        Text(err, style = MaterialTheme.typography.bodySmall, color = palette.error)
                    }

                    dryRunReport?.let { report ->
                        Spacer(Modifier.height(10.dp))
                        OledDivider()
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Dry-Run Report", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            OledStatusBadge(
                                text = if (report.isCompatible) "COMPATIBLE" else "INCOMPATIBLE",
                                color = if (report.isCompatible) palette.accent else palette.error,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OledKeyValueRow("Target UID", report.targetUidHex ?: "N/A")
                        OledKeyValueRow("Technologies", report.targetTechnologies.joinToString { it.name })
                        if (report.requiredBytes != null || report.availableBytes != null) {
                            val reqB = report.requiredBytes ?: 0
                            val availB = (report.availableBytes ?: 0).coerceAtLeast(1)
                            val frac = (reqB.toFloat() / availB.toFloat()).coerceIn(0f, 1f)
                            OledKeyValueRow(
                                "Capacity",
                                "${report.requiredBytes ?: "?"} / ${report.availableBytes ?: "?"} bytes",
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(palette.background)
                                    .border(1.dp, palette.outline, RoundedCornerShape(3.dp)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac)
                                        .fillMaxHeight()
                                        .background(if (reqB > availB) palette.error else palette.accent),
                                )
                            }
                        }
                        report.warnings.forEach { warn ->
                            Text("WARN: $warn", style = MaterialTheme.typography.bodySmall, color = palette.warning)
                        }
                        report.blockingIssues.forEach { issue ->
                            Text("BLOCK: $issue", style = MaterialTheme.typography.bodySmall, color = palette.error)
                        }
                        if (report.isCompatible) {
                            Spacer(Modifier.height(10.dp))
                            OledPrimaryButton(
                                text = "Looks Good — Arm Write Now",
                                iconKey = "tab_write",
                                fallbackSymbol = "square.and.pencil",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val req = buildCurrentRequest() ?: return@OledPrimaryButton
                                    scope.launch {
                                        system.write.armWrite(req)
                                            .onSuccess { navigator.showMessage("Armed write — tap target tag") }
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        NdefRecordEditorDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { rec ->
                queuedRecords.add(rec)
                showAddDialog = false
            },
        )
    }

    editingIndex?.let { idx ->
        if (idx in queuedRecords.indices) {
            NdefRecordEditorDialog(
                initialRecord = queuedRecords[idx],
                onDismiss = { editingIndex = null },
                onConfirm = { rec ->
                    queuedRecords[idx] = rec
                    editingIndex = null
                },
            )
        }
    }

    if (showSaveTemplateDialog) {
        var tplName by remember { mutableStateOf("") }
        OledModalDialog("Save NDEF Payload Template", subtitle = "${queuedRecords.size} record(s)", onDismiss = { showSaveTemplateDialog = false }) {
            OledTextField(tplName, { tplName = it }, "Template Name (e.g. Guest Wi-Fi)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showSaveTemplateDialog = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Save",
                    enabled = tplName.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showSaveTemplateDialog = false
                        scope.launch {
                            system.vault.createDraftCard(
                                name = tplName.trim(),
                                category = CardCategory.SMART_TAG,
                                ndefRecords = queuedRecords.toList(),
                                notes = "Saved NDEF payload template",
                            ).onSuccess { created ->
                                system.vault.saveCard(created.copy(origin = CardOrigin.TEMPLATE), "save_template")
                                navigator.showMessage("Saved template '${created.name}'")
                            }.onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    if (showReadOnlyModal) {
        OledModalDialog(
            title = "Confirm Permanent Lock",
            subtitle = "This action cannot be undone",
            onDismiss = { showReadOnlyModal = false },
        ) {
            Text(
                text = "Locking an NDEF tag permanently fuses its capability container / lock bytes. Future writes and erases will fail permanently.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.error,
            )
            OledSwitchRow(
                title = "I understand this tag will become permanently read-only",
                checked = readOnlyAck,
                onCheckedChange = { readOnlyAck = it },
            )
            OledTextField(
                value = readOnlyConfirmText,
                onValueChange = { readOnlyConfirmText = it.uppercase() },
                label = "Type LOCK to arm",
                monospace = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OledOutlinedButton("Cancel", { showReadOnlyModal = false }, Modifier.weight(1f))
                OledDangerButton(
                    text = "Arm Lock",
                    iconKey = "action_lock",
                    fallbackSymbol = "lock.fill",
                    enabled = readOnlyAck && readOnlyConfirmText.trim() == "LOCK",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showReadOnlyModal = false
                        scope.launch {
                            system.write.armMakeReadOnly(confirmIrreversible = true)
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }
}

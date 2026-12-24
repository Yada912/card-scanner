package io.github.yada912.cardscanner.ui.screens.vault

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledDivider
import io.github.yada912.cardscanner.ui.components.OledKeyValueRow
import io.github.yada912.cardscanner.ui.components.OledMonospaceBox
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledSegmentedBar
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette

@Composable
fun ProtocolLabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    initialHex: String? = null,
    initialCardId: String? = null,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current

    val cards by remember(system) {
        system.vault.observeCards(CardFilter(includeArchived = false))
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var mode by rememberSaveable { mutableIntStateOf(0) }
    var hexInput by rememberSaveable(initialHex) {
        mutableStateOf(
            initialHex?.ifBlank { null }
                ?: "6F1E840E325041592E5359532E4444463031A50C500A56495341204445424954",
        )
    }
    var swInput by rememberSaveable { mutableStateOf("9000") }
    var trailerInput by rememberSaveable { mutableStateOf("FFFFFFFFFFFFFF078069FFFFFFFFFFFF") }

    val initialCard = remember(initialCardId, cards) {
        initialCardId?.let { id -> cards.firstOrNull { it.id == id } }
    }
    var selectedCardId by rememberSaveable(initialCardId) { mutableStateOf(initialCardId) }
    val selectedCard = remember(selectedCardId, cards) {
        selectedCardId?.let { id -> cards.firstOrNull { it.id == id } } ?: initialCard
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Protocol Analyzer Lab",
            subtitle = "Offline BER-TLV, NDEF Frames, Access Bits & SW",
            onBack = { navigator.popSubRoute() },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            item {
                OledSegmentedBar(
                    options = listOf("BER-TLV Tree", "NDEF Byte-Map", "Access & SW"),
                    selectedIndex = mode,
                    onSelect = { mode = it },
                )
            }

            if (cards.isNotEmpty() && mode != 2) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        cards.take(12).forEach { card ->
                            val candidateHex = when (mode) {
                                0 -> card.isoDep?.detectedAids?.firstOrNull()?.fciHex
                                    ?: card.isoDep?.apduTranscript?.firstOrNull { it.responseHex.isNotEmpty() }?.responseHex
                                    ?: card.rawNdefHex
                                else -> card.rawNdefHex
                            }
                            if (!candidateHex.isNullOrBlank()) {
                                OledPillChip(
                                    label = card.name,
                                    selected = selectedCardId == card.id,
                                    onClick = {
                                        selectedCardId = card.id
                                        hexInput = candidateHex
                                    },
                                )
                            }
                        }
                    }
                }
            }

            when (mode) {
                0 -> {
                    item {
                        OledCard {
                            OledSectionHeader("BER-TLV Hex Input")
                            Spacer(Modifier.height(8.dp))
                            OledTextField(
                                value = hexInput,
                                onValueChange = { hexInput = it.uppercase().filter { ch -> ch in "0123456789ABCDEF " } },
                                label = "Paste ISO-DEP / EMV / FCI Hex",
                                monospace = true,
                                singleLine = false,
                                minLines = 3,
                            )
                        }
                    }
                    item {
                        val nodes = remember(hexInput) { NfcProtocolAnalyzer.parseBerTlv(hexInput) }
                        OledCard {
                            OledSectionHeader("Parsed TLV Tree (${nodes.size} root node(s))")
                            Spacer(Modifier.height(8.dp))
                            if (nodes.isEmpty()) {
                                Text(
                                    text = "No valid BER-TLV structures found in input hex.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                )
                            } else {
                                val treeText = remember(nodes) {
                                    buildString {
                                        fun dump(list: List<NfcProtocolAnalyzer.TlvNode>, indent: Int) {
                                            val pad = "  ".repeat(indent)
                                            for (n in list) {
                                                val name = n.tagName?.let { " ($it)" } ?: ""
                                                appendLine("$pad[${n.tagHex}]$name len=${n.length}")
                                                if (n.children.isNotEmpty()) {
                                                    dump(n.children, indent + 1)
                                                } else {
                                                    val preview = n.asciiPreview?.let { "  \"$it\"" } ?: ""
                                                    appendLine("$pad  = ${n.valueHex}$preview")
                                                }
                                            }
                                        }
                                        dump(nodes, 0)
                                    }.trimEnd()
                                }
                                OledMonospaceBox(treeText, maxHeight = 360.dp)
                            }
                        }
                    }
                }
                1 -> {
                    item {
                        OledCard {
                            OledSectionHeader("Raw NDEF Hex")
                            Spacer(Modifier.height(8.dp))
                            OledTextField(
                                value = hexInput,
                                onValueChange = { hexInput = it.uppercase().filter { ch -> ch in "0123456789ABCDEF " } },
                                label = "Paste NDEF Message Bytes",
                                monospace = true,
                                singleLine = false,
                                minLines = 2,
                            )
                        }
                    }
                    item {
                        val frames = remember(hexInput) { NfcProtocolAnalyzer.inspectNdefFrames(hexInput) }
                        OledCard {
                            OledSectionHeader("NDEF Frame Breakdown (${frames.size})")
                            Spacer(Modifier.height(8.dp))
                            if (frames.isEmpty()) {
                                Text(
                                    text = "No valid NDEF frames parsed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    frames.forEach { f ->
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = "Record #${f.index + 1} · HDR 0x${f.headerByteHex}",
                                                    style = metrics.monoTextStyle.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.accent,
                                                )
                                                OledStatusBadge("${f.totalBytes}B @+${f.offsetBytes}", palette.textSecondary)
                                            }
                                            OledKeyValueRow(
                                                "Flags",
                                                buildList {
                                                    if (f.mb) add("MB")
                                                    if (f.me) add("ME")
                                                    if (f.cf) add("CF")
                                                    if (f.sr) add("SR")
                                                    if (f.il) add("IL")
                                                    add("TNF=${f.tnf}")
                                                }.joinToString(" · "),
                                            )
                                            OledKeyValueRow("Type / Len", "${f.typeText.ifEmpty { "(none)" }} (T=${f.typeLength}, ID=${f.idLength}, P=${f.payloadLength})")
                                            OledDivider()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    item {
                        OledCard {
                            OledSectionHeader("ISO 7816 / DESFire Status Word Decoder")
                            Spacer(Modifier.height(8.dp))
                            OledTextField(
                                value = swInput,
                                onValueChange = { swInput = it.uppercase().filter { ch -> ch in "0123456789ABCDEF" }.take(4) },
                                label = "4-hex SW1SW2 (e.g. 9000, 6A82, 91AE)",
                                monospace = true,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = NfcProtocolAnalyzer.decodeStatusWord(swInput),
                                style = metrics.monoTextStyle,
                                color = if (swInput == "9000" || swInput == "9100") palette.accent else palette.warning,
                            )
                        }
                    }
                    item {
                        OledCard {
                            OledSectionHeader("MIFARE Classic Access Bits & Value Block")
                            Spacer(Modifier.height(8.dp))
                            OledTextField(
                                value = trailerInput,
                                onValueChange = { trailerInput = it.uppercase().filter { ch -> ch in "0123456789ABCDEF " }.take(40) },
                                label = "16B Trailer/Block or 3B Access Bits",
                                monospace = true,
                            )
                            Spacer(Modifier.height(8.dp))
                            val access = remember(trailerInput) { NfcProtocolAnalyzer.decodeMifareAccessBits(trailerInput) }
                            val valBlock = remember(trailerInput) { NfcProtocolAnalyzer.decodeMifareValueBlock(trailerInput) }
                            OledStatusBadge(
                                text = access.summary,
                                color = if (!access.isValid) palette.error else if (access.brickWarning != null) palette.warning else palette.accent,
                            )
                            access.brickWarning?.let { warn ->
                                Spacer(Modifier.height(6.dp))
                                Text(warn, style = MaterialTheme.typography.bodySmall, color = palette.error)
                            }
                            Spacer(Modifier.height(6.dp))
                            OledKeyValueRow("Block 0", access.block0Desc)
                            OledKeyValueRow("Block 1", access.block1Desc)
                            OledKeyValueRow("Block 2", access.block2Desc)
                            OledKeyValueRow("Trailer", access.trailerDesc)
                            if (valBlock != null) {
                                Spacer(Modifier.height(6.dp))
                                OledDivider()
                                Spacer(Modifier.height(6.dp))
                                OledKeyValueRow("Value Block", "int=${valBlock.value}, addr=0x%02X".format(valBlock.addressByte))
                            }
                        }
                    }
                    if (selectedCard != null) {
                        item {
                            val fp = remember(selectedCard) { NfcProtocolAnalyzer.fingerprintChip(selectedCard) }
                            OledCard {
                                OledSectionHeader("Selected Chip Fingerprint")
                                Spacer(Modifier.height(6.dp))
                                OledKeyValueRow("Chip", "${fp.chipName} (${fp.family})")
                                OledKeyValueRow("UID Class", fp.uidClass)
                                OledKeyValueRow("Clone (Stock)", fp.clonableOnStockAndroid)
                                OledKeyValueRow("HCE Fit", fp.hceSuitability)
                                Text(fp.magicTagHint, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

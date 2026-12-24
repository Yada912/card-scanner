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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.export.ImportConflictPolicy
import io.github.yada912.cardscanner.model.export.ImportPreview
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledIconButton
import io.github.yada912.cardscanner.ui.components.OledKeyValueRow
import io.github.yada912.cardscanner.ui.components.OledMonospaceBox
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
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
fun MifareKeysScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    var keys by remember { mutableStateOf<List<MifareKeyEntry>>(emptyList()) }
    var newKeyHex by remember { mutableStateOf("") }
    var newKeyLabel by remember { mutableStateOf("") }
    var showDicImport by remember { mutableStateOf(false) }
    var dicInput by remember { mutableStateOf("") }

    suspend fun reloadKeys() {
        val res = system.vault.listMifareKeys()
        if (res is SystemResult.Success) keys = res.data
    }

    LaunchedEffect(system) { reloadKeys() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "MIFARE Key Dictionary",
            subtitle = "${keys.size} key(s) configured",
            onBack = { navigator.popSubRoute() },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            item {
                OledCard {
                    OledSectionHeader("Add Custom Key")
                    Spacer(Modifier.height(8.dp))
                    OledTextField(
                        value = newKeyHex,
                        onValueChange = { newKeyHex = it.uppercase().filter { ch -> ch in "0123456789ABCDEF" }.take(12) },
                        label = "6-Byte Key Hex (12 hex chars)",
                        monospace = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    OledTextField(newKeyLabel, { newKeyLabel = it }, "Label (e.g. Office Lobby)")
                    Spacer(Modifier.height(10.dp))
                    OledPrimaryButton(
                        text = "Add Key",
                        iconKey = "action_keys",
                        fallbackSymbol = "key",
                        enabled = newKeyHex.length == 12 && newKeyLabel.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                system.vault.addMifareKey(newKeyHex, newKeyLabel.trim())
                                    .onSuccess {
                                        newKeyHex = ""
                                        newKeyLabel = ""
                                        reloadKeys()
                                        navigator.showMessage("Added key ${it.keyHex}")
                                    }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OledOutlinedButton(
                            text = "Import .dic",
                            modifier = Modifier.weight(1f),
                            onClick = { showDicImport = !showDicImport },
                        )
                        OledOutlinedButton(
                            text = "Copy .dic",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val dic = NfcProtocolAnalyzer.formatMifareDic(keys)
                                platform.copyToClipboard("MIFARE Key Dictionary (.dic)", dic)
                            },
                        )
                    }
                    if (showDicImport) {
                        Spacer(Modifier.height(8.dp))
                        OledTextField(
                            value = dicInput,
                            onValueChange = { dicInput = it },
                            label = "Paste newline-separated 12-hex keys",
                            monospace = true,
                            singleLine = false,
                            minLines = 3,
                        )
                        Spacer(Modifier.height(6.dp))
                        OledPrimaryButton(
                            text = "Import Keys",
                            enabled = dicInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val parsed = NfcProtocolAnalyzer.parseMifareDic(dicInput)
                                scope.launch {
                                    var added = 0
                                    for (entry in parsed) {
                                        if (system.vault.addMifareKey(entry.keyHex, entry.label) is SystemResult.Success) {
                                            added++
                                        }
                                    }
                                    dicInput = ""
                                    showDicImport = false
                                    reloadKeys()
                                    navigator.showMessage("Imported $added key(s)")
                                }
                            },
                        )
                    }
                }
            }

            items(keys, key = { it.keyHex }) { entry ->
                OledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.keyHex, style = metrics.monoTextStyle, color = palette.accent)
                            Text(entry.label, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        if (entry.isBuiltIn) {
                            OledStatusBadge("BUILT-IN", palette.textSecondary)
                        } else {
                            OledIconButton(
                                iconKey = "action_delete",
                                fallbackSymbol = "trash",
                                contentDescription = "Remove key",
                                tint = palette.error,
                                onClick = {
                                    scope.launch {
                                        system.vault.removeMifareKey(entry.keyHex)
                                            .onSuccess { reloadKeys() }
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
}

@Composable
fun TransferHubScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    var includeCollections by remember { mutableStateOf(true) }
    var passphrase by remember { mutableStateOf("") }
    var bundlePreview by remember { mutableStateOf<String?>(null) }

    var pendingUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var uriPreview by remember { mutableStateOf<ImportPreview?>(null) }
    var importPassphrase by remember { mutableStateOf("") }
    var conflictPolicy by remember { mutableStateOf(ImportConflictPolicy.KEEP_BOTH) }

    var rawImportText by remember { mutableStateOf("") }
    var rawPreview by remember { mutableStateOf<ImportPreview?>(null) }
    var compactUriInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Import / Export Hub",
            subtitle = "Vault Bundles, SAF Files & Compact URIs",
            onBack = { navigator.popSubRoute() },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            // 1. Bundle Export
            item {
                OledCard {
                    OledSectionHeader("Export Full Vault Bundle")
                    Spacer(Modifier.height(8.dp))
                    OledSwitchRow("Include Collections", includeCollections) { includeCollections = it }
                    OledTextField(passphrase, { passphrase = it }, "Optional Bundle Passphrase")
                    Spacer(Modifier.height(10.dp))
                    val opts = ExportOptions(passphrase = passphrase.ifBlank { null })
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OledPrimaryButton(
                            text = "Share Bundle",
                            iconKey = "action_share",
                            fallbackSymbol = "square.and.arrow.up",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    system.transfer.prepareShareableBundle(null, opts)
                                        .onSuccess { platform.startActivityIntent(it.shareIntent) }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                        OledOutlinedButton(
                            text = "Save to URI",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                platform.createDocument("vault.nfcbundle.json", "application/json") { uri ->
                                    scope.launch {
                                        system.transfer.exportBundleToUri(uri, null, includeCollections, opts)
                                            .onSuccess { navigator.showMessage("Bundle exported (${it.cardCount} cards)") }
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OledOutlinedButton(
                        text = "Preview Bundle JSON",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                system.transfer.exportBundle(null, includeCollections, opts)
                                    .onSuccess { bundlePreview = it.bytes.toString(Charsets.UTF_8) }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                    )
                    bundlePreview?.let {
                        Spacer(Modifier.height(8.dp))
                        OledMonospaceBox(it, maxHeight = 180.dp)
                    }
                }
            }

            // 2. Conflict Policy
            item {
                OledCard {
                    OledSectionHeader("Import Conflict Policy")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ImportConflictPolicy.entries.forEach { policy ->
                            OledPillChip(policy.name, conflictPolicy == policy, { conflictPolicy = policy })
                        }
                    }
                }
            }

            // 3. Import from File (SAF)
            item {
                OledCard {
                    OledSectionHeader("Import from File (SAF)")
                    Spacer(Modifier.height(8.dp))
                    OledOutlinedButton(
                        text = "Pick File (.nfccard.json / .nfcbundle.json / .nfc / .mfd / .ndef)",
                        iconKey = "action_import",
                        fallbackSymbol = "square.and.arrow.down",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            platform.openDocument { uri ->
                                pendingUri = uri
                                scope.launch {
                                    system.transfer.inspectImportUri(uri)
                                        .onSuccess { uriPreview = it }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            }
                        },
                    )
                    uriPreview?.let { prev ->
                        Spacer(Modifier.height(8.dp))
                        OledKeyValueRow("Format", prev.detectedFormat.name)
                        OledKeyValueRow("Cards", prev.cardCount.toString())
                        OledKeyValueRow("Encrypted", prev.encrypted.toString())
                        if (prev.encrypted) {
                            OledTextField(importPassphrase, { importPassphrase = it }, "Decryption Passphrase")
                        }
                        Spacer(Modifier.height(8.dp))
                        OledPrimaryButton(
                            text = "Confirm Import",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val u = pendingUri ?: return@OledPrimaryButton
                                scope.launch {
                                    system.transfer.importFromUri(u, importPassphrase.ifBlank { null }, conflictPolicy)
                                        .onSuccess {
                                            uriPreview = null
                                            navigator.showMessage("Imported ${it.importedCards.size} card(s)")
                                        }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                    }
                }
            }

            // 4. Import from Raw Text / Bytes
            item {
                OledCard {
                    OledSectionHeader("Import from Raw JSON / Flipper .nfc Text")
                    Spacer(Modifier.height(8.dp))
                    OledTextField(
                        value = rawImportText,
                        onValueChange = { rawImportText = it },
                        label = "Paste Payload",
                        monospace = true,
                        singleLine = false,
                        minLines = 3,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OledOutlinedButton(
                            text = "Inspect",
                            modifier = Modifier.weight(1f),
                            enabled = rawImportText.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    system.transfer.inspectImportBytes(rawImportText.toByteArray(Charsets.UTF_8))
                                        .onSuccess { rawPreview = it }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                        OledPrimaryButton(
                            text = "Import Bytes",
                            modifier = Modifier.weight(1f),
                            enabled = rawImportText.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    system.transfer.importFromBytes(
                                        bytes = rawImportText.toByteArray(Charsets.UTF_8),
                                        passphrase = importPassphrase.ifBlank { null },
                                        conflictPolicy = conflictPolicy,
                                    ).onSuccess {
                                        rawPreview = null
                                        rawImportText = ""
                                        navigator.showMessage("Imported ${it.importedCards.size} card(s)")
                                    }.onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                    }
                    rawPreview?.let { prev ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Detected ${prev.detectedFormat.name}: ${prev.cardCount} card(s) ${prev.cardNames.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.accent,
                        )
                    }
                }
            }

            // 5. Import from Compact URI
            item {
                OledCard {
                    OledSectionHeader("Import from Compact URI")
                    Spacer(Modifier.height(8.dp))
                    OledTextField(compactUriInput, { compactUriInput = it }, "cardscanner://...", monospace = true)
                    Spacer(Modifier.height(8.dp))
                    OledPrimaryButton(
                        text = "Import Compact URI",
                        enabled = compactUriInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                system.transfer.importFromCompactUri(compactUriInput.trim(), conflictPolicy)
                                    .onSuccess {
                                        compactUriInput = ""
                                        navigator.showMessage("Imported ${it.importedCards.size} card(s)")
                                    }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                    )
                }
            }
        }
    }
}

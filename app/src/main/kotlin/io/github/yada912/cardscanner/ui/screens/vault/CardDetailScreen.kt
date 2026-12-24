package io.github.yada912.cardscanner.ui.screens.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.AssetProfile
import io.github.yada912.cardscanner.model.AssetStatus
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardDiff
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardMetadataPatch
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SignatureMatchStrategy
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.TapActionType
import io.github.yada912.cardscanner.model.TapTriggerAction
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.assetProfile
import io.github.yada912.cardscanner.model.export.ExportFormat
import io.github.yada912.cardscanner.model.export.ExportOptions
import io.github.yada912.cardscanner.model.signatureMatchStrategy
import io.github.yada912.cardscanner.model.tapTriggerAction
import io.github.yada912.cardscanner.model.withAssetProfile
import io.github.yada912.cardscanner.model.withSignatureStrategy
import io.github.yada912.cardscanner.model.withTapTriggerAction
import io.github.yada912.cardscanner.ui.components.OledQrCodeBox
import io.github.yada912.cardscanner.ui.navigation.SubRoute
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
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.screens.write.NdefRecordEditorDialog
import io.github.yada912.cardscanner.ui.screens.write.summarizeNdefRecord
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CardDetailScreen(
    cardId: String,
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    var card by remember(cardId) { mutableStateOf<NfcCard?>(null) }
    var loadError by remember(cardId) { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val collections by remember(system) {
        system.vault.observeCollections()
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val allCards by remember(system) {
        system.vault.observeCards(CardFilter(includeArchived = true))
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var revisions by remember(cardId) { mutableStateOf<List<CardRevision>>(emptyList()) }

    LaunchedEffect(cardId, refreshTick) {
        when (val res = system.vault.getCard(cardId)) {
            is SystemResult.Success -> {
                card = res.data
                loadError = null
            }
            is SystemResult.Failure -> {
                loadError = res.error.message
            }
        }
        val revRes = system.vault.listRevisions(cardId)
        if (revRes is SystemResult.Success) {
            revisions = revRes.data
        }
    }

    var subTab by rememberSaveable { mutableIntStateOf(0) }
    val subTabs = listOf("Overview", "NDEF", "Hex Dump", "Revisions", "Export")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = card?.name ?: "Card Detail",
            subtitle = card?.let { "${it.origin.name} · UID: ${it.uidHex ?: "Virtual"}" } ?: loadError,
            onBack = { navigator.popSubRoute() },
        )

        val currentCard = card
        if (currentCard == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(metrics.containerPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OledCard {
                    Text(
                        text = loadError ?: "Loading card...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (loadError != null) palette.error else palette.textSecondary,
                    )
                }
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            item {
                OledSegmentedBar(
                    options = subTabs,
                    selectedIndex = subTab,
                    onSelect = { subTab = it },
                )
            }

            when (subTab) {
                0 -> item {
                    CardOverviewSection(
                        card = currentCard,
                        collections = collections,
                        onRefresh = { refreshTick++ },
                        system = system,
                        navigator = navigator,
                    )
                }
                1 -> item {
                    CardNdefSection(
                        card = currentCard,
                        system = system,
                        navigator = navigator,
                        onUpdated = { updated ->
                            card = updated
                            refreshTick++
                        },
                    )
                }
                2 -> item {
                    CardHexDumpSection(
                        card = currentCard,
                        system = system,
                        navigator = navigator,
                        onUpdated = { updated ->
                            card = updated
                            refreshTick++
                        },
                    )
                }
                3 -> item {
                    CardRevisionsDiffSection(
                        card = currentCard,
                        revisions = revisions,
                        allCards = allCards.filter { it.id != currentCard.id },
                        system = system,
                        navigator = navigator,
                        onRestored = { restored ->
                            card = restored
                            refreshTick++
                        },
                    )
                }
                else -> item {
                    CardExportSection(
                        card = currentCard,
                        system = system,
                        navigator = navigator,
                        platform = platform,
                    )
                }
            }
        }
    }
}

@Composable
private fun CardOverviewSection(
    card: NfcCard,
    collections: List<io.github.yada912.cardscanner.model.CardCollection>,
    onRefresh: () -> Unit,
    system: CardScannerSystem,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val scope = rememberCoroutineScope()

    var name by remember(card.id, card.name) { mutableStateOf(card.name) }
    var notes by remember(card.id, card.notes) { mutableStateOf(card.notes) }
    var tagsText by remember(card.id, card.tags) { mutableStateOf(card.tags.joinToString(", ")) }
    var category by remember(card.id, card.category) { mutableStateOf(card.category) }
    var favorite by remember(card.id, card.favorite) { mutableStateOf(card.favorite) }
    var iconKey by remember(card.id, card.iconKey) { mutableStateOf(card.iconKey ?: "card_default") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OledCard {
            OledSectionHeader("Metadata")
            Spacer(Modifier.height(8.dp))
            OledTextField(name, { name = it }, "Card Name")
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CardCategory.entries.forEach { cat ->
                    OledPillChip(cat.name, category == cat, { category = cat })
                }
            }
            Spacer(Modifier.height(8.dp))
            OledTextField(tagsText, { tagsText = it }, "Tags (comma-separated)")
            Spacer(Modifier.height(8.dp))
            OledTextField(notes, { notes = it }, "Notes", singleLine = false, minLines = 2)
            Spacer(Modifier.height(8.dp))
            OledTextField(iconKey, { iconKey = it }, "Card iconKey (e.g. card_default, tab_emulate)")
            OledSwitchRow("Favorite", favorite) { favorite = it }
            Spacer(Modifier.height(8.dp))
            OledPrimaryButton(
                text = "Save Metadata",
                iconKey = "action_save",
                fallbackSymbol = "square.and.arrow.down",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    scope.launch {
                        system.vault.updateMetadata(
                            card.id,
                            CardMetadataPatch(
                                name = name.trim().ifBlank { card.name },
                                category = category,
                                notes = notes,
                                tags = tags,
                                favorite = favorite,
                                iconKey = iconKey.trim().ifBlank { null },
                            ),
                        ).onSuccess {
                            navigator.showMessage("Metadata saved")
                            onRefresh()
                        }.onFailure {
                            navigator.showMessage(it.message, isError = true)
                        }
                    }
                },
            )
        }

        OledCard {
            OledSectionHeader("Hardware & Chip Fingerprint")
            Spacer(Modifier.height(6.dp))
            val fp = remember(card) { NfcProtocolAnalyzer.fingerprintChip(card) }
            OledKeyValueRow("UID", "${card.uidHex ?: "N/A"} (${fp.uidClass})")
            OledKeyValueRow("Technologies", card.technologies.joinToString(", ") { it.name }.ifBlank { "None" })
            OledKeyValueRow("Chip", "${fp.chipName} (${fp.family})")
            OledKeyValueRow("Stock Clone", fp.clonableOnStockAndroid)
            OledKeyValueRow("HCE Fit", fp.hceSuitability)
            Text(fp.magicTagHint, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            OledKeyValueRow("Usage Count", card.usageCount.toString())
            Spacer(Modifier.height(8.dp))
            OledOutlinedButton(
                text = "Open in Protocol Lab →",
                iconKey = "action_lab",
                fallbackSymbol = "wrench.and.screwdriver",
                modifier = Modifier.fillMaxWidth(),
                onClick = { navigator.openSubRoute(SubRoute.ProtocolLab(initialCardId = card.id)) },
            )
        }

        // Signature Strategy, Asset Tracking & Tap-Trigger Action
        run {
            var sigStrategy by remember(card.id, card.customFields) { mutableStateOf(card.signatureMatchStrategy()) }
            val currentAsset = remember(card.id, card.customFields) { card.assetProfile() }
            var assetEnabled by remember(card.id, card.customFields) { mutableStateOf(currentAsset.enabled) }
            var assetOwner by remember(card.id, card.customFields) { mutableStateOf(currentAsset.owner) }
            var assetLocation by remember(card.id, card.customFields) { mutableStateOf(currentAsset.location) }
            var assetStatus by remember(card.id, card.customFields) { mutableStateOf(currentAsset.status) }
            val currentTap = remember(card.id, card.customFields) { card.tapTriggerAction() }
            var tapType by remember(card.id, card.customFields) { mutableStateOf(currentTap.type) }
            var tapValue by remember(card.id, card.customFields) { mutableStateOf(currentTap.value) }
            var tapLabel by remember(card.id, card.customFields) { mutableStateOf(currentTap.label) }

            OledCard {
                OledSectionHeader("Signature Match & Smart Extensions")
                Spacer(Modifier.height(6.dp))
                Text("Match Strategy", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SignatureMatchStrategy.entries.forEach { st ->
                        OledPillChip(st.label, sigStrategy == st, { sigStrategy = st })
                    }
                }
                OledDivider()
                OledSwitchRow("Track as Physical Asset / Key", assetEnabled) { assetEnabled = it }
                if (assetEnabled) {
                    OledTextField(assetOwner, { assetOwner = it }, "Owner / Assigned To")
                    Spacer(Modifier.height(6.dp))
                    OledTextField(assetLocation, { assetLocation = it }, "Location")
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssetStatus.entries.forEach { st ->
                            OledPillChip(st.label, assetStatus == st, { assetStatus = st })
                        }
                    }
                }
                OledDivider()
                Text("Local Tap-Trigger Action", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TapActionType.entries.forEach { tp ->
                        OledPillChip(tp.label, tapType == tp, { tapType = tp })
                    }
                }
                if (tapType != TapActionType.NONE) {
                    OledTextField(tapLabel, { tapLabel = it }, "Action Label")
                    Spacer(Modifier.height(6.dp))
                    val valLabel = when (tapType) {
                        TapActionType.LAUNCH_APP -> "Package Name (e.g. id.bmri.livin)"
                        TapActionType.COPY_TEXT -> "Text Snippet to Copy"
                        TapActionType.ACTIVATE_HCE_SLOT -> "Slot Index (1..4)"
                        TapActionType.SHOW_NOTE -> "Offline Note Text"
                        TapActionType.NONE -> "Value"
                    }
                    OledTextField(tapValue, { tapValue = it }, valLabel)
                }
                Spacer(Modifier.height(8.dp))
                OledPrimaryButton(
                    text = "Save Smart Config",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val nextFields = card.customFields
                            .withSignatureStrategy(sigStrategy)
                            .withAssetProfile(
                                AssetProfile(
                                    enabled = assetEnabled,
                                    owner = assetOwner,
                                    location = assetLocation,
                                    status = assetStatus,
                                    lastSeenEpochMs = currentAsset.lastSeenEpochMs,
                                ),
                            )
                            .withTapTriggerAction(TapTriggerAction(tapType, tapValue, tapLabel))
                        scope.launch {
                            system.vault.updateMetadata(card.id, CardMetadataPatch(customFields = nextFields))
                                .onSuccess {
                                    navigator.showMessage("Saved smart card settings")
                                    onRefresh()
                                }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }

        card.eMoney?.let { em ->
            OledCard(borderColor = palette.accent) {
                OledSectionHeader("E-Money Summary (Read-Only)")
                Spacer(Modifier.height(6.dp))
                OledKeyValueRow("Issuer", em.issuer.displayName)
                OledKeyValueRow(
                    "Balance",
                    EMoneyTopUpRegistry.formatBalance(em.balanceMinorUnits, em.currencyCode),
                    valueColor = palette.accent,
                )
                em.cardNumber?.let {
                    OledKeyValueRow("Card #", EMoneyTopUpRegistry.maskCardNumber(it))
                }
                Spacer(Modifier.height(8.dp))
                OledOutlinedButton(
                    text = "Open in E-Money Hub →",
                    iconKey = "tab_emoney",
                    fallbackSymbol = "banknote",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { navigator.navigateToEMoney(card.id) },
                )
            }
        }

        if (collections.isNotEmpty()) {
            OledCard {
                OledSectionHeader("Collections")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    collections.forEach { col ->
                        val member = card.id in col.cardIds
                        OledPillChip(
                            label = col.name,
                            selected = member,
                            iconKey = "collection_default",
                            fallbackSymbol = "folder",
                            onClick = {
                                scope.launch {
                                    val res = if (member) {
                                        system.vault.removeCardFromCollection(col.id, card.id)
                                    } else {
                                        system.vault.addCardToCollection(col.id, card.id)
                                    }
                                    res.onSuccess { onRefresh() }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                    }
                }
            }
        }

        OledCard {
            OledSectionHeader("Card Actions")
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OledOutlinedButton(
                    text = "Clone to Tag",
                    iconKey = "action_clone",
                    fallbackSymbol = "doc.on.doc",
                    modifier = Modifier.weight(1f),
                    onClick = { navigator.navigateToClone(card.id) },
                )
                OledOutlinedButton(
                    text = "Emulate",
                    iconKey = "action_emulate",
                    fallbackSymbol = "play.circle",
                    modifier = Modifier.weight(1f),
                    onClick = { navigator.navigateToEmulate(card.id) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OledOutlinedButton(
                    text = "Duplicate",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            system.vault.duplicateCard(card.id)
                                .onSuccess { dup ->
                                    navigator.showMessage("Duplicated as '${dup.name}'")
                                    navigator.openSubRoute(io.github.yada912.cardscanner.ui.navigation.SubRoute.CardDetail(dup.id))
                                }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
                OledOutlinedButton(
                    text = if (card.archived) "Unarchive" else "Archive",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            system.vault.setArchived(card.id, !card.archived)
                                .onSuccess {
                                    navigator.showMessage(if (it.archived) "Archived" else "Unarchived")
                                    onRefresh()
                                }
                        }
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            OledDangerButton(
                text = "Delete Card",
                iconKey = "action_delete",
                fallbackSymbol = "trash",
                modifier = Modifier.fillMaxWidth(),
                onClick = { showDeleteConfirm = true },
            )
        }
    }

    if (showDeleteConfirm) {
        OledModalDialog("Delete Card?", onDismiss = { showDeleteConfirm = false }) {
            Text("Permanently remove '${card.name}' from the Vault?", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showDeleteConfirm = false }, Modifier.weight(1f))
                OledDangerButton(
                    text = "Delete",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            system.vault.deleteCard(card.id)
                                .onSuccess {
                                    navigator.showMessage("Deleted '${card.name}'")
                                    navigator.popSubRoute()
                                }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CardNdefSection(
    card: NfcCard,
    system: CardScannerSystem,
    navigator: AppNavigator,
    onUpdated: (NfcCard) -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var editIdx by remember { mutableStateOf<Int?>(null) }

    OledCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OledSectionHeader("NDEF Records (${card.ndefRecords.size})", modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (card.ndefRecords.isNotEmpty()) {
                    OledPillChip(
                        label = "Clear All",
                        selected = false,
                        semanticColor = palette.error,
                        onClick = {
                            scope.launch {
                                system.vault.setCardNdefRecords(card.id, emptyList())
                                    .onSuccess { onUpdated(it); navigator.showMessage("Cleared NDEF records") }
                                    .onFailure { navigator.showMessage(it.message, isError = true) }
                            }
                        },
                    )
                }
                OledPillChip(
                    label = "+ Add",
                    selected = true,
                    iconKey = "action_add",
                    fallbackSymbol = "plus",
                    onClick = { showAdd = true },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (card.ndefRecords.isEmpty()) {
            Text("No NDEF records on this card.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                card.ndefRecords.forEachIndexed { idx, rec ->
                    val (label, summary) = summarizeNdefRecord(rec)
                    val shape = RoundedCornerShape((metrics.cornerRadius * 0.7f).coerceAtLeast(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color(0xFF080808))
                            .border(metrics.outlineWidth, palette.outline, shape)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${idx + 1}. $label", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                            Text(summary, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary, maxLines = 2)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (idx > 0) {
                                OledIconButton("up", "Move up", fallbackSymbol = "chevron.up", onClick = {
                                    val newOrder = card.ndefRecords.indices.toMutableList()
                                    val tmp = newOrder[idx - 1]
                                    newOrder[idx - 1] = newOrder[idx]
                                    newOrder[idx] = tmp
                                    scope.launch {
                                        system.vault.reorderNdefRecords(card.id, newOrder)
                                            .onSuccess(onUpdated)
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                })
                            }
                            OledIconButton("action_edit", "Edit", fallbackSymbol = "square.and.pencil", onClick = { editIdx = idx })
                            OledIconButton(
                                "action_delete",
                                "Remove",
                                fallbackSymbol = "trash",
                                tint = palette.error,
                                onClick = {
                                    scope.launch {
                                        system.vault.removeNdefRecord(card.id, idx)
                                            .onSuccess(onUpdated)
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

    if (showAdd) {
        NdefRecordEditorDialog(
            onDismiss = { showAdd = false },
            onConfirm = { rec ->
                showAdd = false
                scope.launch {
                    system.vault.appendNdefRecord(card.id, rec)
                        .onSuccess { onUpdated(it); navigator.showMessage("Appended NDEF record") }
                        .onFailure { navigator.showMessage(it.message, isError = true) }
                }
            },
        )
    }

    editIdx?.let { idx ->
        if (idx in card.ndefRecords.indices) {
            NdefRecordEditorDialog(
                initialRecord = card.ndefRecords[idx],
                onDismiss = { editIdx = null },
                onConfirm = { rec ->
                    editIdx = null
                    scope.launch {
                        system.vault.updateNdefRecord(card.id, idx, rec)
                            .onSuccess { onUpdated(it); navigator.showMessage("Updated NDEF record") }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                },
            )
        }
    }
}

@Composable
private fun CardHexDumpSection(
    card: NfcCard,
    system: CardScannerSystem,
    navigator: AppNavigator,
    onUpdated: (NfcCard) -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    var allowTrailer by remember { mutableStateOf(false) }
    var allowBlock0 by remember { mutableStateOf(false) }
    var allowSystemPage by remember { mutableStateOf(false) }
    var showAscii by remember { mutableStateOf(false) }

    var editingTarget by remember { mutableStateOf<Triple<String, Int, String>?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (card.mifareClassic == null && card.mifareUltralight == null && card.nfcV == null) {
            OledCard {
                Text(
                    text = "No MIFARE Classic, Ultralight/NTAG, or NFC-V block dumps stored on this card.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
            return
        }

        card.mifareClassic?.let { mc ->
            OledCard {
                OledSectionHeader("MIFARE Classic (${mc.variant.displayName})")
                Spacer(Modifier.height(6.dp))
                OledSwitchRow("Allow Sector Trailer Write (unsafe)", allowTrailer) { allowTrailer = it }
                OledSwitchRow("Allow Block 0 Write (manufacturer)", allowBlock0) { allowBlock0 = it }
                OledSwitchRow("Show ASCII & Decoders", showAscii) { showAscii = it }
                Spacer(Modifier.height(8.dp))
                mc.sectors.forEach { sector ->
                    Text(
                        text = "Sector ${sector.index} · ${sector.authStatus.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    )
                    sector.blocks.forEach { blk ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingTarget = Triple("MC", blk.absoluteIndex, blk.dataHex)
                                }
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "B${blk.absoluteIndex.toString().padStart(3, '0')}${if (blk.isTrailer) " [TRL]" else if (blk.isManufacturerBlock) " [MFG]" else ""}",
                                style = metrics.monoTextStyle,
                                color = if (blk.isTrailer || blk.isManufacturerBlock) palette.warning else palette.textSecondary,
                            )
                            Text(
                                text = if (showAscii) NfcProtocolAnalyzer.formatHexAscii(blk.dataHex, 8).lines().firstOrNull() ?: blk.dataHex else blk.dataHex,
                                style = metrics.monoTextStyle,
                                color = palette.textPrimary,
                            )
                        }
                        if (showAscii && blk.isTrailer) {
                            val dec = NfcProtocolAnalyzer.decodeMifareAccessBits(blk.dataHex)
                            Text(
                                text = "  Access: ${dec.summary}${dec.brickWarning?.let { " · $it" } ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (!dec.isValid) palette.error else palette.textSecondary,
                            )
                        } else if (showAscii && !blk.isTrailer && !blk.isManufacturerBlock) {
                            NfcProtocolAnalyzer.decodeMifareValueBlock(blk.dataHex)?.let { vb ->
                                Text(
                                    text = "  Value Block: int=${vb.value} addr=0x%02X".format(vb.addressByte),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                )
                            }
                        }
                    }
                }
            }
        }

        card.mifareUltralight?.let { ul ->
            OledCard {
                OledSectionHeader("Ultralight / NTAG (${ul.variant.displayName})")
                Spacer(Modifier.height(6.dp))
                OledSwitchRow("Allow System Pages 0..3 Write (unsafe)", allowSystemPage) { allowSystemPage = it }
                Spacer(Modifier.height(8.dp))
                ul.pages.forEach { page ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                editingTarget = Triple("UL", page.index, page.dataHex)
                            }
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "P${page.index.toString().padStart(3, '0')}${if (page.isSystemPage) " [SYS]" else ""}",
                            style = metrics.monoTextStyle,
                            color = if (page.isSystemPage) palette.warning else palette.textSecondary,
                        )
                        Text(page.dataHex, style = metrics.monoTextStyle, color = palette.textPrimary)
                    }
                }
            }
        }

        card.nfcV?.let { nfcV ->
            OledCard {
                OledSectionHeader("NFC-V (ISO 15693) Blocks")
                Spacer(Modifier.height(8.dp))
                nfcV.blocks.forEach { blk ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingTarget = Triple("NFCV", blk.index, blk.dataHex) }
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "BLK ${blk.index.toString().padStart(3, '0')}",
                            style = metrics.monoTextStyle,
                            color = palette.textSecondary,
                        )
                        Text(blk.dataHex, style = metrics.monoTextStyle, color = palette.textPrimary)
                    }
                }
            }
        }
    }

    editingTarget?.let { (kind, index, currentHex) ->
        var hexInput by remember(kind, index) { mutableStateOf(currentHex) }
        OledModalDialog("Edit $kind #$index", onDismiss = { editingTarget = null }) {
            OledTextField(hexInput, { hexInput = it.uppercase() }, "Hex Data", monospace = true)
            if (kind == "MC" && ((index + 1) % 4 == 0)) {
                val dec = remember(hexInput) { NfcProtocolAnalyzer.decodeMifareAccessBits(hexInput) }
                Text(
                    text = "${dec.summary}${dec.brickWarning?.let { "\n$it" } ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!dec.isValid || dec.brickWarning != null) palette.error else palette.accent,
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { editingTarget = null }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Write Block",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        editingTarget = null
                        scope.launch {
                            val res = when (kind) {
                                "MC" -> system.vault.updateMifareClassicBlock(card.id, index, hexInput, allowTrailer, allowBlock0)
                                "UL" -> system.vault.updateUltralightPage(card.id, index, hexInput, allowSystemPage)
                                else -> system.vault.updateNfcVBlock(card.id, index, hexInput)
                            }
                            res.onSuccess {
                                onUpdated(it)
                                navigator.showMessage("Updated $kind #$index")
                            }.onFailure {
                                navigator.showMessage(it.message, isError = true)
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CardRevisionsDiffSection(
    card: NfcCard,
    revisions: List<CardRevision>,
    allCards: List<NfcCard>,
    system: CardScannerSystem,
    navigator: AppNavigator,
    onRestored: (NfcCard) -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()
    val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    var diffResult by remember { mutableStateOf<CardDiff?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OledCard {
            OledSectionHeader("Revision History (${revisions.size})")
            Spacer(Modifier.height(8.dp))
            if (revisions.isEmpty()) {
                Text("No saved revisions yet.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    revisions.forEach { rev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rev.reason, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text(
                                    text = timeFmt.format(Date(rev.createdAtEpochMs)),
                                    style = metrics.monoTextStyle,
                                    color = palette.textSecondary,
                                )
                            }
                            OledPillChip(
                                label = "Restore",
                                selected = false,
                                iconKey = "action_history",
                                fallbackSymbol = "clock.arrow.circlepath",
                                onClick = {
                                    scope.launch {
                                        system.vault.restoreRevision(card.id, rev.revisionId)
                                            .onSuccess {
                                                onRestored(it)
                                                navigator.showMessage("Restored revision (${rev.reason})")
                                            }
                                            .onFailure { navigator.showMessage(it.message, isError = true) }
                                    }
                                },
                            )
                        }
                        OledDivider()
                    }
                }
            }
        }

        OledCard {
            OledSectionHeader("Side-by-Side Card Diff")
            Spacer(Modifier.height(8.dp))
            if (allCards.isEmpty()) {
                Text("Need at least one other card in Vault to diff.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            } else {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allCards.forEach { other ->
                        OledPillChip(
                            label = other.name,
                            selected = diffResult?.cardBId == other.id,
                            onClick = {
                                scope.launch {
                                    system.vault.diffCards(card.id, other.id)
                                        .onSuccess { diffResult = it }
                                        .onFailure { navigator.showMessage(it.message, isError = true) }
                                }
                            },
                        )
                    }
                }
                diffResult?.let { diff ->
                    Spacer(Modifier.height(10.dp))
                    val diffText = if (diff.isIdentical) {
                        "// Cards are identical across all structural fields."
                    } else {
                        diff.changes.joinToString("\n\n") { ch ->
                            "${ch.path}\n- ${ch.before ?: "<null>"}\n+ ${ch.after ?: "<null>"}"
                        }
                    }
                    OledMonospaceBox(diffText, maxHeight = 260.dp)
                }
            }
        }
    }
}

@Composable
private fun CardExportSection(
    card: NfcCard,
    system: CardScannerSystem,
    navigator: AppNavigator,
    platform: PlatformBridge,
) {
    val palette = LocalOledPalette.current
    val scope = rememberCoroutineScope()

    var format by remember { mutableStateOf(ExportFormat.CARD_JSON_V1) }
    var passphrase by remember { mutableStateOf("") }
    var includeRawDumps by remember { mutableStateOf(true) }
    var includeKeys by remember { mutableStateOf(true) }
    var includeApdu by remember { mutableStateOf(true) }
    var previewOutput by remember { mutableStateOf<String?>(null) }

    fun buildOptions() = ExportOptions(
        prettyPrint = true,
        includeRawDumps = includeRawDumps,
        includeMifareKeys = includeKeys,
        includeApduTranscript = includeApdu,
        passphrase = passphrase.ifBlank { null },
    )

    OledCard {
        OledSectionHeader("Export Single Card")
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                ExportFormat.CARD_JSON_V1,
                ExportFormat.FLIPPER_NFC,
                ExportFormat.MIFARE_MFD,
                ExportFormat.RAW_NDEF,
            ).forEach { fmt ->
                OledPillChip(fmt.name, format == fmt, { format = fmt })
            }
        }
        Spacer(Modifier.height(8.dp))
        OledTextField(passphrase, { passphrase = it }, "Optional Passphrase (AES-256-GCM)")
        OledSwitchRow("Include raw dumps", includeRawDumps) { includeRawDumps = it }
        OledSwitchRow("Include MIFARE keys", includeKeys) { includeKeys = it }
        OledSwitchRow("Include APDU transcript", includeApdu) { includeApdu = it }
        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OledPrimaryButton(
                text = "Share",
                iconKey = "action_share",
                fallbackSymbol = "square.and.arrow.up",
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        system.transfer.prepareShareableExport(card.id, format, buildOptions())
                            .onSuccess { platform.startActivityIntent(it.shareIntent) }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                },
            )
            OledOutlinedButton(
                text = "Save to URI",
                modifier = Modifier.weight(1f),
                onClick = {
                    val fileName = "${card.name.replace(Regex("[^A-Za-z0-9._-]+"), "_")}${format.extension}"
                    platform.createDocument(fileName, format.mimeType) { uri ->
                        scope.launch {
                            system.transfer.exportCardToUri(card.id, uri, format, buildOptions())
                                .onSuccess { navigator.showMessage("Exported ${it.suggestedFileName}") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OledOutlinedButton(
                text = "Save Local File",
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        val dir = File(platform.exportDirectoryPath()).apply { mkdirs() }
                        val dest = File(dir, "${card.id.take(8)}${format.extension}")
                        system.transfer.exportCardToFile(card.id, dest, format, buildOptions())
                            .onSuccess { navigator.showMessage("Saved to ${dest.name}") }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                },
            )
            OledOutlinedButton(
                text = "Compact URI",
                iconKey = "link",
                fallbackSymbol = "link",
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        system.transfer.exportCompactUri(card.id, buildOptions())
                            .onSuccess { uri ->
                                previewOutput = uri
                                platform.copyToClipboard("Card Compact URI", uri)
                            }
                            .onFailure { navigator.showMessage(it.message, isError = true) }
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        OledOutlinedButton(
            text = "Preview Export Payload",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    system.transfer.exportCard(card.id, format, buildOptions())
                        .onSuccess { art ->
                            previewOutput = if (art.format == ExportFormat.MIFARE_MFD || art.format == ExportFormat.RAW_NDEF) {
                                "Binary ${art.bytes.size} bytes · SHA256=${art.sha256Hex}"
                            } else {
                                art.bytes.toString(Charsets.UTF_8)
                            }
                        }
                        .onFailure { navigator.showMessage(it.message, isError = true) }
                }
            },
        )

        previewOutput?.let { out ->
            Spacer(Modifier.height(10.dp))
            OledMonospaceBox(out, maxHeight = 200.dp)
            if (out.startsWith("cardscanner://")) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Offline QR Code", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    OledQrCodeBox(content = out)
                }
            }
        }
    }
}

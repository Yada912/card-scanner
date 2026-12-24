package io.github.yada912.cardscanner.ui.screens.vault

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.CardCategory
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardSortOrder
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.SystemResult
import io.github.yada912.cardscanner.model.VaultStats
import io.github.yada912.cardscanner.model.analysis.NfcProtocolAnalyzer
import io.github.yada912.cardscanner.model.assetProfile
import io.github.yada912.cardscanner.model.validation.CardSignatureMatcher
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledDangerButton
import io.github.yada912.cardscanner.ui.components.OledDivider
import io.github.yada912.cardscanner.ui.components.OledModalDialog
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledTextField
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.icons.SfIcon
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultTabScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val uiConfig = LocalUiConfig.current
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var hceOnly by rememberSaveable { mutableStateOf(false) }
    var includeArchived by rememberSaveable { mutableStateOf(false) }
    var smartFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedCollectionId by rememberSaveable { mutableStateOf<String?>(null) }

    val filter = remember(query, favoritesOnly, hceOnly, includeArchived, selectedCollectionId) {
        CardFilter(
            query = query.ifBlank { null },
            favoritesOnly = favoritesOnly,
            hceCapableOnly = hceOnly,
            includeArchived = includeArchived,
            collectionId = selectedCollectionId,
        )
    }

    val rawCards by remember(filter) {
        system.vault.observeCards(filter)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cards = remember(rawCards, smartFilter) {
        when (smartFilter) {
            "EMONEY" -> rawCards.filter { it.eMoney != null }
            "LABELED" -> rawCards.filter { CardSignatureMatcher.isCustomLabeled(it) }
            "ASSETS" -> rawCards.filter { it.assetProfile().enabled }
            else -> rawCards
        }
    }

    val collections by remember(system) {
        system.vault.observeCollections()
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var showCreateDraftModal by remember { mutableStateOf(false) }
    var showCreateCollectionModal by remember { mutableStateOf(false) }
    var editingCollection by remember { mutableStateOf<CardCollection?>(null) }
    var auditReport by remember { mutableStateOf<NfcProtocolAnalyzer.VaultAuditReport?>(null) }

    val previewLimit = uiConfig.layouts.vaultPreviewLimit.coerceIn(1, 20)
    val previewCards = cards.take(previewLimit)
    val previewMode = uiConfig.layouts.vaultPreviewMode

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Vault & Data",
            subtitle = "${cards.size} card(s) matching filter",
            trailing = {
                OledPillChip(
                    label = "+ New",
                    selected = true,
                    iconKey = "action_add",
                    fallbackSymbol = "plus",
                    onClick = { showCreateDraftModal = true },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            // 1. Search & Filter Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OledTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "Search Vault (name, UID, chip, tag)",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OledPillChip("Favorites", favoritesOnly, { favoritesOnly = !favoritesOnly }, iconKey = "star", fallbackSymbol = "star")
                        OledPillChip("E-Money", smartFilter == "EMONEY", { smartFilter = if (smartFilter == "EMONEY") "ALL" else "EMONEY" }, iconKey = "tab_emoney", fallbackSymbol = "banknote")
                        OledPillChip("Labeled", smartFilter == "LABELED", { smartFilter = if (smartFilter == "LABELED") "ALL" else "LABELED" }, iconKey = "status_signature", fallbackSymbol = "tag")
                        OledPillChip("Assets", smartFilter == "ASSETS", { smartFilter = if (smartFilter == "ASSETS") "ALL" else "ASSETS" }, iconKey = "action_rollcall", fallbackSymbol = "checklist")
                        OledPillChip("HCE Ready", hceOnly, { hceOnly = !hceOnly }, iconKey = "tab_emulate", fallbackSymbol = "creditcard")
                        OledPillChip("Archived", includeArchived, { includeArchived = !includeArchived }, iconKey = "archive", fallbackSymbol = "archivebox")
                    }
                }
            }

            // 2. Collections Horizontal Strip
            item {
                OledSectionHeader(
                    title = "Collections (${collections.size})",
                    trailing = {
                        OledPillChip(
                            label = "+ Collection",
                            selected = false,
                            iconKey = "action_add",
                            fallbackSymbol = "plus",
                            onClick = { showCreateCollectionModal = true },
                        )
                    },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OledPillChip(
                        label = "All Cards",
                        selected = selectedCollectionId == null,
                        iconKey = "collection_default",
                        fallbackSymbol = "folder",
                        onClick = { selectedCollectionId = null },
                    )
                    collections.forEach { col ->
                        val selected = selectedCollectionId == col.id
                        val shape = RoundedCornerShape(999.dp)
                        Row(
                            modifier = Modifier
                                .clip(shape)
                                .background(if (selected) palette.accent.copy(alpha = 0.12f) else palette.surface)
                                .border(metrics.outlineWidth, if (selected) palette.accent else palette.outline, shape)
                                .combinedClickable(
                                    onClick = {
                                        selectedCollectionId = if (selected) null else col.id
                                    },
                                    onLongClick = { editingCollection = col },
                                )
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SfIcon(
                                iconKey = col.iconKey ?: "collection_default",
                                fallbackSymbol = "folder",
                                contentDescription = null,
                                tint = if (selected) palette.accent else palette.textSecondary,
                                size = 14.dp,
                            )
                            Text(
                                text = "${col.name} (${col.cardIds.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) palette.accent else palette.textSecondary,
                            )
                        }
                    }
                }
            }

            // 3. Vault Preview Grid/List
            item {
                OledSectionHeader(
                    title = "Saved Cards Preview (${previewCards.size} of ${cards.size})",
                )
            }

            if (previewCards.isEmpty()) {
                item {
                    OledCard {
                        Text(
                            text = "No cards match your current filter. Scan a card, create a draft, or import a bundle.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }
            } else {
                item {
                    VaultCardsLayout(
                        cards = previewCards,
                        layoutMode = previewMode,
                        onCardClick = { card -> navigator.openSubRoute(SubRoute.CardDetail(card.id)) },
                    )
                }
            }

            // 4. "View All Cards ->" Button
            item {
                OledOutlinedButton(
                    text = "View All Cards (${cards.size}) →",
                    iconKey = "action_chevron_right",
                    fallbackSymbol = "chevron.right",
                    borderColor = palette.outline,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { navigator.openSubRoute(SubRoute.FullVault) },
                )
            }

            // 5. Vault Utilities (MIFARE Keys & Transfer Hub)
            item {
                OledSectionHeader("Tools & Transfer")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OledOutlinedButton(
                        text = "MIFARE Keys",
                        iconKey = "action_keys",
                        fallbackSymbol = "key",
                        modifier = Modifier.weight(1f),
                        onClick = { navigator.openSubRoute(SubRoute.MifareKeys) },
                    )
                    OledOutlinedButton(
                        text = "Import / Export",
                        iconKey = "action_export",
                        fallbackSymbol = "square.and.arrow.up",
                        modifier = Modifier.weight(1f),
                        onClick = { navigator.openSubRoute(SubRoute.TransferHub) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OledOutlinedButton(
                        text = "Protocol Lab",
                        iconKey = "action_lab",
                        fallbackSymbol = "wrench.and.screwdriver",
                        modifier = Modifier.weight(1f),
                        onClick = { navigator.openSubRoute(SubRoute.ProtocolLab()) },
                    )
                    OledOutlinedButton(
                        text = "Roll-Call",
                        iconKey = "action_rollcall",
                        fallbackSymbol = "checklist",
                        modifier = Modifier.weight(1f),
                        onClick = { navigator.openSubRoute(SubRoute.AssetRollCall) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OledOutlinedButton(
                    text = "Vault Health & Security Self-Audit",
                    iconKey = "status_audit",
                    fallbackSymbol = "shield.checkmark",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            val all = system.vault.listCards(CardFilter(includeArchived = true)).getOrNull().orEmpty()
                            val lastBackup = system.vault.getLastExportEpochMs()
                            auditReport = NfcProtocolAnalyzer.auditVault(all, lastBackup)
                        }
                    },
                )
            }
        }
    }

    auditReport?.let { report ->
        OledModalDialog("Vault Health Audit", subtitle = "${report.issues.size} advisory finding(s)", onDismiss = { auditReport = null }) {
            if (report.issues.isEmpty()) {
                Text("No issues detected — keys, NDEF capacity, and backups look healthy.", style = MaterialTheme.typography.bodySmall, color = palette.accent)
            } else {
                report.issues.forEach { issue ->
                    OledCard(borderColor = if (issue.severity == "WARN") palette.warning else palette.outline) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(issue.cardName, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                            OledStatusBadge(issue.severity, if (issue.severity == "WARN") palette.warning else palette.textSecondary)
                        }
                        Text(issue.title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                        Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        }
    }

    if (showCreateDraftModal) {
        var name by remember { mutableStateOf("New Draft Tag") }
        var category by remember { mutableStateOf(CardCategory.CUSTOM) }
        var notes by remember { mutableStateOf("") }
        OledModalDialog("Create Draft Card", onDismiss = { showCreateDraftModal = false }) {
            OledTextField(name, { name = it }, "Card Name")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(CardCategory.CUSTOM, CardCategory.SMART_TAG, CardCategory.ACCESS_BADGE, CardCategory.WIFI_CREDENTIALS, CardCategory.CONTACT_VCARD).forEach { cat ->
                    OledPillChip(cat.name, category == cat, { category = cat })
                }
            }
            OledTextField(notes, { notes = it }, "Notes", singleLine = false, minLines = 2)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showCreateDraftModal = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Create",
                    enabled = name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showCreateDraftModal = false
                        scope.launch {
                            system.vault.createDraftCard(name = name.trim(), category = category, notes = notes)
                                .onSuccess { created ->
                                    navigator.showMessage("Created '${created.name}'")
                                    navigator.openSubRoute(SubRoute.CardDetail(created.id))
                                }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    if (showCreateCollectionModal) {
        var colName by remember { mutableStateOf("") }
        var colDesc by remember { mutableStateOf("") }
        OledModalDialog("Create Collection", onDismiss = { showCreateCollectionModal = false }) {
            OledTextField(colName, { colName = it }, "Collection Name")
            OledTextField(colDesc, { colDesc = it }, "Description (optional)")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledOutlinedButton("Cancel", { showCreateCollectionModal = false }, Modifier.weight(1f))
                OledPrimaryButton(
                    text = "Create",
                    enabled = colName.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showCreateCollectionModal = false
                        scope.launch {
                            system.vault.createCollection(colName.trim(), colDesc.trim())
                                .onSuccess { navigator.showMessage("Created collection '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }

    editingCollection?.let { col ->
        var editName by remember(col.id) { mutableStateOf(col.name) }
        var editDesc by remember(col.id) { mutableStateOf(col.description) }
        OledModalDialog("Manage Collection", onDismiss = { editingCollection = null }) {
            OledTextField(editName, { editName = it }, "Name")
            OledTextField(editDesc, { editDesc = it }, "Description")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OledDangerButton(
                    text = "Delete",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        editingCollection = null
                        if (selectedCollectionId == col.id) selectedCollectionId = null
                        scope.launch {
                            system.vault.deleteCollection(col.id)
                            navigator.showMessage("Deleted collection '${col.name}'")
                        }
                    },
                )
                OledPrimaryButton(
                    text = "Save",
                    enabled = editName.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        editingCollection = null
                        scope.launch {
                            system.vault.updateCollection(col.id, name = editName.trim(), description = editDesc.trim())
                                .onSuccess { navigator.showMessage("Updated '${it.name}'") }
                                .onFailure { navigator.showMessage(it.message, isError = true) }
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun FullVaultScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val uiConfig = LocalUiConfig.current

    var query by rememberSaveable { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(CardSortOrder.UPDATED_DESC) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var hceOnly by rememberSaveable { mutableStateOf(false) }
    var includeArchived by rememberSaveable { mutableStateOf(true) }
    var layoutMode by rememberSaveable(uiConfig.layouts.vaultFullPageMode) {
        mutableStateOf(uiConfig.layouts.vaultFullPageMode)
    }

    val filter = remember(query, sortOrder, favoritesOnly, hceOnly, includeArchived) {
        CardFilter(
            query = query.ifBlank { null },
            sortOrder = sortOrder,
            favoritesOnly = favoritesOnly,
            hceCapableOnly = hceOnly,
            includeArchived = includeArchived,
        )
    }

    val cards by remember(filter) {
        system.vault.observeCards(filter)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var stats by remember { mutableStateOf<VaultStats?>(null) }
    LaunchedEffect(cards.size) {
        val res = system.vault.getVaultStats()
        if (res is SystemResult.Success) stats = res.data
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "All Vault Cards",
            subtitle = "${cards.size} card(s)",
            onBack = { navigator.popSubRoute() },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            stats?.let { st ->
                item {
                    OledCard {
                        OledSectionHeader("Vault Statistics")
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            StatCell("Total", st.totalCards.toString())
                            StatCell("Active", st.activeCards.toString())
                            StatCell("HCE", st.hceEmulatableCards.toString())
                            StatCell("Revs", st.totalRevisions.toString())
                            StatCell("Slots", "${st.quickSlotsAssigned}/10")
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OledTextField(query, { query = it }, "Search all cards...")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            "grid-2col" to "2-Col Grid",
                            "grid-3col" to "3-Col Grid",
                            "list-compact" to "Compact List",
                            "list-detailed" to "Detailed List",
                        ).forEach { (mode, label) ->
                            OledPillChip(label, layoutMode == mode, { layoutMode = mode })
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OledPillChip("Favorites", favoritesOnly, { favoritesOnly = !favoritesOnly })
                        OledPillChip("HCE", hceOnly, { hceOnly = !hceOnly })
                        OledPillChip("Archived", includeArchived, { includeArchived = !includeArchived })
                        CardSortOrder.entries.forEach { order ->
                            OledPillChip(order.name, sortOrder == order, { sortOrder = order })
                        }
                    }
                }
            }

            if (cards.isEmpty()) {
                item {
                    OledCard {
                        Text("No cards found.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            } else {
                item {
                    VaultCardsLayout(
                        cards = cards,
                        layoutMode = layoutMode,
                        onCardClick = { navigator.openSubRoute(SubRoute.CardDetail(it.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = metrics.monoTextStyle, color = palette.accent, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
    }
}

@Composable
fun VaultCardsLayout(
    cards: List<NfcCard>,
    layoutMode: String,
    onCardClick: (NfcCard) -> Unit,
) {
    when (layoutMode) {
        "grid-3col" -> CardGrid(cards = cards, columns = 3, onCardClick = onCardClick)
        "list-compact" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            cards.forEach { card -> CardCompactRow(card = card, onClick = { onCardClick(card) }) }
        }
        "list-detailed" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.forEach { card -> CardDetailedRow(card = card, onClick = { onCardClick(card) }) }
        }
        else -> CardGrid(cards = cards, columns = 2, onCardClick = onCardClick)
    }
}

@Composable
private fun CardGrid(
    cards: List<NfcCard>,
    columns: Int,
    onCardClick: (NfcCard) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cards.chunked(columns).forEach { rowCards ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowCards.forEach { card ->
                    CardGridTile(
                        card = card,
                        modifier = Modifier.weight(1f),
                        onClick = { onCardClick(card) },
                    )
                }
                repeat(columns - rowCards.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CardGridTile(
    card: NfcCard,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val countBadge = when {
        card.mifareClassic != null -> "${card.mifareClassic!!.sectorCount}S"
        card.mifareUltralight != null -> "${card.mifareUltralight!!.pageCount}P"
        card.ndefRecords.isNotEmpty() -> "${card.ndefRecords.size} NDEF"
        card.virtualProfile != null -> "HCE"
        else -> card.origin.name.take(4)
    }

    OledCard(modifier = modifier, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SfIcon(
                iconKey = card.iconKey ?: "card_default",
                fallbackSymbol = "creditcard",
                contentDescription = null,
                tint = if (card.favorite) palette.accent else palette.textPrimary,
                size = 18.dp,
            )
            OledStatusBadge(text = countBadge, color = palette.textSecondary)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = card.name,
            style = MaterialTheme.typography.titleMedium,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = card.technologies.firstOrNull()?.name ?: card.category.name,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = card.uidHex?.take(14) ?: "VIRTUAL",
            style = metrics.monoTextStyle,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CardCompactRow(card: NfcCard, onClick: () -> Unit) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    OledCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SfIcon(
                    iconKey = card.iconKey ?: "card_default",
                    fallbackSymbol = "creditcard",
                    contentDescription = null,
                    tint = if (card.favorite) palette.accent else palette.textPrimary,
                )
                Column {
                    Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, maxLines = 1)
                    Text(
                        text = "${card.uidHex ?: "Virtual"} · ${card.technologies.joinToString(",") { it.name }}",
                        style = metrics.monoTextStyle,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SfIcon("action_chevron_right", null, palette.textSecondary, fallbackSymbol = "chevron.right")
        }
    }
}

@Composable
private fun CardDetailedRow(card: NfcCard, onClick: () -> Unit) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    OledCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SfIcon(
                    iconKey = card.iconKey ?: "card_default",
                    fallbackSymbol = "creditcard",
                    contentDescription = null,
                    tint = if (card.favorite) palette.accent else palette.textPrimary,
                )
                Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
            }
            OledStatusBadge(card.origin.name, palette.textSecondary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "UID: ${card.uidHex ?: "N/A"} · ${card.chipSummary?.chipName ?: card.category.name}",
            style = metrics.monoTextStyle,
            color = palette.textSecondary,
        )
        if (card.notes.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(card.notes, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 2)
        }
    }
}
